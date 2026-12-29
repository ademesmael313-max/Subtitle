package com.qal.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * Moves finished files into the user's gallery and hands them to other apps.
 *
 * The export writes to app cache first and only enters MediaStore when it is
 * complete, so a killed encode can never leave a half-video in the gallery. On
 * API 29+ the item is inserted with `IS_PENDING = 1` and cleared only after the
 * bytes are copied, which is what stops other gallery apps from indexing a
 * truncated file.
 */
object GallerySaver {

    const val ALBUM_NAME = "Qal"

    /** @return the MediaStore URI as a string, or null when the save failed. */
    fun save(context: Context, file: File, projectId: String): String? = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "qal-$projectId-${file.nameWithoutExtension}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$ALBUM_NAME")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val uri = context.contentResolver.insert(collection, values) ?: return null
        context.contentResolver.openOutputStream(uri)?.use { output ->
            file.inputStream().use { input -> input.copyTo(output) }
        } ?: run {
            context.contentResolver.delete(uri, null, null)
            return null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
        }
        uri.toString()
    }.getOrNull()

    fun saveSubtitle(context: Context, file: File, projectId: String, format: SubtitleFormat): String? = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "qal-$projectId-${file.nameWithoutExtension}.${format.extension}")
            put(MediaStore.Downloads.MIME_TYPE, if (format == SubtitleFormat.SRT) "application/x-subrip" else "text/vtt")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$ALBUM_NAME")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        }
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        }
        val uri = context.contentResolver.insert(collection, values) ?: return null
        context.contentResolver.openOutputStream(uri)?.use { output ->
            file.inputStream().use { input -> input.copyTo(output) }
        } ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
        }
        uri.toString()
    }.getOrNull()

    /** A share intent for a MediaStore video URI. */
    fun shareIntent(videoUri: Uri, subtitleUri: Uri? = null): Intent {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, videoUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        subtitleUri?.let {
            // A second stream is not portable across apps; the subtitle is shared
            // separately by the caller when needed.
        }
        return intent
    }
}
