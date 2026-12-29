package com.qal.model

/**
 * Reading-speed and layout limits, per script.
 *
 * Ethiopic glyphs are taller and wider than Latin ones at the same point size,
 * and Amharic words carry more information per character, so the same character
 * budget reads slower. The limits are data, not constants buried in the UI: a
 * future language adds a row here and every warning follows.
 */
data class ScriptLimits(
    val maxCharsPerSecond: Float,
    val maxCharsPerLine: Int,
    val maxLines: Int,
    val minDurationMs: Long,
    val overlapToleranceMs: Long = DEFAULT_OVERLAP_TOLERANCE_MS,
) {
    val maxCharsPerCaption: Int get() = maxCharsPerLine * maxLines

    companion object {
        const val DEFAULT_OVERLAP_TOLERANCE_MS = 40L

        /** Latin script: Oromo, Somali, English. */
        val LATIN = ScriptLimits(
            maxCharsPerSecond = 17f,
            maxCharsPerLine = 32,
            maxLines = 2,
            minDurationMs = 600L,
        )

        /** Ge'ez script: Amharic, Tigrinya. */
        val ETHIOPIC = ScriptLimits(
            maxCharsPerSecond = 12f,
            maxCharsPerLine = 22,
            maxLines = 2,
            minDurationMs = 700L,
        )

        fun forLanguage(language: LanguageTag): ScriptLimits =
            if (language.isEthiopic) ETHIOPIC else LATIN
    }
}

enum class WarningKind { OVERLAP, TOO_FAST, TOO_LONG }

data class CaptionWarning(
    val captionId: String,
    val kind: WarningKind,
    val message: String,
    val measured: Float = 0f,
    val limit: Float = 0f,
)

/**
 * Every warning a document raises, in document order.
 *
 * Overlaps are reported on the later caption (the one that moved into its
 * neighbour), reading speed on the caption that is too dense, and length on the
 * caption that will not fit the safe area.
 */
fun List<Caption>.warnings(limits: ScriptLimits): List<CaptionWarning> {
    val result = ArrayList<CaptionWarning>()
    val sorted = sortedWith(compareBy({ it.startMs }, { it.endMs }, { it.id }))

    for (index in sorted.indices) {
        val caption = sorted[index]

        val next = sorted.getOrNull(index + 1)
        if (next != null && next.startMs < caption.endMs - limits.overlapToleranceMs) {
            result += CaptionWarning(
                captionId = next.id,
                kind = WarningKind.OVERLAP,
                message = "Starts before the previous caption ends",
                measured = (caption.endMs - next.startMs).toFloat(),
                limit = limits.overlapToleranceMs.toFloat(),
            )
        }

        if (caption.durationMs > 0) {
            val cps = caption.charactersPerSecond
            if (cps > limits.maxCharsPerSecond) {
                result += CaptionWarning(
                    captionId = caption.id,
                    kind = WarningKind.TOO_FAST,
                    message = "Too fast to read",
                    measured = cps,
                    limit = limits.maxCharsPerSecond,
                )
            }
        }

        if (caption.text.length > limits.maxCharsPerCaption) {
            result += CaptionWarning(
                captionId = caption.id,
                kind = WarningKind.TOO_LONG,
                message = "Longer than the safe area",
                measured = caption.text.length.toFloat(),
                limit = limits.maxCharsPerCaption.toFloat(),
            )
        }
    }
    return result
}

/** Maps warnings onto the flags the timeline badges already know about. */
fun List<CaptionWarning>.toFlags(): Map<String, Set<CaptionFlag>> =
    groupingBy { it.captionId }
        .fold(emptySet()) { flags, warning ->
            flags + when (warning.kind) {
                WarningKind.OVERLAP -> CaptionFlag.OVERLAP
                WarningKind.TOO_FAST -> CaptionFlag.TOO_FAST
                WarningKind.TOO_LONG -> CaptionFlag.TOO_LONG
            }
        }
