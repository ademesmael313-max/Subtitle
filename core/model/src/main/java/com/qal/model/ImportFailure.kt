package com.qal.model

/**
 * What a probe found in the picked clip.
 *
 * Kept as plain data so the validation rules can be unit-tested without a device:
 * `:core:media` fills this in from `MediaMetadataRetriever`/`MediaExtractor`, and
 * [validateImport] decides whether the clip is usable.
 */
data class MediaMetadata(
    val uri: String,
    val mimeType: String? = null,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val rotationDegrees: Int = 0,
    val hasAudioTrack: Boolean = false,
    val sizeBytes: Long = 0L,
) {
    /** Width after applying the rotation the camera recorded. */
    val displayWidth: Int get() = if (rotationDegrees % 180 == 0) width else height

    val displayHeight: Int get() = if (rotationDegrees % 180 == 0) height else width

    val aspectRatio: Float
        get() = if (displayHeight == 0) 9f / 16f else displayWidth.toFloat() / displayHeight

    val isVertical: Boolean get() = displayHeight >= displayWidth
}

enum class ImportFailureReason {
    TOO_LONG,
    UNSUPPORTED_FORMAT,
    NO_AUDIO_TRACK,
    NOT_ENOUGH_STORAGE,
    UNREADABLE,
    EMPTY,
}

data class ImportFailure(
    val reason: ImportFailureReason,
    val detail: String? = null,
)

/**
 * Import limits. The duration cap is configurable (Settings → Clip length) and
 * defaults to three minutes; the storage floor keeps room for the project copy
 * plus the exported file.
 */
data class ImportLimits(
    val maxDurationMs: Long = DEFAULT_MAX_DURATION_MS,
    val minFreeBytes: Long = DEFAULT_MIN_FREE_BYTES,
    val supportedMimeTypes: Set<String> = DEFAULT_SUPPORTED_MIME_TYPES,
) {
    companion object {
        const val DEFAULT_MAX_DURATION_MS = 180_000L
        const val DEFAULT_MIN_FREE_BYTES = 300L * 1024 * 1024
        val DEFAULT_SUPPORTED_MIME_TYPES = setOf(
            "video/mp4",
            "video/quicktime",
            "video/webm",
            "video/x-matroska",
            "video/3gpp",
            "video/mpeg",
        )
    }
}

/**
 * Applies the import rules in the order the UI should explain them: something
 * wrong with the file first, then policy, then device state.
 */
fun validateImport(
    metadata: MediaMetadata?,
    limits: ImportLimits = ImportLimits(),
    freeBytes: Long = Long.MAX_VALUE,
): ImportFailure? {
    if (metadata == null) return ImportFailure(ImportFailureReason.UNREADABLE)
    if (metadata.durationMs <= 0L) return ImportFailure(ImportFailureReason.UNREADABLE, "No duration")
    if (metadata.sizeBytes <= 0L) return ImportFailure(ImportFailureReason.EMPTY)
    if (metadata.durationMs > limits.maxDurationMs) {
        return ImportFailure(
            ImportFailureReason.TOO_LONG,
            "${metadata.durationMs / 1000}s > ${limits.maxDurationMs / 1000}s",
        )
    }
    val mime = metadata.mimeType
    if (mime == null || mime.substringBefore(';').trim() !in limits.supportedMimeTypes) {
        return ImportFailure(ImportFailureReason.UNSUPPORTED_FORMAT, mime ?: "unknown")
    }
    if (!metadata.hasAudioTrack) {
        return ImportFailure(ImportFailureReason.NO_AUDIO_TRACK)
    }
    if (freeBytes - metadata.sizeBytes < limits.minFreeBytes) {
        return ImportFailure(ImportFailureReason.NOT_ENOUGH_STORAGE)
    }
    return null
}
