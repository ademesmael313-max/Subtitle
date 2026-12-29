package com.qal.model

/**
 * Where an export is in its life.
 *
 * [QUEUED] and [RUNNING] are the states a background job can be found in after the
 * process dies, which is why the worker re-reads them on start instead of trusting
 * an in-memory flag.
 */
enum class ExportStatus { QUEUED, RUNNING, COMPLETED, FAILED, CANCELLED }

data class ExportJob(
    val id: String,
    val projectId: String,
    val status: ExportStatus,
    /** 0..1, written by the worker as frames are encoded. */
    val progress: Float = 0f,
    val outputPath: String? = null,
    val error: String? = null,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
) {
    val isFinished: Boolean get() = status == ExportStatus.COMPLETED || status == ExportStatus.FAILED || status == ExportStatus.CANCELLED
}

/**
 * A creator's saved caption style.
 *
 * The style itself is stored as an opaque string (`CaptionStyle.encode()`), so the
 * database layer never needs to know about rendering and a new style field is a
 * decode default rather than a migration.
 */
data class BrandPresetRecord(
    val id: String,
    val name: String,
    val style: String,
    val updatedAtEpochMs: Long = 0L,
)
