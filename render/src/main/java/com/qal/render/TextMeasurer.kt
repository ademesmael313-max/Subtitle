package com.qal.render

/**
 * Measures a string in pixels.
 *
 * The layout engine talks to text only through this interface, which is what makes
 * it testable on a plain JVM: production passes a `TextPaint` measurement, tests
 * pass an approximate per-character width. Nothing in the engine knows about
 * Android, so a golden layout can be asserted without a device.
 */
fun interface TextMeasurer {
    fun measureWidth(text: String, style: CaptionStyle, sizePx: Float): Float

    companion object {
        /**
         * Deterministic approximation used by tests and by the preview before the
         * real font is measured. Latin averages ~0.55 em, Ethiopic ~0.62 em.
         */
        val Approximate = TextMeasurer { text, _, sizePx ->
            val average = if (text.any { it.code in 0x1200..0x137F || it.code in 0x1380..0x139F }) 0.62f else 0.55f
            text.length * sizePx * average
        }
    }
}
