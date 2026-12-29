package com.qal.editor

import com.qal.model.Caption
import com.qal.model.CaptionWarning
import com.qal.model.EditorTool
import com.qal.model.FakeTranscriber
import com.qal.model.Project
import com.qal.model.SampleData
import com.qal.model.Waveform

/** Where autosave is, for the small "Saved" indicator. */
enum class AutosaveState { Idle, Saving, Saved, Error }

/**
 * The whole editor screen as one immutable value.
 *
 * The ViewModel emits this; the composables only render it and send events back.
 * Nothing in the UI mutates captions directly, which is what makes the split/merge
 * animations safe: they are driven by the document, not by gesture callbacks.
 */
data class EditorUiState(
    val project: Project,
    val captions: List<Caption>,
    val activeCaptionId: String? = captions.firstOrNull()?.id,
    val openTool: EditorTool? = null,
    val sheetProgress: Float = 0f,
    val leftHanded: Boolean = false,
    val isPlaying: Boolean = false,
    val playbackPositionMs: Long = 0L,
    val isScrubbing: Boolean = false,
    val pixelsPerSecond: Float = 40f,
    val waveform: Waveform? = null,
    val isWaveformLoading: Boolean = false,
    val waveformError: String? = null,
    val warnings: List<CaptionWarning> = emptyList(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val tapRetimeMode: Boolean = false,
    val loopCaptionId: String? = null,
    val safeZoneVisible: Boolean = false,
    val autosave: AutosaveState = AutosaveState.Idle,
    val style: com.qal.render.CaptionStyle = com.qal.render.CaptionStyle.forPreset(com.qal.render.CaptionPreset.CLEAN),
    val brandPresets: List<com.qal.model.BrandPresetRecord> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
) {
    val activeCaption: Caption? get() = captions.firstOrNull { it.id == activeCaptionId }

    /** Half detent at 0, full detent at 1. */
    val sheetProgressFraction: Float get() = sheetProgress.coerceIn(0f, 1f)

    val zoomFraction: Float
        get() {
            val range = MAX_PIXELS_PER_SECOND - MIN_PIXELS_PER_SECOND
            return if (range <= 0f) 0f else ((pixelsPerSecond - MIN_PIXELS_PER_SECOND) / range).coerceIn(0f, 1f)
        }

    val visibleWindowMs: Long
        get() = if (pixelsPerSecond <= 0f) project.durationMs else project.durationMs

    fun captionAt(ms: Long): Caption? =
        captions.firstOrNull { it.startMs <= ms && ms < it.endMs }
            ?: captions.minByOrNull { kotlin.math.abs(it.startMs - ms) }

    val loopCaption: Caption? get() = captions.firstOrNull { it.id == loopCaptionId }

    companion object {
        const val MIN_PIXELS_PER_SECOND = 8f
        const val MAX_PIXELS_PER_SECOND = 400f
    }
}

/** Sample state for previews: sample captions with word timings attached. */
fun sampleEditorState(): EditorUiState {
    val project = SampleData.project("p-market-am")
    val words = FakeTranscriber(maxCharsPerCaption = 40).transcribe(
        text = SampleData.captions.joinToString(" ") { it.text },
        projectId = project.id,
        durationMs = project.durationMs,
        language = project.language,
    )
    return EditorUiState(
        project = project,
        captions = SampleData.captions.zip(words).map { (caption, generated) ->
            caption.copy(projectId = project.id, words = generated.words)
        },
        pixelsPerSecond = 40f,
    )
}
