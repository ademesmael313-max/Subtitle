package com.qal.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule these tests exist to protect: **absent confidence is not low
 * confidence.** A provider that reports nothing must not produce a red timeline,
 * because that is indistinguishable from the provider reporting that everything
 * is wrong.
 */
class ConfidenceTest {

    private fun word(id: String, text: String, index: Int, confidence: Float?): Word =
        Word(
            id = id,
            captionId = "c1",
            text = text,
            startMs = index * 1_000L,
            endMs = (index + 1) * 1_000L,
            confidence = confidence,
            index = index,
        )

    @Test
    fun `words without a confidence value are not ranked at all`() {
        val words = listOf(
            word("w1", "one", 0, 0.2f),
            word("w2", "two", 1, null),
            word("w3", "three", 2, 0.9f),
        )

        val ranked = Confidence.rank(words)

        assertEquals(2, ranked.size)
        assertFalse(ranked.any { it.word.id == "w2" })
    }

    @Test
    fun `a cue with no confidence anywhere reports no doubts`() {
        val words = listOf(
            word("w1", "one", 0, null),
            word("w2", "two", 1, null),
        )

        assertTrue(Confidence.rank(words).isEmpty())
        assertNull(Confidence.nextDoubt(words))
        assertFalse(Confidence.hasAny(words))
        assertFalse(Confidence.hasAll(words))
    }

    @Test
    fun `the least confident word comes first`() {
        val words = listOf(
            word("w1", "one", 0, 0.9f),
            word("w2", "two", 1, 0.1f),
            word("w3", "three", 2, 0.5f),
        )

        val ranked = Confidence.rank(words)

        assertEquals("w2", ranked[0].word.id)
        assertEquals("w3", ranked[1].word.id)
        assertEquals("w1", ranked[2].word.id)
    }

    @Test
    fun `ties keep their reading order so next doubt moves forward`() {
        val words = listOf(
            word("w1", "one", 0, 0.1f),
            word("w2", "two", 1, 0.1f),
            word("w3", "three", 2, 0.1f),
        )

        val ranked = Confidence.rank(words)

        assertEquals(listOf("w1", "w2", "w3"), ranked.map { it.word.id })
    }

    @Test
    fun `next doubt skips confident words`() {
        val words = listOf(
            word("w1", "one", 0, 0.95f),
            word("w2", "two", 1, 0.3f),
            word("w3", "three", 2, 0.99f),
        )

        assertEquals("w2", Confidence.nextDoubt(words)?.word?.id)
    }

    @Test
    fun `next doubt wraps around so repeated presses cycle the clip`() {
        val words = listOf(
            word("w1", "one", 0, 0.2f),
            word("w2", "two", 1, 0.4f),
        )

        val first = Confidence.nextDoubt(words, fromIndex = -1)
        assertEquals("w1", first?.word?.id)

        val second = Confidence.nextDoubt(words, fromIndex = first!!.index)
        assertEquals("w2", second?.word?.id)

        // Past the end, the search wraps rather than returning nothing.
        val wrapped = Confidence.nextDoubt(words, fromIndex = second!!.index)
        assertEquals("w1", wrapped?.word?.id)
    }

    @Test
    fun `everything confident means no doubts to jump to`() {
        val words = listOf(
            word("w1", "one", 0, 0.99f),
            word("w2", "two", 1, 0.95f),
        )

        assertNull(Confidence.nextDoubt(words))
    }

    @Test
    fun `levels are assigned against the documented thresholds`() {
        val words = listOf(
            word("w1", "doubtful", 0, 0.1f),
            word("w2", "moderate", 1, 0.7f),
            word("w3", "confident", 2, 0.99f),
        )

        val levels = Confidence.rank(words).associate { it.word.id to it.level }

        assertEquals(Confidence.Level.Doubtful, levels["w1"])
        assertEquals(Confidence.Level.Moderate, levels["w2"])
        assertEquals(Confidence.Level.Confident, levels["w3"])
    }

    @Test
    fun `a threshold value is not silently reclassified`() {
        // Exactly at DOUBT_THRESHOLD is not doubtful; the comparison is strict.
        val atThreshold = word("w1", "x", 0, Confidence.DOUBT_THRESHOLD)
        assertEquals(Confidence.Level.Moderate, Confidence.rank(listOf(atThreshold)).single().level)

        // Just under it is.
        val justUnder = word("w2", "y", 0, Confidence.DOUBT_THRESHOLD - 0.01f)
        assertEquals(Confidence.Level.Doubtful, Confidence.rank(listOf(justUnder)).single().level)
    }

    @Test
    fun `hasAll is false for an empty cue`() {
        // An empty cue has no words to be wrong about, so it must not look complete.
        assertFalse(Confidence.hasAll(emptyList()))
    }
}
