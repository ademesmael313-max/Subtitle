package com.qal.model

/** Why a caption needs attention. Drives the timeline badges and the warnings. */
enum class CaptionFlag {
    LOW_CONFIDENCE,
    STALE_TRANSLATION,
    OVERLAP,
    TOO_FAST,
    TOO_LONG,
}

data class Caption(
    val id: String,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val confidence: Float,
    val translation: String? = null,
    val flags: Set<CaptionFlag> = emptySet(),
    val projectId: String = "",
    val index: Int = 0,
    /** Word-level timings; the snapping grid. Empty until transcription runs. */
    val words: List<Word> = emptyList(),
    val updatedAtEpochMs: Long = 0L,
) {
    val hasWords: Boolean get() = words.isNotEmpty()

    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0)

    /** Characters per second, the number the "too fast to read" warning uses. */
    val charactersPerSecond: Float
        get() = if (durationMs <= 0) 0f else text.length / (durationMs / 1000f)

    val timecodeLabel: String
        get() = "%d:%02d.%01d".format(
            startMs / 60_000,
            (startMs / 1000) % 60,
            (startMs % 1000) / 100,
        )
}

/** The five editor tools, in dock order. */
enum class EditorTool(val label: String) {
    TEXT("Text"),
    TIMING("Timing"),
    STYLE("Style"),
    TRANSLATE("Translate"),
    EXPORT("Export"),
}
