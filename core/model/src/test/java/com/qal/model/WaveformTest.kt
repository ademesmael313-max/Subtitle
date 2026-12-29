package com.qal.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveformTest {

    @Test
    fun `downsampling keeps the peak of each bucket`() {
        val samples = floatArrayOf(0.1f, 0.9f, 0.2f, 0.3f, -0.8f, 0.1f)
        val peaks = samples.downsample(3)

        assertEquals(3, peaks.size)
        assertEquals(0.9f, peaks[0], 0.0001f)
        assertEquals(0.3f, peaks[1], 0.0001f)
        assertEquals(0.8f, peaks[2], 0.0001f)
    }

    @Test
    fun `downsampling never returns an empty envelope for non-empty audio`() {
        val peaks = floatArrayOf(0.2f, 0.4f).downsample(8)
        assertEquals(8, peaks.size)
        assertTrue(peaks.all { it > 0f })
    }

    @Test
    fun `zero buckets is safe`() {
        assertEquals(0, floatArrayOf(1f, 2f).downsample(0).size)
    }

    @Test
    fun `the envelope covers the whole duration`() {
        val waveform = waveformFromSamples(FloatArray(48_000) { 0.5f }, durationMs = 1_000, bucketsPerSecond = 10f)
        assertEquals(10, waveform.bucketCount)
        assertEquals(1_000, waveform.durationMs)
        assertEquals(0.5f, waveform.amplitudeAt(500), 0.0001f)
    }

    @Test
    fun `amplitude lookups clamp outside the envelope`() {
        val waveform = waveformFromSamples(floatArrayOf(0.5f, 0.5f), durationMs = 2_000, bucketsPerSecond = 1f)
        assertEquals(0.5f, waveform.amplitudeAt(-1_000), 0.0001f)
        assertEquals(0.5f, waveform.amplitudeAt(99_000), 0.0001f)
    }

    @Test
    fun `slicing a zoomed window returns the requested bucket count`() {
        val waveform = waveformFromSamples(FloatArray(60_000) { 0.3f }, durationMs = 60_000, bucketsPerSecond = 10f)
        val window = waveform.slice(startMs = 10_000, endMs = 20_000, bucketCount = 32)
        assertEquals(32, window.size)
    }

    @Test
    fun `slicing an empty envelope is safe`() {
        val waveform = Waveform(FloatArray(0), bucketsPerSecond = 10f, durationMs = 0)
        assertEquals(0, waveform.slice(0, 1_000, 16).size)
        assertEquals(0f, waveform.amplitudeAt(0), 0.0001f)
    }
}
