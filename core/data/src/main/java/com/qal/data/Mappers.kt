package com.qal.data

import com.qal.model.BrandPresetRecord
import com.qal.model.Caption
import com.qal.model.ExportJob
import com.qal.model.ExportStatus
import com.qal.model.CaptionFlag
import com.qal.model.EditorStateRecord
import com.qal.model.EditorTool
import com.qal.model.LanguageTag
import com.qal.model.Project
import com.qal.model.ProjectStatus
import com.qal.model.Word

/**
 * Entity ↔ model mapping. Enums are stored as their stable names/codes so a
 * renamed Kotlin enum never silently breaks an existing database row.
 */
internal fun ProjectEntity.toModel(): Project = Project(
    id = id,
    title = title,
    language = LanguageTag.entries.firstOrNull { it.code == language } ?: LanguageTag.ENGLISH,
    durationMs = durationMs,
    width = width,
    height = height,
    accentHue = accentHue,
    updatedAtEpochMs = updatedAtEpochMs,
    captionCount = captionCount,
    status = ProjectStatus.entries.firstOrNull { it.name == status } ?: ProjectStatus.READY,
    sourceUri = sourceUri,
    sourcePath = sourcePath,
    mimeType = mimeType,
    rotationDegrees = rotationDegrees,
    hasAudioTrack = hasAudioTrack,
    importError = importError,
)

internal fun Project.toEntity(): ProjectEntity = ProjectEntity(
    id = id,
    title = title,
    language = language.code,
    durationMs = durationMs,
    width = width,
    height = height,
    accentHue = accentHue,
    updatedAtEpochMs = updatedAtEpochMs,
    captionCount = captionCount,
    status = status.name,
    sourceUri = sourceUri,
    sourcePath = sourcePath,
    mimeType = mimeType,
    rotationDegrees = rotationDegrees,
    hasAudioTrack = hasAudioTrack,
    importError = importError,
)

internal fun CaptionEntity.toModel(): Caption = Caption(
    id = id,
    projectId = projectId,
    index = captionIndex,
    text = text,
    startMs = startMs,
    endMs = endMs,
    confidence = confidence,
    translation = translation,
    flags = parseFlags(flags),
    words = emptyList(),
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun Caption.toEntity(projectId: String): CaptionEntity = CaptionEntity(
    id = id,
    projectId = projectId,
    captionIndex = index,
    text = text,
    startMs = startMs,
    endMs = endMs,
    confidence = confidence,
    translation = translation,
    flags = flags.joinToString(separator = ",") { it.name },
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun WordEntity.toModel(): Word = Word(
    id = id,
    captionId = captionId,
    text = text,
    startMs = startMs,
    endMs = endMs,
    confidence = confidence,
    index = wordIndex,
)

internal fun Word.toEntity(projectId: String): WordEntity = WordEntity(
    id = id,
    captionId = captionId,
    projectId = projectId,
    text = text,
    startMs = startMs,
    endMs = endMs,
    confidence = confidence,
    wordIndex = index,
)

internal fun EditorStateEntity.toModel(): EditorStateRecord = EditorStateRecord(
    projectId = projectId,
    activeCaptionId = activeCaptionId,
    openTool = openTool?.let { name -> EditorTool.entries.firstOrNull { it.name == name } },
    pixelsPerSecond = pixelsPerSecond,
    playheadMs = playheadMs,
    loopCaptionId = loopCaptionId,
    safeZoneVisible = safeZoneVisible,
    leftHanded = leftHanded,
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun EditorStateRecord.toEntity(): EditorStateEntity = EditorStateEntity(
    projectId = projectId,
    activeCaptionId = activeCaptionId,
    openTool = openTool?.name,
    pixelsPerSecond = pixelsPerSecond,
    playheadMs = playheadMs,
    loopCaptionId = loopCaptionId,
    safeZoneVisible = safeZoneVisible,
    leftHanded = leftHanded,
    updatedAtEpochMs = updatedAtEpochMs,
)

private fun parseFlags(raw: String): Set<CaptionFlag> =
    raw.split(',').mapNotNull { token ->
        CaptionFlag.entries.firstOrNull { it.name == token.trim() }
    }.toSet()

internal fun BrandPresetEntity.toModel(): BrandPresetRecord = BrandPresetRecord(
    id = id,
    name = name,
    style = style,
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun BrandPresetRecord.toEntity(): BrandPresetEntity = BrandPresetEntity(
    id = id,
    name = name,
    style = style,
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun ExportJobEntity.toModel(): ExportJob = ExportJob(
    id = id,
    projectId = projectId,
    status = ExportStatus.entries.firstOrNull { it.name == status } ?: ExportStatus.QUEUED,
    progress = progress,
    outputPath = outputPath,
    error = error,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun ExportJob.toEntity(): ExportJobEntity = ExportJobEntity(
    id = id,
    projectId = projectId,
    status = status.name,
    progress = progress,
    outputPath = outputPath,
    error = error,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)
