package com.qal.model

/**
 * The editor's view state, persisted per project.
 *
 * Captions live in the `captions` table; this row holds everything that is only
 * meaningful while someone is editing: which card is active, how far the timeline
 * is zoomed, where the playhead is, which caption is looping. It is written with
 * the same debounce as the captions, so a process death mid-edit restores the
 * exact screen the creator left.
 */
data class EditorStateRecord(
    val projectId: String,
    val activeCaptionId: String? = null,
    val openTool: EditorTool? = null,
    val pixelsPerSecond: Float = DEFAULT_PIXELS_PER_SECOND,
    val playheadMs: Long = 0L,
    val loopCaptionId: String? = null,
    val safeZoneVisible: Boolean = false,
    val leftHanded: Boolean = false,
    val updatedAtEpochMs: Long = 0L,
) {
    companion object {
        const val DEFAULT_PIXELS_PER_SECOND = 40f
        const val MIN_PIXELS_PER_SECOND = 8f
        const val MAX_PIXELS_PER_SECOND = 400f
    }
}
