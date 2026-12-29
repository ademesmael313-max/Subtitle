package com.qal.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SnappingTest {

    private val boundaries = listOf(0L, 1_000L, 2_500L, 4_000L, 8_000L)

    @Test
    fun `a drag inside the threshold snaps to the nearest boundary`() {
        val engine = SnapEngine(boundaries, thresholdMs = 120)
        val result = engine.snap(1_080)

        assertTrue(result.snapped)
        assertEquals(1_000L, result.ms)
        assertEquals(1_000L, result.boundaryMs)
    }

    @Test
    fun `a drag outside the threshold does not snap`() {
        val engine = SnapEngine(boundaries, thresholdMs = 120)
        val result = engine.snap(1_400)

        assertFalse(result.snapped)
        assertEquals(1_400L, result.ms)
        assertNull(result.boundaryMs)
    }

    @Test
    fun `nearest picks the closer of two boundaries`() {
        val engine = SnapEngine(boundaries)
        assertEquals(2_500L, engine.nearest(2_300))
        assertEquals(4_000L, engine.nearest(3_400))
    }

    @Test
    fun `boundaries before the first and after the last are clamped`() {
        val engine = SnapEngine(boundaries)
        assertEquals(0L, engine.nearest(-500))
        assertEquals(8_000L, engine.nearest(99_000))
    }

    @Test
    fun `an empty grid never snaps`() {
        val engine = SnapEngine(emptyList())
        val result = engine.snap(1_234)
        assertFalse(result.snapped)
        assertNull(engine.nearest(1_234))
        assertEquals(0, engine.size)
    }

    @Test
    fun `duplicate and negative boundaries are ignored`() {
        val engine = SnapEngine(listOf(0, 1_000, 1_000, -5, 2_000))
        assertEquals(3, engine.size)
        assertEquals(1_000L, engine.nearest(950))
    }

    @Test
    fun `start handles cannot cross the end handle`() {
        val engine = SnapEngine(boundaries, thresholdMs = 120)
        val result = snapEdge(engine, ms = 2_000, otherEdgeMs = 2_100, isStart = true, minDurationMs = 120)

        assertTrue(result.ms <= 2_100 - MIN_CAPTION_DURATION_MS)
    }

    @Test
    fun `end handles cannot cross the start handle`() {
        val engine = SnapEngine(boundaries, thresholdMs = 120)
        val result = snapEdge(engine, ms = 1_000, otherEdgeMs = 1_050, isStart = false, minDurationMs = 120)

        assertTrue(result.ms >= 1_050 + MIN_CAPTION_DURATION_MS)
    }

    @Test
    fun `end handles stop at the clip duration`() {
        val engine = SnapEngine(boundaries, thresholdMs = 120)
        val result = snapEdge(
            engine = engine,
            ms = 8_000,
            otherEdgeMs = 1_000,
            isStart = false,
            minDurationMs = 120,
            maxDurationMs = 6_000,
        )
        assertEquals(6_000L, result.ms)
    }

    @Test
    fun `boundaries inside a window are listed in order`() {
        val engine = SnapEngine(boundaries)
        assertEquals(listOf(1_000L, 2_500L), engine.boundariesIn(500L..3_000L))
    }

    @Test
    fun `word boundaries include caption edges`() {
        val captions = listOf(
            Caption("c1", "a b", 0, 2_000, 0.9f, words = listOf(Word("w1", "c1", "a", 0, 1_000), Word("w2", "c1", "b", 1_000, 2_000))),
            Caption("c2", "c", 2_000, 3_000, 0.9f),
        )
        assertEquals(listOf(0L, 1_000L, 2_000L, 3_000L), captions.wordBoundaries())
    }
}
