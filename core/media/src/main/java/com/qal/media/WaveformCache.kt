package com.qal.media

import android.content.Context
import com.qal.model.MediaMetadata
import com.qal.model.Waveform
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * On-disk cache for decoded waveforms, keyed by the clip's identity.
 *
 * Decoding three minutes of audio is the slowest thing the editor does, so the
 * envelope is written next to the project and re-read on the next open. The key
 * includes duration and size, so re-importing the same bytes reuses the envelope
 * and replacing the file invalidates it.
 */
@Singleton
class WaveformCache @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val directory: File
        get() = File(context.cacheDir, "waveforms").apply { mkdirs() }

    fun keyFor(metadata: MediaMetadata): String {
        val material = "${metadata.uri}|${metadata.durationMs}|${metadata.sizeBytes}"
        val digest = MessageDigest.getInstance("SHA-256").digest(material.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    fun read(key: String): Waveform? = runCatching {
        val file = File(directory, "$key.wave")
        if (!file.exists()) return null
        val bytes = file.readBytes()
        if (bytes.size < HEADER_BYTES) return null
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val bucketsPerSecond = buffer.float
        val durationMs = buffer.long
        val count = buffer.int
        if (count <= 0 || bytes.size < HEADER_BYTES + count * 4) return null
        val peaks = FloatArray(count)
        for (index in 0 until count) peaks[index] = buffer.float
        Waveform(peaks = peaks, bucketsPerSecond = bucketsPerSecond, durationMs = durationMs)
    }.getOrNull()

    fun write(key: String, waveform: Waveform) {
        runCatching {
            val buffer = ByteBuffer.allocate(HEADER_BYTES + waveform.peaks.size * 4)
                .order(ByteOrder.LITTLE_ENDIAN)
            buffer.putFloat(waveform.bucketsPerSecond)
            buffer.putLong(waveform.durationMs)
            buffer.putInt(waveform.peaks.size)
            buffer.asFloatBuffer().put(waveform.peaks)
            File(directory, "$key.wave").writeBytes(buffer.array())
        }
    }

    fun clear() {
        directory.listFiles()?.forEach { it.delete() }
    }

    private companion object {
        const val HEADER_BYTES = 4 + 8 + 4
    }
}
