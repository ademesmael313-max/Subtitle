package com.qal.imports

import android.content.Intent
import android.net.Uri
import android.os.Build

/**
 * Reads a clip handed to the app by the system share sheet.
 *
 * Only the first video is taken: a share of five clips should not create five
 * half-imported projects. The extra URIs are reported so the UI can say "one clip
 * at a time" instead of silently dropping them.
 */
object ShareIntake {

    data class SharedClip(
        val uri: Uri,
        val mimeType: String?,
        val extraClipCount: Int,
    )

    fun fromIntent(intent: Intent?): SharedClip? {
        if (intent == null) return null
        val action = intent.action ?: return null
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return null

        if (action == Intent.ACTION_SEND_MULTIPLE) {
            val uris: List<Uri>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
            }
            val first = uris?.firstOrNull { it.toString().startsWith("content://") } ?: return null
            return SharedClip(first, intent.type, (uris.size - 1).coerceAtLeast(0))
        }

        @Suppress("DEPRECATION")
        val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        } ?: return null

        return SharedClip(uri, intent.type, 0)
    }
}
