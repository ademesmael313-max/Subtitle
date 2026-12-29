package com.qal.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.qal.model.MediaMetadata
import com.qal.model.Waveform
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import javax.inject.Inject

/**
 * Decodes the audio track into a peak envelope.
 *
 * Runs on [Dispatchers.Default] (never the main thread) and accumulates peaks
 * directly instead of holding PCM in memory: a three-minute clip at 44.1 kHz
 * stereo is ~31 MB of shorts, which is exactly the kind of allocation that makes a
 * mid-range phone drop frames. The cache means this runs once per clip.
 */
class WaveformExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cache: WaveformCache,
) {
    suspend fun extract(metadata: MediaMetadata): Waveform? {
        val uri = Uri.parse(metadata.uri)
        val key = cache.keyFor(metadata)
        cache.read(key)?.let { return it }

        return withContext(Dispatchers.Default) {
            val waveform = decode(uri, metadata.durationMs) ?: return@withContext null
            cache.write(key, waveform)
            waveform
        }
    }

    private fun decode(uri: Uri, durationMs: Long): Waveform? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(context, uri, null)
            val audioTrack = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null

            val format = extractor.getTrackFormat(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE, 44_100)
            val channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 1).coerceAtLeast(1)
            val bucketCount = (durationMs / 1000f * BUCKETS_PER_SECOND).toInt()
                .coerceIn(1, MAX_BUCKETS)
            val peaks = FloatArray(bucketCount)

            extractor.selectTrack(audioTrack)
            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val chunk = ShortArray(PCM_CHUNK_SAMPLES)
            var sampleCursor = 0L
            var sawInputEnd = false

            while (true) {
                if (!sawInputEnd) {
                    val inputIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val inputBuffer = decoder.getInputBuffer(inputIndex)
                        val sampleSize = if (inputBuffer == null) -1 else extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawInputEnd = true
                        } else {
                            decoder.queueInputBuffer(inputIndex, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outputIndex = decoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                when {
                    outputIndex >= 0 -> {
                        val outputBuffer = decoder.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && bufferInfo.size > 0) {
                            outputBuffer.order(ByteOrder.LITTLE_ENDIAN)
                            val shorts = (bufferInfo.size / 2).coerceAtMost(chunk.size)
                            outputBuffer.get(chunk, 0, shorts)
                            accumulate(chunk, shorts, channelCount, peaks, sampleCursor, sampleRate, durationMs)
                            sampleCursor += shorts
                        }
                        decoder.releaseOutputBuffer(outputIndex, false)
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER && sawInputEnd -> break
                }
            }

            normalize(peaks)
            Waveform(peaks = peaks, bucketsPerSecond = bucketCount / (durationMs / 1000f), durationMs = durationMs)
        } catch (exception: Exception) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun accumulate(
        samples: ShortArray,
        count: Int,
        channelCount: Int,
        peaks: FloatArray,
        sampleCursor: Long,
        sampleRate: Int,
        durationMs: Long,
    ) {
        val frames = count / channelCount
        for (frame in 0 until frames) {
            var sum = 0
            for (channel in 0 until channelCount) {
                sum += samples[frame * channelCount + channel].toInt()
            }
            val mono = (sum.toFloat() / channelCount) / Short.MAX_VALUE
            val timeMs = (sampleCursor + frame) * 1000L / sampleRate
            if (timeMs < 0 || timeMs > durationMs) continue
            val bucket = (timeMs.toFloat() / durationMs * peaks.size).toInt().coerceIn(0, peaks.lastIndex)
            val magnitude = kotlin.math.abs(mono)
            if (magnitude > peaks[bucket]) peaks[bucket] = magnitude
        }
    }

    /** Scale to the loudest peak and lift quiet passages so the line is visible. */
    private fun normalize(peaks: FloatArray) {
        var max = 0f
        for (peak in peaks) if (peak > max) max = peak
        if (max <= 0f) return
        for (index in peaks.indices) {
            val scaled = peaks[index] / max
            peaks[index] = kotlin.math.sqrt(scaled).coerceIn(0f, 1f)
        }
    }

    private companion object {
        const val BUCKETS_PER_SECOND = 60f
        const val MAX_BUCKETS = 12_000
        const val TIMEOUT_US = 10_000L
        const val PCM_CHUNK_SAMPLES = 8_192
    }
}
