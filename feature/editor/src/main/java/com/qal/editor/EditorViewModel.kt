package com.qal.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qal.data.ProjectRepository
import com.qal.data.SettingsRepository
import com.qal.media.PlayerController
import com.qal.media.PlayerControllerFactory
import com.qal.media.WaveformExtractor
import com.qal.model.Caption
import com.qal.model.EditorCommand
import com.qal.model.EditorDocument
import com.qal.model.EditorHistory
import com.qal.model.EditorStateRecord
import com.qal.model.EditorTool
import com.qal.model.FakeTranscriber
import com.qal.model.LanguageTag
import com.qal.model.MediaMetadata
import com.qal.model.Project
import com.qal.model.ProjectStatus
import com.qal.model.ScriptLimits
import com.qal.model.Waveform
import com.qal.model.warnings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

/** Every gesture and tap the editor can receive, as data. */
sealed interface EditorEvent {
    data class OpenTool(val tool: EditorTool?) : EditorEvent
    data class DragSheet(val fraction: Float) : EditorEvent
    data object SettleSheet : EditorEvent
    data class SelectCaption(val id: String) : EditorEvent
    data class Seek(val ms: Long) : EditorEvent
    data object TogglePlay : EditorEvent
    data object StepForwardFrame : EditorEvent
    data object StepBackFrame : EditorEvent
    data class SetZoom(val pixelsPerSecond: Float) : EditorEvent
    data object ZoomIn : EditorEvent
    data object ZoomOut : EditorEvent
    data class EditText(val id: String, val text: String) : EditorEvent
    data class MoveStart(val id: String, val ms: Long) : EditorEvent
    data class MoveEnd(val id: String, val ms: Long) : EditorEvent
    data class Split(val id: String, val atWordIndex: Int?) : EditorEvent
    data class Merge(val id: String) : EditorEvent
    data class Delete(val id: String) : EditorEvent
    data class Insert(val atMs: Long) : EditorEvent
    data object Undo : EditorEvent
    data object Redo : EditorEvent
    data object ToggleTapRetime : EditorEvent
    data class TapRetime(val ms: Long) : EditorEvent
    data class ToggleLoop(val id: String?) : EditorEvent
    data object ToggleSafeZone : EditorEvent
    data object ToggleLeftHanded : EditorEvent
    data class SetScrubbing(val scrubbing: Boolean) : EditorEvent
    data object RetryWaveform : EditorEvent
    data class SelectStyle(val style: com.qal.render.CaptionStyle) : EditorEvent
    data class SaveBrandPreset(val name: String, val style: com.qal.render.CaptionStyle) : EditorEvent
}

/**
 * The editor's brain.
 *
 * One immutable [EditorUiState] out, [EditorEvent]s in. The document lives in an
 * [EditorHistory] so undo/redo is a stack of snapshots; every change is debounced
 * into Room, and the view state (active card, zoom, playhead, loop) is persisted
 * alongside it so a process death restores the exact screen.
 *
 * The player is owned here, not in a composable, so recomposition and animations
 * can never restart playback.
 */
