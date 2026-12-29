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
 * Where a project is in its life. A project row is created *before* validation
 * finishes, so the grid can show "Importing…" instead of making the creator wait
 * on a spinner with no way back.
 */
enum class ProjectStatus { IMPORTING, READY, FAILED }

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
    val status: ProjectStatus = ProjectStatus.READY,
    /** The content URI the clip came from, kept for provenance only. */
    val sourceUri: String? = null,
    /** Where the copy lives inside app storage. This is what playback opens. */
    val sourcePath: String? = null,
    val mimeType: String? = null,
    val rotationDegrees: Int = 0,
    val hasAudioTrack: Boolean = true,
    /** Set when [status] is [ProjectStatus.FAILED]; human-readable, never a code. */
    val importError: String? = null,
) {
    val isImporting: Boolean get() = status == ProjectStatus.IMPORTING

    val hasFailed: Boolean get() = status == ProjectStatus.FAILED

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
