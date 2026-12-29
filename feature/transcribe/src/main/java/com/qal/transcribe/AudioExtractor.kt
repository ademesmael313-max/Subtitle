package com.qal.transcribe

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Extracts the audio track from a video and re-encodes it to a small AAC file for
 * upload.
 *
 * The video never leaves the device. Only this compressed audio is uploaded, which
 * is both a privacy property and a bandwidth one: a 60-second clip is about 1.4 MB
 * at 64 kbps mono instead of tens of megabytes of video.
 *
 * The output is deliberately conservative — mono, 16 kHz, 64 kbps — because every
 * launch language is speech, not music, and the providers transcribe speech. 16 kHz
 * is the standard wideband rate and is enough for consonant distinctions in Ethiopic
 * and Latin scripts alike.
 */
class AudioExtractor(private val context: Context) {

    data class Result(
        val file: File,
        val bytes: Long,
        val durationMs: Long,
    )

    @Throws(IOException::class)
    fun extract(video: Uri, output: File, maxDurationMs: Long = MAX_DURATION_MS): Result {
        val extractor = MediaExtractor()
        try {
            context.contentResolver.openFileDescriptor(video, "r")?.use { pfd ->
                extractor.setDataSource(pfd.fileDescriptor)
            } ?: throw IOException("cannot open $video")

            val trackIndex = selectAudioTrack(extractor) ?: throw IOException("no audio track")
            extractor.selectTrack(trackIndex)
            val inputFormat = extractor.getTrackFormat(trackIndex)

            val muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val encoder = MediaCodec.createEncoderByType(MIME_AAC)
            val outputFormat = MediaFormat().apply {
                setString(MediaFormat.KEY_MIME, MIME_AAC)
                setInteger(MediaFormat.KEY_SAMPLE_RATE, SAMPLE_RATE)
                setInteger(MediaFormat.KEY_CHANNEL_COUNT, CHANNELS)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaFormat.AACObjectLC)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_INPUT_SIZE)
            }
            encoder.configure(outputFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val muxerIndex = muxer.addTrack(outputFormat)
            muxer.start()

            val decoder = MediaCodec.createDecoderByType(inputFormat.getString(MediaFormat.KEY_MIME) ?: MIME_AAC)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            try {
                pump(decoder, encoder, extractor, muxer, muxerIndex, maxDurationMs)
            } finally {
                runCatching { decoder.stop() }
                runCatching { decoder.release() }
                runCatching { encoder.stop() }
                runCatching { encoder.release() }
                runCatching { muxer.stop() }
                runCatching { muxer.release() }
            }
        } finally {
            extractor.release()
        }
        return Result(output, output.length(), outputDurationMs(output))
    }

    private fun selectAudioTrack(extractor: MediaExtractor): Int? {
        for (index in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return index
        }
        return null
    }

    /** Decodes to PCM and re-encodes to AAC, stopping at [maxDurationMs]. */
    private fun pump(
        decoder: MediaCodec,
        encoder: MediaCodec,
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        muxerIndex: Int,
        maxDurationMs: Long,
    ) {
        val bufferInfo = MediaCodec.BufferInfo()
        var sawInputEos = false
        var sawOutputEos = false
        var lastPresentationUs = 0L

        while (!sawOutputEos) {
            if (!sawInputEos) {
                val inputIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                if (inputIndex >= 0) {
                    val buffer = decoder.getInputBuffer(inputIndex)!!
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        sawInputEos = true
                    } else {
                        decoder.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }

            val outputIndex = decoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
            when {
                outputIndex >= 0 -> {
                    val pcm = decoder.getOutputBuffer(outputIndex)!!
                    pcm.position(bufferInfo.offset)
                    pcm.limit(bufferInfo.offset + bufferInfo.size)
                    feedEncoder(encoder, pcm, bufferInfo.presentationTimeUs)
                    decoder.releaseOutputBuffer(outputIndex, false)
                    lastPresentationUs = bufferInfo.presentationTimeUs
                }
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
            }

            drainEncoder(encoder, muxer, muxerIndex, bufferInfo)

            if (lastPresentationUs > maxDurationMs * 1000) break
        }

        // Signal end of stream to the encoder and drain whatever is left.
        val eosIndex = encoder.dequeueInputBuffer(TIMEOUT_US)
        if (eosIndex >= 0) {
            encoder.queueInputBuffer(eosIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        }
        while (true) {
            val index = encoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) continue
            if (index < 0) break
            val encoded = encoder.getOutputBuffer(index)!!
            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                bufferInfo.size = 0
            }
            if (bufferInfo.size > 0) {
                encoded.position(bufferInfo.offset)
                encoded.limit(bufferInfo.offset + bufferInfo.size)
                muxer.writeSampleData(muxerIndex, encoded, bufferInfo)
            }
            encoder.releaseOutputBuffer(index, false)
            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
    }

    private fun feedEncoder(encoder: MediaCodec, pcm: ByteBuffer, presentationUs: Long) {
        val index = encoder.dequeueInputBuffer(TIMEOUT_US)
        if (index < 0) return
        val buffer = encoder.getInputBuffer(index)!!
        buffer.clear()
        buffer.put(pcm)
        encoder.queueInputBuffer(index, 0, pcm.remaining(), presentationUs, 0)
    }

    private fun drainEncoder(encoder: MediaCodec, muxer: MediaMuxer, muxerIndex: Int, info: MediaCodec.BufferInfo) {
        while (true) {
            val index = encoder.dequeueOutputBuffer(info, 0)
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER || index < 0) return
            val encoded = encoder.getOutputBuffer(index)!!
            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
            if (info.size > 0) {
                encoded.position(info.offset)
                encoded.limit(info.offset + info.size)
                muxer.writeSampleData(muxerIndex, encoded, info)
            }
            encoder.releaseOutputBuffer(index, false)
        }
    }

    private fun outputDurationMs(file: File): Long {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            var duration = 0L
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    duration = maxOf(duration, format.getLong(MediaFormat.KEY_DURATION) / 1000)
                }
            }
            duration
        } finally {
            extractor.release()
        }
    }

    companion object {
        const val MIME_AAC = "audio/mp4a-latm"
        const val SAMPLE_RATE = 16_000
        const val CHANNELS = 1
        const val BIT_RATE = 64_000
        const val MAX_INPUT_SIZE = 64 * 1024
        const val MAX_DURATION_MS = 180_000L
        private const val TIMEOUT_US = 10_000L

        /** The upload ceiling the backend enforces; the UI shows this before upload. */
        const val MAX_UPLOAD_BYTES = 25L * 1024 * 1024
    }
}