@HiltViewModel
class EditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: ProjectRepository,
    private val settings: SettingsRepository,
    private val waveformExtractor: WaveformExtractor,
    private val playerFactory: PlayerControllerFactory,
    private val transcriber: FakeTranscriber,
) : ViewModel() {

    private val projectId: String = savedStateHandle.get<String>(KEY_PROJECT_ID)
        ?: error("EditorViewModel requires a projectId")

    private val player: PlayerController = playerFactory.create()

    private val history = EditorHistory(EditorDocument.empty(projectId, 0L))

    private var project: Project = placeholderProject()

    private val _state = MutableStateFlow(
        EditorUiState(project = project, captions = emptyList(), isLoading = true),
    )
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    /** Exposed so the preview can attach the player without owning it. */
    val playerController: PlayerController get() = player

    private var autosaveJob: Job? = null
    private var stateJob: Job? = null

    init {
        viewModelScope.launch { load() }
        viewModelScope.launch {
            player.positionMs.collect { position ->
                _state.update { it.copy(playbackPositionMs = position) }
            }
        }
        viewModelScope.launch {
            player.isPlaying.collect { playing ->
                _state.update { it.copy(isPlaying = playing) }
            }
        }
    }

    private suspend fun load() {
        val loaded = repository.project(projectId)
        if (loaded == null) {
            _state.update { it.copy(isLoading = false, errorMessage = "This project is no longer on the device") }
            return
        }
        project = loaded

        val stored = repository.captions(projectId)
        val captions = if (stored.isEmpty()) {
            // Sample projects (and anything imported before transcription existed)
            // still get a usable timeline.
            transcriber.transcribe(
                text = "ሰላም፣ ዛሬ ገበያውን እንጎለናለን። እዚህ ያሉት ነጥብ ሻይ ከሰላም አካባቢ ይመጡል። በዋነኝነት የሚከበሩት ከላይ 50 ብር ያልበሉ።",
                projectId = projectId,
                durationMs = loaded.durationMs,
                language = loaded.language,
            )
        } else {
            stored
        }

        val document = EditorDocument.of(projectId, loaded.durationMs, captions)
        history.reset(document)

        val saved = repository.editorState(projectId)
        _state.value = EditorUiState(
            project = loaded,
            captions = document.captions,
            activeCaptionId = saved?.activeCaptionId ?: document.captions.firstOrNull()?.id,
            openTool = saved?.openTool,
            leftHanded = saved?.leftHanded ?: settings.leftHanded.first(),
            playbackPositionMs = saved?.playheadMs ?: 0L,
            pixelsPerSecond = saved?.pixelsPerSecond?.takeIf { it > 0f } ?: DEFAULT_PIXELS_PER_SECOND,
            loopCaptionId = saved?.loopCaptionId,
            safeZoneVisible = saved?.safeZoneVisible ?: false,
            isLoading = false,
        )
        publishDocument()

        loaded.sourcePath?.let { path -> player.setMedia(path) }
        player.setLoopCaption(_state.value.loopCaption)
        player.seekTo(_state.value.playbackPositionMs)

        _state.update { it.copy(brandPresets = repository.brandPresets()) }
        loadWaveform()
    }

    private fun saveBrandPreset(name: String, style: com.qal.render.CaptionStyle) {
        viewModelScope.launch {
            repository.saveBrandPreset(
                com.qal.model.BrandPresetRecord(
                    id = java.util.UUID.randomUUID().toString(),
                    name = name.ifBlank { "My style" },
                    style = com.qal.render.encode(style),
                    updatedAtEpochMs = System.currentTimeMillis(),
                ),
            )
            _state.update { it.copy(brandPresets = repository.brandPresets()) }
        }
    }

    private fun loadWaveform() {
        val path = project.sourcePath ?: run {
            _state.update { it.copy(waveformError = "No video file for this project") }
            return
        }
        _state.update { it.copy(isWaveformLoading = true, waveformError = null) }
        viewModelScope.launch {
            val metadata = MediaMetadata(
                uri = path,
                durationMs = project.durationMs,
                width = project.width,
                height = project.height,
                hasAudioTrack = project.hasAudioTrack,
                sizeBytes = 0L,
            )
            val waveform: Waveform? = waveformExtractor.extract(metadata)
            _state.update {
                it.copy(
                    waveform = waveform,
                    isWaveformLoading = false,
                    waveformError = if (waveform == null) "No audio track in this clip" else null,
                )
            }
        }
    }

    fun onEvent(event: EditorEvent) {
        when (event) {
            is EditorEvent.OpenTool -> _state.update {
                it.copy(openTool = event.tool, sheetProgress = if (event.tool == null) 0f else it.sheetProgress)
            }
            is EditorEvent.DragSheet -> _state.update { it.copy(sheetProgress = event.fraction.coerceIn(0f, 1f)) }
            EditorEvent.SettleSheet -> _state.update {
                it.copy(sheetProgress = if (it.sheetProgress > 0.5f) 1f else 0f)
            }
            is EditorEvent.SelectCaption -> {
                _state.update { it.copy(activeCaptionId = event.id) }
                if (_state.value.loopCaptionId != null) {
                    player.setLoopCaption(history.current.caption(event.id))
                }
            }
            is EditorEvent.Seek -> {
                player.seekTo(event.ms)
                _state.update { it.copy(playbackPositionMs = event.ms) }
            }
            EditorEvent.TogglePlay -> player.toggle()
            EditorEvent.StepForwardFrame -> player.nudgeFrame(forward = true)
            EditorEvent.StepBackFrame -> player.nudgeFrame(forward = false)
            is EditorEvent.SetZoom -> _state.update {
                it.copy(pixelsPerSecond = event.pixelsPerSecond.coerceIn(MIN_PIXELS_PER_SECOND, MAX_PIXELS_PER_SECOND))
            }
            EditorEvent.ZoomIn -> _state.update {
                it.copy(pixelsPerSecond = (it.pixelsPerSecond * ZOOM_STEP).coerceAtMost(MAX_PIXELS_PER_SECOND))
            }
            EditorEvent.ZoomOut -> _state.update {
                it.copy(pixelsPerSecond = (it.pixelsPerSecond / ZOOM_STEP).coerceAtLeast(MIN_PIXELS_PER_SECOND))
            }
            is EditorEvent.EditText -> apply(EditorCommand.SetText(event.id, event.text))
            is EditorEvent.MoveStart -> {
                val caption = history.current.caption(event.id) ?: return
                apply(EditorCommand.SetTiming(caption.id, event.ms, caption.endMs))
            }
            is EditorEvent.MoveEnd -> {
                val caption = history.current.caption(event.id) ?: return
                apply(EditorCommand.SetTiming(caption.id, caption.startMs, event.ms))
            }
            is EditorEvent.Split -> apply(EditorCommand.Split(event.id, atWordIndex = event.atWordIndex))
            is EditorEvent.Merge -> apply(EditorCommand.MergeWithNext(event.id))
            is EditorEvent.Delete -> apply(EditorCommand.Delete(event.id))
            is EditorEvent.Insert -> apply(EditorCommand.Insert(event.atMs))
            EditorEvent.Undo -> {
                history.undo()?.let { publishDocument(); scheduleAutosave() }
            }
            EditorEvent.Redo -> {
                history.redo()?.let { publishDocument(); scheduleAutosave() }
            }
            EditorEvent.ToggleTapRetime -> _state.update { it.copy(tapRetimeMode = !it.tapRetimeMode) }
            is EditorEvent.TapRetime -> {
                val active = _state.value.activeCaptionId ?: return
                if (apply(EditorCommand.RetimeToTap(active, event.ms))) {
                    val document = history.current
                    val index = document.indexOf(active)
                    val next = document.captions.getOrNull(index + 1)
                    _state.update { it.copy(activeCaptionId = next?.id ?: active) }
                    player.seekTo(next?.startMs ?: event.ms)
                }
            }
            is EditorEvent.ToggleLoop -> {
                val next = if (_state.value.loopCaptionId == event.id) null else event.id
                _state.update { it.copy(loopCaptionId = next) }
                player.setLoopCaption(history.current.caption(next))
            }
            EditorEvent.ToggleSafeZone -> _state.update { it.copy(safeZoneVisible = !it.safeZoneVisible) }
            EditorEvent.ToggleLeftHanded -> _state.update { it.copy(leftHanded = !it.leftHanded) }
            is EditorEvent.SetScrubbing -> {
                _state.update { it.copy(isScrubbing = event.scrubbing) }
                if (!event.scrubbing) player.seekTo(_state.value.playbackPositionMs)
            }
            EditorEvent.RetryWaveform -> loadWaveform()
            is EditorEvent.SelectStyle -> _state.update { it.copy(style = event.style) }
            is EditorEvent.SaveBrandPreset -> saveBrandPreset(event.name, event.style)
        }
    }

    /** Applies a command, republishes state and schedules the autosave. */
    private fun apply(command: EditorCommand): Boolean {
        val changed = history.apply(command)
        publishDocument()
        if (changed) scheduleAutosave()
        return changed
    }

    private fun publishDocument() {
        val document = history.current
        val limits = ScriptLimits.forLanguage(project.language)
        _state.update {
            it.copy(
                captions = document.captions,
                warnings = document.captions.warnings(limits),
                canUndo = history.canUndo,
                canRedo = history.canRedo,
                activeCaptionId = it.activeCaptionId?.takeIf { id -> document.caption(id) != null }
                    ?: document.captions.firstOrNull()?.id,
            )
        }
    }

    private fun scheduleAutosave() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            delay(AUTOSAVE_DEBOUNCE_MS)
            persist()
        }
    }

    private suspend fun persist() {
        _state.update { it.copy(autosave = AutosaveState.Saving) }
        val outcome = runCatching {
            repository.saveCaptions(history.current)
            repository.saveEditorState(
                EditorStateRecord(
                    projectId = projectId,
                    activeCaptionId = _state.value.activeCaptionId,
                    openTool = _state.value.openTool,
                    pixelsPerSecond = _state.value.pixelsPerSecond,
                    playheadMs = _state.value.playbackPositionMs,
                    loopCaptionId = _state.value.loopCaptionId,
                    safeZoneVisible = _state.value.safeZoneVisible,
                    leftHanded = _state.value.leftHanded,
                ),
            )
        }
        _state.update { it.copy(autosave = if (outcome.isSuccess) AutosaveState.Saved else AutosaveState.Error) }
    }

    /**
     * Flushes synchronously: a killed process must not lose the last edit, and
     * `viewModelScope` is already cancelled by the time [onCleared] runs.
     */
    override fun onCleared() {
        runCatching { runBlocking { persist() } }
        player.release()
        super.onCleared()
    }

    private fun placeholderProject(): Project = Project(
        id = projectId,
        title = "Loading…",
        language = LanguageTag.ENGLISH,
        durationMs = 0,
        width = 0,
        height = 0,
        accentHue = 18f,
        updatedAtEpochMs = 0L,
        captionCount = 0,
        status = ProjectStatus.READY,
    )

    private companion object {
        const val KEY_PROJECT_ID = "projectId"
        const val DEFAULT_PIXELS_PER_SECOND = 40f
        const val MIN_PIXELS_PER_SECOND = 8f
        const val MAX_PIXELS_PER_SECOND = 400f
        const val ZOOM_STEP = 1.4f
        const val AUTOSAVE_DEBOUNCE_MS = 300L
    }
}

/** Convenience for callers that need the active caption object. */
fun EditorUiState.activeCaptionOrNull(): Caption? = activeCaption
