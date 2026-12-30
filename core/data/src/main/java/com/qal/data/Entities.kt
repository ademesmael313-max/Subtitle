package com.qal.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room tables. Every time column is an `Int`/`Long` millisecond value: no
 * floating point, no locale-dependent formatting, no chance of the renderer and
 * the database disagreeing by a rounding step.
 */
@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val title: String,
    val language: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val accentHue: Float,
    val updatedAtEpochMs: Long,
    val captionCount: Int,
    val status: String,
    val sourceUri: String?,
    val sourcePath: String?,
    val mimeType: String?,
    val rotationDegrees: Int,
    val hasAudioTrack: Boolean,
    val importError: String?,
)

@Entity(
    tableName = "captions",
    indices = [Index("projectId"), Index(value = ["projectId", "startMs"])],
)
data class CaptionEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val captionIndex: Int,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val confidence: Float?,
    val translation: String?,
    val flags: String,
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "words",
    indices = [Index("captionId"), Index("projectId")],
)
data class WordEntity(
    @PrimaryKey val id: String,
    val captionId: String,
    val projectId: String,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val confidence: Float?,
    val wordIndex: Int,
)

@Entity(tableName = "editor_state")
data class EditorStateEntity(
    @PrimaryKey val projectId: String,
    val activeCaptionId: String?,
    val openTool: String?,
    val pixelsPerSecond: Float,
    val playheadMs: Long,
    val loopCaptionId: String?,
    val safeZoneVisible: Boolean,
    val leftHanded: Boolean,
    val updatedAtEpochMs: Long,
)

@Entity(tableName = "brand_presets")
data class BrandPresetEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** `CaptionStyle.encode()` — the database stores it, it does not interpret it. */
    val style: String,
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "export_jobs",
    indices = [Index("projectId"), Index("status")],
)
data class ExportJobEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val status: String,
    val progress: Float,
    val outputPath: String?,
    val error: String?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

/**
 * The app-side record of a backend transcription job.
 *
 * The backend owns the job; this row is what lets the app survive a process death
 * mid-upload and pick the job back up. It mirrors the remote state rather than
 * duplicating it, so the backend's status always wins on conflict.
 */
@Entity(tableName = "transcriptions", indices = [Index("projectId"), Index("state")])
data class TranscriptionEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val backendJobId: String,
    val sourceUri: String,
    val language: String,
    val targetLanguage: String?,
    /** queued | uploading | transcribing | translating | ready | failed */
    val state: String,
    val bytes: Long = 0,
    val percent: Int = 0,
    val errorCode: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)
