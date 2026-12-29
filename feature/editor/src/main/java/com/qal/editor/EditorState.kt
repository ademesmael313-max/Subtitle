package com.qal.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import com.qal.model.Caption
import com.qal.model.EditorTool
import com.qal.model.Project

/**
 * Editor UI state.
 *
 * Phase 2 keeps this in a plain state holder: there is no repository yet, so a
 * ViewModel would only be ceremony. The shape is the one a ViewModel will own in
 * phase 3 (immutable state out, events in), which is why the events are already
 * explicit methods.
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
) {
    val activeCaption: Caption? get() = captions.firstOrNull { it.id == activeCaptionId }

    /** Half detent at 0, full detent at 1. */
    val sheetProgressFraction: Float get() = sheetProgress.coerceIn(0f, 1f)
}

class EditorStateHolder(initial: EditorUiState) {

    var state by mutableStateOf(initial)
        private set

    fun openTool(tool: EditorTool) {
        state = state.copy(openTool = tool, sheetProgress = 0f)
    }

    fun closeSheet() {
        state = state.copy(openTool = null, sheetProgress = 0f)
    }

    fun dragSheet(fraction: Float) {
        state = state.copy(sheetProgress = fraction.coerceIn(0f, 1f))
    }

    fun settleSheet() {
        val settled = if (state.sheetProgress > 0.5f) 1f else 0f
        state = state.copy(sheetProgress = settled)
    }

    fun selectCaption(id: String) {
        state = state.copy(activeCaptionId = id)
    }

    fun togglePlayback() {
        state = state.copy(isPlaying = !state.isPlaying)
    }

    fun seek(positionMs: Long) {
        state = state.copy(playbackPositionMs = positionMs.coerceIn(0, state.project.durationMs))
    }

    fun toggleLeftHanded() {
        state = state.copy(leftHanded = !state.leftHanded)
    }

    fun updateCaptionText(id: String, text: String) {
        val updated = state.captions.map { if (it.id == id) it.copy(text = text) else it }
        state = state.copy(captions = updated)
    }
}

/** Sample state for previews and for the shell before import exists. */
fun sampleEditorState(): EditorUiState = EditorUiState(
    project = com.qal.model.SampleData.project("p-market-am"),
    captions = com.qal.model.SampleData.captions,
)

/** Convenience for tests and previews that need a mutable list. */
fun List<Caption>.asStateList() = toMutableStateList()
