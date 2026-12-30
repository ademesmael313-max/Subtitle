package com.qal.model

/**
 * Confidence ranking for the "Next doubt" control.
 *
 * Phase 5 already stored a per-word confidence value. This ranks the words in a
 * cue so the editor can take the user to the one most likely to be wrong, instead
 * of making them read every line of a long video.
 *
 * ## The rule that governs the whole feature
 *
 * Confidence is only shown when a provider actually returned it. A word with
 * `confidence == null` is **not** treated as low confidence and **not** treated as
 * high confidence — it is absent from the ranking entirely, and when every word in
 * the cue is absent the heatmap and "Next doubt" are not rendered at all.
 *
 * That distinction is why the ranking lives in one function rather than being
 * scattered through the UI: a null and a zero look identical once drawn as a
 * colour, and inventing a zero would paint the whole timeline red on providers
 * that report nothing.
 *
 * Pure logic, no Android imports, so it is testable on the JVM — and so the
 * ranking cannot drift from the colour the renderer draws.
 */
object Confidence {

    /**
     * Below this, a word is considered doubtful.
     *
     * This is a presentation threshold, not a provider claim: providers return
     * differently-scaled numbers, and none of them document their calibration. It
     * is a heuristic for "worth a look", which is why it is a single named constant
     * rather than a magic number in a composable.
     */
    const val DOUBT_THRESHOLD: Float = 0.6f

    /** How strongly a word should be marked, as a stable key for the renderer. */
    enum class Level { Doubtful, Moderate, Confident }

    /**
     * Rank the words of one cue, most doubtful first.
     *
     * Words without a confidence value are omitted. Ties break by position in the
     * cue, so "Next doubt" moves forward through the clip rather than jumping
     * between equally-bad words.
     */
    fun rank(words: List<Word>): List<Ranked> {
        val scored = words.mapIndexed { index, word ->
            val value = word.confidence
            if (value == null) null else Ranked(word, index, value, levelFor(value))
        }.filterNotNull()
        return scored.sortedWith(
            compareBy<Ranked> { it.confidence }.thenBy { it.index },
        )
    }

    /**
     * The next doubtful word to look at, or null when there is nothing doubtful.
     *
     * [fromIndex] is the index of the word currently highlighted; the search
     * starts after it and wraps, so repeated presses cycle through the doubts
     * rather than stopping at the end of the clip.
     */
    fun nextDoubt(words: List<Word>, fromIndex: Int = -1): Ranked? {
        val ranked = rank(words)
        val doubtful = ranked.filter { it.level != Level.Confident }
        if (doubtful.isEmpty()) return null
        val after = doubtful.filter { it.index > fromIndex }
        return (after.ifEmpty { doubtful }).first()
    }

    /** True when any word in [words] carries a confidence value at all. */
    fun hasAny(words: List<Word>): Boolean = words.any { it.confidence != null }

    /** True when every word carries a confidence value — a complete heatmap. */
    fun hasAll(words: List<Word>): Boolean = words.isNotEmpty() && words.all { it.confidence != null }

    private fun levelFor(value: Float): Level = when {
        value < DOUBT_THRESHOLD -> Level.Doubtful
        value < MODERATE_THRESHOLD -> Level.Moderate
        else -> Level.Confident
    }

    private const val MODERATE_THRESHOLD: Float = 0.85f

    /** One word with its confidence, its position in the cue, and its level. */
    data class Ranked(
        val word: Word,
        val index: Int,
        val confidence: Float,
        val level: Level,
    )
}
