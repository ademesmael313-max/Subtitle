package com.qal.render

import android.content.Context
import android.graphics.Typeface
import androidx.annotation.VisibleForTesting

/**
 * Resolves a [FontChoice] to a [Typeface].
 *
 * Fonts are loaded from `assets/fonts/` so that a missing file degrades to the
 * platform default instead of crashing the renderer — which matters because the
 * export pipeline runs in the background with nobody watching. The expected files
 * and their licence are documented in `assets/fonts/README.md`.
 */
class FontBook(private val context: Context) {

    private val cache = HashMap<FontChoice, Typeface>()

    fun typeface(choice: FontChoice): Typeface = synchronized(cache) {
        cache[choice] ?: load(choice).also { cache[choice] = it }
    }

    private fun load(choice: FontChoice): Typeface = when (choice) {
        FontChoice.NOTO_SANS -> assetOrDefault(NOTO_SANS_ASSET, Typeface.SANS_SERIF)
        FontChoice.NOTO_SANS_ETHIOPIC -> assetOrDefault(NOTO_SANS_ETHIOPIC_ASSET, Typeface.SANS_SERIF)
        FontChoice.SYSTEM_DEFAULT -> Typeface.DEFAULT
    }

    private fun assetOrDefault(assetPath: String, fallback: Typeface): Typeface =
        runCatching { Typeface.createFromAsset(context.assets, assetPath) }
            .getOrNull()
            ?: fallback

    @VisibleForTesting
    internal fun isBundled(choice: FontChoice): Boolean = runCatching {
        context.assets.open(assetFor(choice)).close()
        true
    }.getOrDefault(false)

    private fun assetFor(choice: FontChoice): String = when (choice) {
        FontChoice.NOTO_SANS -> NOTO_SANS_ASSET
        FontChoice.NOTO_SANS_ETHIOPIC -> NOTO_SANS_ETHIOPIC_ASSET
        FontChoice.SYSTEM_DEFAULT -> NOTO_SANS_ASSET
    }

    companion object {
        /** Noto Sans, SIL Open Font License 1.1. */
        const val NOTO_SANS_ASSET = "fonts/NotoSans-Regular.ttf"

        /** Noto Sans Ethiopic, SIL Open Font License 1.1. */
        const val NOTO_SANS_ETHIOPIC_ASSET = "fonts/NotoSansEthiopic-Regular.ttf"
    }
}
