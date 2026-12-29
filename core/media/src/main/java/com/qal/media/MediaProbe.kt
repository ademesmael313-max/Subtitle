package com.qal.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.qal.model.MediaMetadata
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

/**
 * Reads what a picked clip actually is: duration, dimensions, rotation, container
 * and whether it has an audio track at all.
 *
 * Everything runs on [Dispatchers.IO] and every failure is reported as `null`, so
 * the caller shows "could not read this file" instead of crashing on a corrupt
 * upload.
 */
class MediaProbe @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    suspend fun probe(uri: Uri): MediaMetadata? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            val opened = context.contentResolver.openFileDescriptor(uri, "r") ?: return@withContext null
            opened.use { descriptor -> retriever.setDataSource(descriptor.fileDescriptor) }

            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)

            MediaMetadata(
                uri = uri.toString(),
                mimeType = mime,
                durationMs = duration,
                width = width,
                height = height,
                rotationDegrees = rotation,
                hasAudioTrack = hasAudioTrack(uri),
                sizeBytes = sizeOf(uri),
            )
        } catch (exception: IllegalArgumentException) {
            null
        } catch (exception: RuntimeException) {
            // MediaMetadataRetriever throws unchecked exceptions on malformed files.
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun hasAudioTrack(uri: Uri): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            var found = false
            for (index in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    found = true
                    break
                }
            }
            found
        } catch (exception: IOException) {
            false
        } catch (exception: IllegalArgumentException) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun sizeOf(uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index)) cursor.getLong(index) else 0L
        } ?: 0L
    }.getOrDefault(0L)
}
