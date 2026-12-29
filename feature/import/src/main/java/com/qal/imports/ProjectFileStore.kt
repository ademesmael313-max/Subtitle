package com.qal.imports

import android.content.Context
import android.net.Uri
import android.os.StatFs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Keeps the video inside app storage.
 *
 * A photo-picker or share URI is only guaranteed to be readable for the current
 * task, and a provider can revoke it at any time. Copying the clip into
 * `filesDir/projects/<id>/` is what makes "open this project tomorrow" work, and
 * it is also what lets the renderer read a plain path instead of a content
 * resolver. The copy is bounded by the free-storage check done before it starts.
 */
class ProjectFileStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun freeBytes(): Long = StatFs(context.filesDir.path).availableBytes

    fun projectDirectory(projectId: String): File =
        File(context.filesDir, "projects/$projectId").apply { mkdirs() }

    fun sourceFile(projectId: String): File = File(projectDirectory(projectId), SOURCE_FILE_NAME)

    suspend fun copyIntoAppStorage(projectId: String, source: Uri, mimeType: String?): String? =
        withContext(Dispatchers.IO) {
            val target = sourceFile(projectId)
            runCatching {
                context.contentResolver.openInputStream(source)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output, BUFFER_BYTES) }
                } ?: return@withContext null
                if (target.length() <= 0L) {
                    target.delete()
                    return@withContext null
                }
                target.absolutePath
            }.getOrElse {
                target.delete()
                null
            }
        }

    fun deleteProjectFiles(projectId: String) {
        runCatching { projectDirectory(projectId).deleteRecursively() }
    }

    private companion object {
        const val SOURCE_FILE_NAME = "source.mp4"
        const val BUFFER_BYTES = 64 * 1024
    }
}
