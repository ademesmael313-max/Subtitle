package com.qal.model

/** Launch languages. Adding one is a data change, never a rewrite. */
enum class LanguageTag(
    val code: String,
    val englishName: String,
    val nativeName: String,
    val isEthiopic: Boolean,
) {
    AMHARIC("am", "Amharic", "አማርኛ", isEthiopic = true),
    AFAN_AOROMO("om", "Afaan Oromo", "Afaan Oromoo", isEthiopic = false),
    TIGRINYA("ti", "Tigrinya", "ትግርኛ", isEthiopic = true),
    SOMALI("so", "Somali", "Soomaali", isEthiopic = false),
    ENGLISH("en", "English", "English", isEthiopic = false),
}

/**
 * A short vertical clip the creator is captioning.
 *
 * [accentHue] drives the placeholder thumbnail until real frames exist; it keeps
 * the sample grid visually distinct without shipping images.
 */
data class Project(
    val id: String,
    val title: String,
    val language: LanguageTag,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val accentHue: Float,
    val updatedAtEpochMs: Long,
    val captionCount: Int,
) {
    val durationLabel: String
        get() {
            val totalSeconds = durationMs / 1000
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            return "%d:%02d".format(minutes, seconds)
        }
}

data class ExportResult(
    val id: String,
    val projectId: String,
    val language: LanguageTag,
    val fileName: String,
    val durationMs: Long,
)
