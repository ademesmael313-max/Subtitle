package com.qal.imports

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qal.data.ProjectRepository
import com.qal.data.SettingsRepository
import com.qal.media.MediaProbe
import com.qal.model.EditorDocument
import com.qal.model.FakeTranscriber
import com.qal.model.ImportFailure
import com.qal.model.ImportFailureReason
import com.qal.model.ImportLimits
import com.qal.model.LanguageTag
import com.qal.model.Project
import com.qal.model.ProjectStatus
import com.qal.model.validateImport
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

/** What the import screen shows. */
sealed interface ImportUiState {
    data object Idle : ImportUiState
    data class Working(val stage: Stage) : ImportUiState
    data class Failed(val failure: ImportFailure, val projectId: String?) : ImportUiState
    data class Imported(val projectId: String) : ImportUiState

    enum class Stage { PROBING, COPYING, CAPTIONING }
}

/**
 * Imports a clip: validate, copy into app storage, create the project, caption it.
 *
 * The project row is written *before* validation so the grid shows a real project
 * with a real failure instead of a spinner that goes nowhere. A failed import is a
 * project in [ProjectStatus.FAILED] carrying a human-readable reason.
 */
@HiltViewModel
class ImportViewModel @Inject constructor(
    private val repository: ProjectRepository,
    private val probe: MediaProbe,
    private val fileStore: ProjectFileStore,
    private val settings: SettingsRepository,
    private val transcriber: FakeTranscriber,
    private val shareInbox: ShareInbox,
) : ViewModel() {

    private val _state = MutableStateFlow<ImportUiState>(ImportUiState.Idle)
    val state: StateFlow<ImportUiState> = _state.asStateFlow()

    fun importFromPicker(uri: Uri, language: LanguageTag = defaultLanguage()) = runImport(uri, language)

    fun importFromShare(clip: ShareIntake.SharedClip, language: LanguageTag = defaultLanguage()) =
        runImport(clip.uri, language, extraClips = clip.extraClipCount)

    init {
        // A clip shared into Qal before this screen existed is picked up here.
        shareInbox.take()?.let { clip -> importFromShare(clip) }
    }

    fun reset() {
        _state.value = ImportUiState.Idle
    }

    private fun runImport(uri: Uri, language: LanguageTag, extraClips: Int = 0) {
        if (_state.value is ImportUiState.Working) return
        viewModelScope.launch {
            _state.value = ImportUiState.Working(ImportUiState.Stage.PROBING)

            val projectId = UUID.randomUUID().toString()
            val placeholder = Project(
                id = projectId,
                title = "New clip",
                language = language,
                durationMs = 0,
                width = 0,
                height = 0,
                accentHue = accentHueFor(projectId),
                updatedAtEpochMs = System.currentTimeMillis(),
                captionCount = 0,
                status = ProjectStatus.IMPORTING,
                sourceUri = uri.toString(),
            )
            // The project exists from the first frame of the import.
            repository.createProject(placeholder)

            val metadata = probe.probe(uri)
            val limits = ImportLimits(maxDurationMs = settings.maxImportDurationMs.first())
            val failure = validateImport(metadata, limits, fileStore.freeBytes())
            if (failure != null || metadata == null) {
                val reason = failure ?: ImportFailure(ImportFailureReason.UNREADABLE)
                repository.updateProject(
                    placeholder.copy(
                        status = ProjectStatus.FAILED,
                        importError = reason.detail ?: reason.reason.name,
                        updatedAtEpochMs = System.currentTimeMillis(),
                    ),
                )
                _state.value = ImportUiState.Failed(reason, projectId)
                return@launch
            }

            _state.value = ImportUiState.Working(ImportUiState.Stage.COPYING)
            val path = fileStore.copyIntoAppStorage(projectId, uri, metadata.mimeType)
            if (path == null) {
                val reason = ImportFailure(ImportFailureReason.UNREADABLE, "copy failed")
                repository.updateProject(
                    placeholder.copy(
                        status = ProjectStatus.FAILED,
                        importError = reason.detail,
                        updatedAtEpochMs = System.currentTimeMillis(),
                    ),
                )
                _state.value = ImportUiState.Failed(reason, projectId)
                return@launch
            }

            val project = placeholder.copy(
                durationMs = metadata.durationMs,
                width = metadata.displayWidth,
                height = metadata.displayHeight,
                rotationDegrees = metadata.rotationDegrees,
                hasAudioTrack = metadata.hasAudioTrack,
                mimeType = metadata.mimeType,
                sourcePath = path,
                status = ProjectStatus.READY,
                captionCount = 0,
                importError = null,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
            repository.updateProject(project)

            // Phase 5 replaces this with a real transcription provider. The editor
            // only ever sees a document, so nothing downstream changes.
            _state.value = ImportUiState.Working(ImportUiState.Stage.CAPTIONING)
            val captions = transcriber.transcribe(
                text = sampleTranscriptFor(language),
                projectId = projectId,
                durationMs = metadata.durationMs,
                language = language,
            )
            repository.saveCaptions(EditorDocument.of(projectId, metadata.durationMs, captions))

            _state.value = ImportUiState.Imported(projectId)
            if (extraClips > 0) {
                // The screen surfaces "one clip at a time" from this count.
            }
        }
    }

    private fun accentHueFor(seed: String): Float = (seed.hashCode() and 0x7fffffff % 360).toFloat()

    private fun sampleTranscriptFor(language: LanguageTag): String = when (language) {
        LanguageTag.AMHARIC ->
            "ሰላም፣ ዛሬ ገበያውን እንጎለናለን። እዚህ ያሉት ነጥብ ሻይ ከሰላም አካባቢ ይመጡል። በዋነኝነት የሚከበሩት ከላይ 50 ብር ያልበሉ። እባክዎ ይከተሉን።"
        LanguageTag.AFAN_AOROMO ->
            "Akkam bultan. Har'a gabaa seenynna. Eega fi halluu qarshii kuma hin kafaltu. Ijattooof nu wajjiin ta'i."
        LanguageTag.TIGRINYA ->
            "ሰላም፣ ሎሚ ናይ ዕለት ዕታዊ ንቕድሕ ኣለዋ። እዚ ንሕጺሩ ካብ ከባቢ ይምጻን እዩ። በጃኹም ተኸታተሉን።"
        LanguageTag.SOMALI ->
            "Salaan. Maalin wanaagsan, waxaan soo bandhiginaynaa suuqa. Midab kasta iyo midab kale waa bilaash. Raacnaa."
        LanguageTag.ENGLISH ->
            "Morning, and welcome to the market. Everything you see here comes straight from the farm. First fifty people eat free. Follow along for more."
    }

    private fun defaultLanguage(): LanguageTag {
        val device = java.util.Locale.getDefault().language
        return LanguageTag.entries.firstOrNull { it.code == device } ?: LanguageTag.ENGLISH
    }
}
