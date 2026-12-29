package com.qal.model

/**
 * A peak envelope of the audio track.
 *
 * The waveform is stored as normalised peaks (0..1) at a fixed density, not as
 * raw samples: a 3-minute clip at 44.1 kHz is ~8 million samples, while the
 * timeline only ever needs a few thousand buckets. Decoding happens off the main
 * thread in `:core:media`; everything here is pure and testable.
 */
data class Waveform(
    val peaks: FloatArray,
    val bucketsPerSecond: Float,
    val durationMs: Long,
) {
    init {
        require(bucketsPerSecond > 0f) { "bucketsPerSecond must be positive" }
    }

    val bucketCount: Int get() = peaks.size

    /** Amplitude at an arbitrary time, clamped to the envelope. */
    fun amplitudeAt(ms: Long): Float {
        if (peaks.isEmpty()) return 0f
        val index = (ms / 1000f * bucketsPerSecond).toInt().coerceIn(0, peaks.lastIndex)
        return peaks[index]
    }

    /**
     * Peaks for a time window, resampled to exactly [bucketCount] buckets. This is
     * what the zoomed timeline draws: zooming changes the window, never the data.
     */
    fun slice(startMs: Long, endMs: Long, bucketCount: Int): FloatArray {
        if (peaks.isEmpty() || bucketCount <= 0) return FloatArray(bucketCount.coerceAtLeast(0))
        val from = (startMs / 1000f * bucketsPerSecond).toInt().coerceIn(0, peaks.lastIndex)
        val to = (endMs / 1000f * bucketsPerSecond).toInt().coerceIn(from + 1, peaks.size)
        val window = peaks.copyOfRange(from, to)
        return window.downsample(bucketCount)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Waveform) return false
        return durationMs == other.durationMs &&
            bucketsPerSecond == other.bucketsPerSecond &&
            peaks.contentEquals(other.peaks)
    }

    override fun hashCode(): Int {
        var result = peaks.contentHashCode()
        result = 31 * result + bucketsPerSecond.hashCode()
        result = 31 * result + durationMs.hashCode()
        return result
    }
}

/**
 * Reduces [samples] to [bucketCount] peaks by taking the maximum absolute value in
 * each bucket, which preserves transients (drum hits, plosives) that an average
 * would flatten into a flat line.
 */
fun FloatArray.downsample(bucketCount: Int): FloatArray {
    if (bucketCount <= 0 || isEmpty()) return FloatArray(bucketCount.coerceAtLeast(0))
    if (bucketCount >= size) {
        // Upsampling cannot invent detail: repeat the nearest peak.
        return FloatArray(bucketCount) { index ->
            this[(index.toFloat() / bucketCount * size).toInt().coerceIn(0, size - 1)]
        }
    }
    val result = FloatArray(bucketCount)
    val bucketSize = size.toFloat() / bucketCount
    for (bucket in 0 until bucketCount) {
        val from = (bucket * bucketSize).toInt()
        val to = maxOf(from + 1, ((bucket + 1) * bucketSize).toInt().coerceAtMost(size))
        var peak = 0f
        for (index in from until to) {
            val value = kotlin.math.abs(this[index])
            if (value > peak) peak = value
        }
        result[bucket] = peak
    }
    return result
}

/** Builds an envelope from raw PCM samples (mono, -1..1). */
fun waveformFromSamples(samples: FloatArray, durationMs: Long, bucketsPerSecond: Float = 60f): Waveform {
    val buckets = (durationMs / 1000f * bucketsPerSecond).toInt().coerceAtLeast(1)
    return Waveform(
        peaks = samples.downsample(buckets),
        bucketsPerSecond = bucketsPerSecond,
        durationMs = durationMs,
    )
}
