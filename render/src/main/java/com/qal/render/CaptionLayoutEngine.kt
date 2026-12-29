package com.qal.render

import com.qal.model.Caption
import com.qal.model.Word
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The single source of truth for *where* caption text goes.
 *
 * Input: the captions, a style, a timestamp and the frame. Output: a
 * [CaptionLayout] of pixel geometry. It is a pure function — no Android, no clock,
 * no random — so:
 *
 * * the preview and the export cannot disagree, because they both call this;
 * * seeking to 4.2 s and playing through 4.2 s produce the same layout;
 * * every preset can be golden-tested on a JVM.
 *
 * Animations are expressed as functions of `timeMs - caption.startMs`, never as
 * coroutines or frame counters, which is what makes the last two points true.
 */
class CaptionLayoutEngine(
    private val measurer: TextMeasurer = TextMeasurer.Approximate,
) {

    fun layout(
        captions: List<Caption>,
        style: CaptionStyle,
        timeMs: Long,
        frame: FrameSpec,
        isEthiopic: Boolean = false,
    ): CaptionLayout {
        val caption = captions.firstOrNull { it.startMs <= timeMs && timeMs < it.endMs }
            ?: return CaptionLayout.empty(frame, timeMs)

        val sizePx = frame.heightPx * style.sizeFraction
        val text = if (style.uppercase) caption.text.uppercase() else caption.text
        if (text.isBlank()) return CaptionLayout.empty(frame, timeMs)

        val horizontalPadding = frame.widthPx * style.background.horizontalPaddingFraction
        val verticalPadding = frame.heightPx * style.background.verticalPaddingFraction
        val maxWidth = frame.usableWidthPx - horizontalPadding * 2f
        val lineHeight = style.effectiveLineHeight(sizePx, isEthiopic)

        val elapsed = timeMs - caption.startMs
        val remaining = caption.endMs - timeMs
        val animation = WordAnimationState(caption, style, elapsed, text.length)

        val lines = wrap(
            text = text,
            style = style,
            sizePx = sizePx,
            maxWidth = maxWidth,
            lineHeight = lineHeight,
            maxLines = style.maxLines,
            isEthiopic = isEthiopic,
            animation = animation,
        )
        if (lines.isEmpty()) return CaptionLayout.empty(frame, timeMs)

        val blockAlpha = when (style.animation) {
            AnimationKind.FADE, AnimationKind.POP -> fadeInOut(elapsed, remaining)
            else -> 1f
        }
        val blockScale = when (style.animation) {
            AnimationKind.POP -> popScale(elapsed)
            else -> 1f
        }

        val blockHeight = lines.size * lineHeight + verticalPadding * 2f
        val blockWidth = (lines.maxOf { it.widthPx } + horizontalPadding * 2f)
            .coerceAtMost(frame.usableWidthPx)

        val bottomY = when (style.placement) {
            CaptionPlacement.BOTTOM ->
                frame.heightPx * (1f - frame.safeBottom - style.bottomInsetFraction)
            CaptionPlacement.LOWER_THIRD ->
                frame.heightPx * (1f - frame.safeBottom - 0.20f)
            CaptionPlacement.CENTER ->
                frame.heightPx * (frame.safeTop + (1f - frame.safeTop - frame.safeBottom) / 2f) + blockHeight / 2f
            CaptionPlacement.TOP ->
                frame.heightPx * frame.safeTop + blockHeight
        }

        val blockTop = bottomY - blockHeight
        val minLeft = frame.widthPx * frame.safeStart
        val maxLeft = max(minLeft, frame.widthPx * (1f - frame.safeEnd) - blockWidth)
        val blockLeft = when (style.alignment) {
            TextAlign2.START -> frame.widthPx * frame.safeStart + horizontalPadding
            TextAlign2.END -> frame.widthPx * (1f - frame.safeEnd) - horizontalPadding - blockWidth
            TextAlign2.CENTER -> (frame.widthPx - blockWidth) / 2f
        }.coerceIn(minLeft, maxLeft)

        val background = if (style.background.enabled) {
            LayoutBlock(
                leftPx = blockLeft - horizontalPadding,
                topPx = blockTop - verticalPadding,
                rightPx = blockLeft + blockWidth + horizontalPadding,
                bottomPx = bottomY + verticalPadding,
                cornerPx = frame.heightPx * style.background.cornerFraction,
                alpha = blockAlpha,
                backgroundColor = style.background.color,
            )
        } else {
            null
        }

        val laidOut = lines.mapIndexed { index, line ->
            val baseline = blockTop + index * lineHeight + sizePx * 0.82f
            line.copy(
                leftPx = blockLeft,
                baselinePx = baseline,
                alpha = blockAlpha,
                words = line.words.map { word ->
                    word.copy(
                        leftPx = blockLeft + word.leftPx,
                        baselinePx = baseline,
                        alpha = word.alpha * blockAlpha,
                    )
                },
            )
        }

        val lowerThirdBar = if (style.placement == CaptionPlacement.LOWER_THIRD) {
            LayoutBar(
                leftPx = blockLeft - horizontalPadding,
                topPx = blockTop - verticalPadding,
                rightPx = blockLeft - horizontalPadding + frame.widthPx * 0.008f,
                bottomPx = bottomY + verticalPadding,
                color = style.highlightColor,
                alpha = blockAlpha,
            )
        } else {
            null
        }

        val layout = CaptionLayout(
            frameWidthPx = frame.widthPx,
            frameHeightPx = frame.heightPx,
            timeMs = timeMs,
            captionId = caption.id,
            lines = laidOut,
            block = background,
            lowerThirdBar = lowerThirdBar,
        )
        return if (blockScale == 1f) layout else layout.scaled(blockScale, frame)
    }

    /** Applies a uniform scale about the block centre, for the POP preset. */
    private fun CaptionLayout.scaled(scale: Float, frame: FrameSpec): CaptionLayout {
        val centreX = frame.widthPx / 2f
        val centreY = ((block?.topPx ?: 0f) + (block?.bottomPx ?: 0f)) / 2f
        return copy(
            lines = lines.map { line ->
                line.copy(
                    leftPx = centreX + (line.leftPx - centreX) * scale,
                    baselinePx = centreY + (line.baselinePx - centreY) * scale,
                    widthPx = line.widthPx * scale,
                    heightPx = line.heightPx * scale,
                    words = line.words.map { word ->
                        word.copy(
                            leftPx = centreX + (word.leftPx - centreX) * scale,
                            baselinePx = centreY + (word.baselinePx - centreY) * scale,
                            scale = word.scale * scale,
                        )
                    },
                )
            },
            block = block?.let {
                it.copy(
                    leftPx = centreX + (it.leftPx - centreX) * scale,
                    rightPx = centreX + (it.rightPx - centreX) * scale,
                    topPx = centreY + (it.topPx - centreY) * scale,
                    bottomPx = centreY + (it.bottomPx - centreY) * scale,
                )
            },
        )
    }

    private fun wrap(
        text: String,
        style: CaptionStyle,
        sizePx: Float,
        maxWidth: Float,
        lineHeight: Float,
        maxLines: Int,
        isEthiopic: Boolean,
        animation: WordAnimationState,
    ): List<LayoutLine> {
        val words = text.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()

        val spaceWidth = measurer.measureWidth(" ", style, sizePx)
        val lines = ArrayList<LayoutLine>()
        var current = ArrayList<String>()
        var currentWidth = 0f
        var charCursor = 0
        var wordCursor = 0

        for (word in words) {
            val wordWidth = measurer.measureWidth(word, style, sizePx)
            val added = if (current.isEmpty()) wordWidth else spaceWidth + wordWidth
            if (current.isNotEmpty() && currentWidth + added > maxWidth) {
                lines += buildLine(
                    words = current,
                    style = style,
                    sizePx = sizePx,
                    lineHeight = lineHeight,
                    spaceWidth = spaceWidth,
                    animation = animation,
                    firstWordIndex = wordCursor - current.size,
                    firstCharIndex = charCursor - current.sumOf { it.length + 1 },
                )
                current = ArrayList()
                currentWidth = 0f
            }
            current += word
            currentWidth += if (current.size == 1) wordWidth else spaceWidth + wordWidth
            charCursor += word.length + 1
            wordCursor++
        }
        if (current.isNotEmpty()) {
            lines += buildLine(
                words = current,
                style = style,
                sizePx = sizePx,
                lineHeight = lineHeight,
                spaceWidth = spaceWidth,
                animation = animation,
                firstWordIndex = wordCursor - current.size,
                firstCharIndex = charCursor - current.sumOf { it.length + 1 },
            )
        }

        return if (lines.size <= maxLines) {
            lines
        } else {
            val kept = lines.take(maxLines - 1).toMutableList()
            val remainder = lines.drop(maxLines - 1).joinToString(" ") { it.text }
            kept += buildLine(
                words = listOf(remainder.takeLast(MAX_TRUNCATION_CHARS) + "…"),
                style = style,
                sizePx = sizePx,
                lineHeight = lineHeight,
                spaceWidth = spaceWidth,
                animation = animation,
                firstWordIndex = 0,
                firstCharIndex = 0,
            )
            kept
        }
    }

    private fun buildLine(
        words: List<String>,
        style: CaptionStyle,
        sizePx: Float,
        lineHeight: Float,
        spaceWidth: Float,
        animation: WordAnimationState,
        firstWordIndex: Int,
        firstCharIndex: Int,
    ): LayoutLine {
        var cursor = 0f
        var charIndex = firstCharIndex
        val layoutWords = ArrayList<LayoutWord>(words.size)

        words.forEachIndexed { index, word ->
            val wordWidth = measurer.measureWidth(word, style, sizePx)
            val state = animation.stateFor(
                wordIndex = firstWordIndex + index,
                charStart = charIndex,
                charEnd = charIndex + word.length,
            )
            if (state.visibleChars > 0) {
                layoutWords += LayoutWord(
                    text = word.take(state.visibleChars),
                    leftPx = cursor,
                    baselinePx = 0f,
                    alpha = state.alpha,
                    scale = state.scale,
                    offsetYPx = state.offsetYPx,
                    color = state.color,
                )
            }
            cursor += wordWidth + spaceWidth
            charIndex += word.length + 1
        }

        return LayoutLine(
            text = layoutWords.joinToString(" ") { it.text },
            leftPx = 0f,
            baselinePx = 0f,
            widthPx = (cursor - spaceWidth).coerceAtLeast(0f),
            heightPx = lineHeight,
            alpha = 1f,
            words = layoutWords,
        )
    }

    private fun fadeInOut(elapsedMs: Long, remainingMs: Long): Float {
        val inAlpha = (elapsedMs.toFloat() / FADE_IN_MS).coerceIn(0f, 1f)
        val outAlpha = (remainingMs.toFloat() / FADE_OUT_MS).coerceIn(0f, 1f)
        return min(inAlpha, outAlpha)
    }

    /** Overshoot then settle, the classic pop. Purely a function of elapsed time. */
    private fun popScale(elapsedMs: Long): Float {
        val t = (elapsedMs.toFloat() / POP_DURATION_MS).coerceIn(0f, 1f)
        val eased = 1f - (1f - t) * (1f - t) * (1f - t)
        val overshoot = sin(t * PI * 2f) * 0.06f * (1f - t)
        return 0.82f + 0.18f * eased + overshoot
    }

    /**
     * Per-word animation state for one caption at one instant.
     *
     * Word timings come from the transcription; when a caption has none (manual
     * entry), karaoke and bounce fall back to an even split across the caption so
     * the animation still reads correctly.
     */
    private inner class WordAnimationState(
        caption: Caption,
        private val style: CaptionStyle,
        private val elapsedMs: Long,
        textLength: Int,
    ) {
        private val words: List<Word> = caption.words.sortedBy { it.index }
        private val revealedCharacters: Int = when (style.animation) {
            AnimationKind.TYPEWRITER ->
                (textLength * typewriterProgress(elapsedMs, caption.durationMs)).toInt()
            else -> Int.MAX_VALUE
        }

        private fun timingFor(index: Int, total: Int): Pair<Long, Long> {
            val word = words.getOrNull(index)
            if (word != null) return word.startMs to word.endMs
            val span = caption.durationMs.coerceAtLeast(1)
            val share = span / total.coerceAtLeast(1)
            val start = caption.startMs + share * index
            return start to (start + share)
        }

        fun stateFor(wordIndex: Int, charStart: Int, charEnd: Int): WordState {
            val (wordStart, _) = timingFor(wordIndex, words.size.coerceAtLeast(1))
            val sung = caption.startMs + elapsedMs >= wordStart
            return when (style.animation) {
                AnimationKind.KARAOKE -> WordState(
                    visibleChars = Int.MAX_VALUE,
                    alpha = 1f,
                    scale = if (sung) 1.06f else 1f,
                    offsetYPx = 0f,
                    color = if (sung) style.highlightColor else style.textColor,
                )

                AnimationKind.BOUNCE -> {
                    val phase = ((elapsedMs - (wordStart - caption.startMs)).toFloat() / BOUNCE_PERIOD_MS)
                        .coerceAtLeast(0f)
                    val decay = (1f - (elapsedMs.toFloat() / BOUNCE_DURATION_MS)).coerceIn(0f, 1f)
                    val bounce = abs(sin(phase * PI)) * decay
                    WordState(
                        visibleChars = Int.MAX_VALUE,
                        alpha = 1f,
                        scale = 1f + bounce * 0.12f,
                        offsetYPx = -bounce * BOUNCE_AMPLITUDE_FRACTION,
                        color = null,
                    )
                }

                AnimationKind.TYPEWRITER -> {
                    val visible = (revealedCharacters - charStart).coerceIn(0, charEnd - charStart)
                    WordState(
                        visibleChars = visible,
                        alpha = 1f,
                        scale = 1f,
                        offsetYPx = 0f,
                        color = null,
                    )
                }

                else -> WordState(
                    visibleChars = Int.MAX_VALUE,
                    alpha = 1f,
                    scale = 1f,
                    offsetYPx = 0f,
                    color = null,
                )
            }
        }
    }

    data class WordState(
        /** How many characters of the word to draw; `Int.MAX_VALUE` means all of it. */
        val visibleChars: Int,
        val alpha: Float,
        val scale: Float,
        val offsetYPx: Float,
        val color: Long?,
    )
}

/**
 * How much of a caption has been typed at [elapsedMs].
 *
 * The reveal finishes before the caption ends so the last words are readable for a
 * beat instead of disappearing the instant they appear.
 */
fun typewriterProgress(elapsedMs: Long, durationMs: Long): Float {
    if (durationMs <= 0L) return 1f
    val fraction = elapsedMs.toFloat() / durationMs
    return (fraction / 0.72f).coerceIn(0f, 1f)
}

private const val FADE_IN_MS = 120L
private const val FADE_OUT_MS = 140L
private const val POP_DURATION_MS = 220L
private const val BOUNCE_PERIOD_MS = 320L
private const val BOUNCE_DURATION_MS = 900L
private const val BOUNCE_AMPLITUDE_FRACTION = 0.012f
private const val MAX_TRUNCATION_CHARS = 42
private const val PI = 3.14159265f
