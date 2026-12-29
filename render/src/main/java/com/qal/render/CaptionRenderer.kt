package com.qal.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import com.qal.model.Caption

/**
 * Draws one frame of captions.
 *
 * This is the *only* place in the app that turns caption text into pixels. The
 * preview calls it with the Compose canvas; the export pipeline calls it with the
 * frame canvas handed over by Media3. Both pass the same [FrameSpec], so a frame at
 * 1080×1920 is byte-identical whichever path produced it.
 *
 * Shaping is left to the platform text stack (HarfBuzz on Android): the paint is
 * never switched to linear text, and Ethiopic words are drawn with the Ethiopic
 * typeface so the Ge'ez shaping and the Ethiopic wordspace behave correctly,
 * including on mixed Latin/Ethiopic lines.
 */
class CaptionRenderer(
    private val engine: CaptionLayoutEngine = CaptionLayoutEngine(),
    private val fontBook: FontBook? = null,
) {
    private val paint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        isSubpixelText = true
        isDither = true
        hinting = Paint.HINTING_ON
    }

    private val outlinePaint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    /**
     * Draws the captions active at [timeMs] into [canvas].
     *
     * @param isEthiopic set when the caption language uses the Ge'ez script, which
     *   widens the line height so descenders and the Ethiopic wordspace are not
     *   clipped.
     */
    fun drawFrame(
        canvas: Canvas,
        frame: FrameSpec,
        captions: List<Caption>,
        style: CaptionStyle,
        timeMs: Long,
        isEthiopic: Boolean = false,
    ) {
        val layout = engine.layout(captions, style, timeMs, frame, isEthiopic)
        if (layout.isEmpty) return

        val sizePx = frame.heightPx * style.sizeFraction
        val typeface = fontBook?.typeface(style.font) ?: Typeface.DEFAULT

        layout.lowerThirdBar?.let { bar ->
            canvas.saveLayer(bar.leftPx, bar.topPx, bar.rightPx, bar.bottomPx, null)
            paint.style = Paint.Style.FILL
            paint.color = bar.color.toInt()
            paint.alpha = (bar.alpha * 255f).toInt().coerceIn(0, 255)
            paint.setShadowLayer(0f, 0f, 0f, 0)
            canvas.drawRect(bar.leftPx, bar.topPx, bar.rightPx, bar.bottomPx, paint)
            canvas.restore()
        }

        layout.block?.let { block ->
            canvas.saveLayer(block.leftPx, block.topPx, block.rightPx, block.bottomPx, null)
            paint.style = Paint.Style.FILL
            paint.color = block.backgroundColor.toInt()
            paint.alpha = (block.alpha * 255f).toInt().coerceIn(0, 255)
            paint.setShadowLayer(0f, 0f, 0f, 0)
            canvas.drawRoundRect(
                block.leftPx,
                block.topPx,
                block.rightPx,
                block.bottomPx,
                block.cornerPx,
                block.cornerPx,
                paint,
            )
            canvas.restore()
        }

        val perWord = style.animation == AnimationKind.KARAOKE ||
            style.animation == AnimationKind.BOUNCE ||
            style.animation == AnimationKind.TYPEWRITER

        layout.lines.forEach { line ->
            if (perWord) {
                line.words.forEach { word ->
                    drawWord(canvas, word, line, style, sizePx, typeface)
                }
            } else {
                drawLine(canvas, line, style, sizePx, typeface)
            }
        }
    }

    private fun drawLine(
        canvas: Canvas,
        line: LayoutLine,
        style: CaptionStyle,
        sizePx: Float,
        typeface: Typeface,
    ) {
        if (line.text.isBlank()) return
        paint.typeface = typeface
        paint.textSize = sizePx
        paint.letterSpacing = style.letterSpacingEm
        paint.color = style.textColor.toInt()
        paint.alpha = (line.alpha * 255f).toInt().coerceIn(0, 255)
        paint.style = Paint.Style.FILL
        applyShadow(style, sizePx)

        drawOutline(canvas, line.text, line.leftPx, line.baselinePx, sizePx, typeface, style, line.alpha)
        canvas.drawText(line.text, line.leftPx, line.baselinePx, paint)
    }

    private fun drawWord(
        canvas: Canvas,
        word: LayoutWord,
        line: LayoutLine,
        style: CaptionStyle,
        sizePx: Float,
        typeface: Typeface,
    ) {
        if (word.text.isBlank() || word.alpha <= 0f) return
        paint.typeface = typeface
        paint.textSize = sizePx * word.scale
        paint.letterSpacing = style.letterSpacingEm
        paint.color = (word.color ?: style.textColor).toInt()
        paint.alpha = (word.alpha * 255f).toInt().coerceIn(0, 255)
        paint.style = Paint.Style.FILL
        applyShadow(style, sizePx * word.scale)

        val baseline = line.baselinePx + word.offsetYPx * line.heightPx
        drawOutline(
            canvas,
            word.text,
            word.leftPx,
            baseline,
            sizePx * word.scale,
            typeface,
            style,
            word.alpha,
        )
        canvas.drawText(word.text, word.leftPx, baseline, paint)
    }

    private fun drawOutline(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        sizePx: Float,
        typeface: Typeface,
        style: CaptionStyle,
        alpha: Float,
    ) {
        if (style.outlineWidthFraction <= 0f) return
        outlinePaint.typeface = typeface
        outlinePaint.textSize = sizePx
        outlinePaint.letterSpacing = style.letterSpacingEm
        outlinePaint.color = style.outlineColor.toInt()
        outlinePaint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
        outlinePaint.strokeWidth = sizePx * style.outlineWidthFraction * 24f
        outlinePaint.setShadowLayer(0f, 0f, 0f, 0)
        canvas.drawText(text, x, y, outlinePaint)
    }

    private fun applyShadow(style: CaptionStyle, sizePx: Float) {
        if (style.shadowRadiusFraction <= 0f) {
            paint.setShadowLayer(0f, 0f, 0f, 0)
            return
        }
        paint.setShadowLayer(
            sizePx * style.shadowRadiusFraction * 6f,
            0f,
            sizePx * style.shadowOffsetFraction * 6f,
            style.outlineColor.toInt() or (0xAA shl 24),
        )
    }
}
