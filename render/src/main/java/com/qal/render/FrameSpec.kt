package com.qal.render

/**
 * The frame being drawn.
 *
 * Everything the renderer needs about geometry, and nothing else: a preview and an
 * export at the same resolution hand over the same spec, so the two cannot drift.
 */
data class FrameSpec(
    val widthPx: Int,
    val heightPx: Int,
    /** Degrees the source was rotated by the camera; already applied to the frame. */
    val rotationDegrees: Int = 0,
    /** Fractions of the frame reserved for platform UI, per side. */
    val safeTop: Float = 0f,
    val safeBottom: Float = 0f,
    val safeStart: Float = 0f,
    val safeEnd: Float = 0f,
) {
    init {
        require(widthPx > 0 && heightPx > 0) { "frame must have positive dimensions" }
    }

    val aspectRatio: Float get() = widthPx.toFloat() / heightPx

    val usableWidthPx: Float get() = widthPx * (1f - safeStart - safeEnd)

    val usableHeightPx: Float get() = heightPx * (1f - safeTop - safeBottom)

    companion object {
        /** Reels/TikTok chrome, the defaults the preview guide draws. */
        val REELS = FrameSpec(1080, 1920, safeTop = 0.14f, safeBottom = 0.20f, safeStart = 0.06f, safeEnd = 0.06f)
        val TIKTOK = FrameSpec(1080, 1920, safeTop = 0.10f, safeBottom = 0.25f, safeStart = 0.06f, safeEnd = 0.14f)
    }
}
