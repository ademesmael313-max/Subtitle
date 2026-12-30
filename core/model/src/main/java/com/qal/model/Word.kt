package com.qal.model

/**
 * One recognised word with its own timing.
 *
 * Words are the snapping grid of the timeline: handles magnetise to word
 * boundaries, and split uses them as the cut point. Times are integer
 * milliseconds everywhere so the database, the renderer and the UI never
 * disagree about a rounding.
 */
data class Word(
    val id: String,
    val captionId: String,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val confidence: Float? = null,
    val index: Int = 0,
) {
    init {
        require(startMs >= 0) { "word start must not be negative" }
        require(endMs >= startMs) { "word end must not precede its start" }
    }

    val durationMs: Long get() = endMs - startMs

    val midpointMs: Long get() = startMs + durationMs / 2
}

/** The snapping grid for a set of captions: every word edge, plus caption edges. */
fun List<Caption>.wordBoundaries(): List<Long> {
    val boundaries = ArrayList<Long>(size * 4)
    forEach { caption ->
        boundaries += caption.startMs
        boundaries += caption.endMs
        caption.words.forEach {
            boundaries += it.startMs
            boundaries += it.endMs
        }
    }
    return boundaries.filter { it >= 0 }.distinct().sorted()
}
