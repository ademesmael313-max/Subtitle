package com.qal.render

/**
 * The result of laying one frame out: pure geometry and colour, no drawing.
 *
 * The Canvas renderer and the golden tests both consume this. Because it is plain
 * data, "does the preview match the export at 4.2 s?" becomes a comparison of two
 * `CaptionLayout` values rather than a pixel diff.
 */
data class CaptionLayout(
    val frameWidthPx: Int,
    val frameHeightPx: Int,
    val timeMs: Long,
    val captionId: String?,
    val lines: List<LayoutLine> = emptyList(),
    val block: LayoutBlock? = null,
    val lowerThirdBar: LayoutBar? = null,
) {
    val isEmpty: Boolean get() = lines.isEmpty()

    /** Total text height, used by tests to assert the block fits the safe area. */
    val textHeightPx: Float get() = lines.size * (lines.firstOrNull()?.heightPx ?: 0f)

    companion object {
        fun empty(frame: FrameSpec, timeMs: Long): CaptionLayout = CaptionLayout(
            frameWidthPx = frame.widthPx,
            frameHeightPx = frame.heightPx,
            timeMs = timeMs,
            captionId = null,
        )
    }
}

data class LayoutBlock(
    val leftPx: Float,
    val topPx: Float,
    val rightPx: Float,
    val bottomPx: Float,
    val cornerPx: Float,
    val alpha: Float,
    val backgroundColor: Long,
)

data class LayoutLine(
    val text: String,
    val leftPx: Float,
    val baselinePx: Float,
    val widthPx: Float,
    val heightPx: Float,
    val alpha: Float,
    val words: List<LayoutWord>,
)

data class LayoutWord(
    val text: String,
    val leftPx: Float,
    val baselinePx: Float,
    val alpha: Float,
    val scale: Float,
    val offsetYPx: Float,
    val color: Long?,
)

data class LayoutBar(
    val leftPx: Float,
    val topPx: Float,
    val rightPx: Float,
    val bottomPx: Float,
    val color: Long,
    val alpha: Float,
)
