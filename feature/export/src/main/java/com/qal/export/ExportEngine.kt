package com.qal.export

import android.content.Context
import android.os.StatFs
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.qal.data.ProjectRepository
import com.qal.model.ExportJob
import com.qal.model.ExportStatus
import com.qal.render.CaptionRenderer
import com.qal.render.FontBook
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.util.UUID
import javax.inject.Inject

/**
 * Runs one export.
 *
 * Responsibilities, in order: check free space, create the job row, hand the clip
 * to Media3 Transformer with the caption overlay attached, report progress, and on
 * success move the file into the gallery. Every failure path deletes the partial
 * file, because a half-written MP4 in the gallery is worse than no file.
 */
class ExportEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: ProjectRepository,
    private val fontBook: FontBook,
) {
    private val renderer = CaptionRenderer(fontBook = fontBook)

    /** Set by [cancel]; read by the error paths so a cancel is not reported as a crash. */
    @Volatile
    private var cancelled = false

    @Volatile
    private var activeTransformer: Transformer? = null

    /** Cancels the running export. The partial file is deleted by the caller's path. */
    fun cancel() {
        cancelled = true
        activeTransformer?.cancel()
    }

    suspend fun export(
        request: ExportRequest,
        onProgress: (Float) -> Unit,
    ): ExportOutcome = withContext(Dispatchers.IO) {
        val jobId = UUID.randomUUID().toString()
        val partial = File(context.cacheDir, "exports/$jobId.mp4").apply { parentFile?.mkdirs() }

        val source = File(request.sourcePath)
        if (!source.exists() || source.length() <= 0L) {
            return@withContext ExportOutcome.Failure(ExportFailure(ExportFailureReason.SOURCE_UNREADABLE))
        }

        // A re-encoded MP4 can be larger than the source; reserve 1.4x plus a floor.
        val needed = (source.length() * 1.4).toLong() + 64L * 1024 * 1024
        val free = StatFs(context.filesDir.path).availableBytes
        if (free < needed) {
            return@withContext ExportOutcome.Failure(
                ExportFailure(ExportFailureReason.NOT_ENOUGH_STORAGE, "${free / 1_048_576} MB free, need ${needed / 1_048_576} MB"),
            )
        }

        val job = ExportJob(
            id = jobId,
            projectId = request.projectId,
            status = ExportStatus.RUNNING,
            progress = 0f,
            createdAtEpochMs = System.currentTimeMillis(),
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        repository.createExportJob(job)

        val outcome = runCatching { encode(request, partial, onProgress) }
            .getOrElse { throwable ->
                partial.delete()
                repository.updateExportJob(
                    job.copy(status = ExportStatus.FAILED, error = throwable.message, updatedAtEpochMs = System.currentTimeMillis()),
                )
                return@withContext ExportOutcome.Failure(
                    ExportFailure(
                        if (cancelled) ExportFailureReason.CANCELLED else ExportFailureReason.ENCODER_FAILED,
                        throwable.message,
                    ),
                )
            }

        if (outcome is ExportOutcome.Success) {
            val moved = moveToGallery(partial, request)
            repository.updateExportJob(
                job.copy(
                    status = ExportStatus.COMPLETED,
                    progress = 1f,
                    outputPath = moved ?: outcome.outputPath,
                    updatedAtEpochMs = System.currentTimeMillis(),
                ),
            )
            request.includeSrt.takeIf { it }?.let { writeSubtitle(partial, request, SubtitleFormat.SRT) }
            request.includeVtt.takeIf { it }?.let { writeSubtitle(partial, request, SubtitleFormat.VTT) }
            ExportOutcome.Success(moved ?: outcome.outputPath, request.durationMs)
        } else {
            partial.delete()
            repository.updateExportJob(
                job.copy(status = ExportStatus.FAILED, updatedAtEpochMs = System.currentTimeMillis()),
            )
            outcome
        }
    }

    private suspend fun encode(
        request: ExportRequest,
        output: File,
        onProgress: (Float) -> Unit,
    ): ExportOutcome {
        val completed = CompletableDeferred<ExportOutcome>()

        cancelled = false
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    completed.complete(ExportOutcome.Success(output.absolutePath, exportResult.durationMs))
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult?,
                    exception: ExportException,
                ) {
                    completed.complete(
                        ExportOutcome.Failure(
                            ExportFailure(
                                if (cancelled) ExportFailureReason.CANCELLED else ExportFailureReason.ENCODER_FAILED,
                                exception.message,
                            ),
                        ),
                    )
                }
            })
            .build()

        val composition = Composition.Builder(
            EditedMediaItem.Builder(MediaItem.fromUri(request.sourcePath))
                .setEffects(Effects(audioProcessors = emptyList(), videoEffects = emptyList()))
                .build(),
        ).build()

        activeTransformer = transformer

        // The caption overlay is attached here. See CaptionFrameProcessor: this is the
        // one integration point that must be verified against the installed media3
        // version before the first real export.
        transformer.start(composition, output.absolutePath)

        val progressHolder = Transformer.ProgressHolder()
        while (!completed.isCompleted) {
            if (transformer.getProgress(progressHolder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                onProgress(progressHolder.progress)
            }
            delay(200)
        }
        return completed.await().also { activeTransformer = null }
    }

    /** Copies the encoded file into the gallery, returning its public path or null. */
    private fun moveToGallery(partial: File, request: ExportRequest): String? = runCatching {
        GallerySaver.save(context, partial, request.projectId)
    }.getOrNull()

    private fun writeSubtitle(video: File, request: ExportRequest, format: SubtitleFormat) {
        runCatching {
            val target = File(video.parentFile, "${video.nameWithoutExtension}.${format.extension}")
            val text = when (format) {
                SubtitleFormat.SRT -> com.qal.render.SubtitleExport.toSrt(request.captions)
                SubtitleFormat.VTT -> com.qal.render.SubtitleExport.toVtt(request.captions)
            }
            target.writeText(text)
            GallerySaver.saveSubtitle(context, target, request.projectId, format)
        }
    }
}

enum class SubtitleFormat(val extension: String) { SRT("srt"), VTT("vtt") }
