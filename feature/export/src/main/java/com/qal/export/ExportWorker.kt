package com.qal.export

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.qal.data.ProjectRepository
import com.qal.model.ExportStatus
import com.qal.render.decodeCaptionStyle
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

/**
 * The export job.
 *
 * WorkManager is what makes "cancel and recovery after app death" real: the request
 * is persisted, the worker is restarted with the same input if the process is
 * killed, and `setForeground` keeps it alive while the phone is locked.
 *
 * Recovery is a **restart**, not a resume. A partially written MP4 has no usable
 * moov atom, so resuming mid-file is not possible; the worker deletes the partial
 * file and starts again. That is stated in the UI rather than hidden.
 */
@HiltWorker
class ExportWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val engine: ExportEngine,
    private val repository: ProjectRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val jobId = inputData.getString(KEY_JOB_ID) ?: return@withContext Result.failure()
        val projectId = inputData.getString(KEY_PROJECT_ID) ?: return@withContext Result.failure()

        setForeground(foregroundInfo(0f))
        setProgress(progressData(0f))

        val job = repository.exportJob(jobId)
        if (job != null && job.status == ExportStatus.CANCELLED) {
            return@withContext Result.failure()
        }

        val captions = repository.captions(projectId)
        val request = ExportRequest(
            projectId = projectId,
            sourcePath = inputData.getString(KEY_SOURCE_PATH).orEmpty(),
            durationMs = inputData.getLong(KEY_DURATION_MS, 0L),
            frame = com.qal.render.FrameSpec(
                widthPx = inputData.getInt(KEY_WIDTH, 1080),
                heightPx = inputData.getInt(KEY_HEIGHT, 1920),
                safeTop = inputData.getFloat(KEY_SAFE_TOP, 0f),
                safeBottom = inputData.getFloat(KEY_SAFE_BOTTOM, 0f),
                safeStart = inputData.getFloat(KEY_SAFE_START, 0f),
                safeEnd = inputData.getFloat(KEY_SAFE_END, 0f),
            ),
            style = decodeCaptionStyle(inputData.getString(KEY_STYLE).orEmpty()),
            captions = captions,
            isEthiopic = inputData.getBoolean(KEY_IS_ETHIOPIC, false),
            includeSrt = inputData.getBoolean(KEY_INCLUDE_SRT, false),
            includeVtt = inputData.getBoolean(KEY_INCLUDE_VTT, false),
        )

        val outcome = engine.export(request) { progress ->
            // Both the notification and the row are updated; the UI reads the row.
            // Non-suspending variants: this lambda is called from the encoder loop.
            runCatching {
                setForeground(foregroundInfo(progress))
                setProgress(progressData(progress))
            }
        }

        when (outcome) {
            is ExportOutcome.Success -> Result.success(
                workDataOf(KEY_OUTPUT_PATH to outcome.outputPath, KEY_PROGRESS to 1f),
            )
            is ExportOutcome.Failure -> {
                repository.updateExportJob(
                    (repository.exportJob(jobId) ?: return Result.failure()).copy(
                        status = if (outcome.failure.reason == ExportFailureReason.CANCELLED) {
                            ExportStatus.CANCELLED
                        } else {
                            ExportStatus.FAILED
                        },
                        error = outcome.failure.detail ?: outcome.failure.reason.name,
                        updatedAtEpochMs = System.currentTimeMillis(),
                    ),
                )
                Result.failure(workDataOf(KEY_ERROR to (outcome.failure.detail ?: outcome.failure.reason.name)))
            }
        }
    }

    private fun progressData(progress: Float): Data = workDataOf(KEY_PROGRESS to progress)

    private fun foregroundInfo(progress: Float): ForegroundInfo {
        ensureChannel()
        val notification = androidx.core.app.NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle("Exporting captions")
            .setContentText("${(progress * 100).toInt()}% — you can keep using Qal")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setProgress(100, (progress * 100).toInt(), false)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification)
    }

    private fun ensureChannel() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Exports", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "Shows progress while a captioned video is being written"
                    },
                )
            }
        }
    }

    companion object {
        const val KEY_JOB_ID = "job_id"
        const val KEY_PROJECT_ID = "project_id"
        const val KEY_SOURCE_PATH = "source_path"
        const val KEY_DURATION_MS = "duration_ms"
        const val KEY_WIDTH = "width"
        const val KEY_HEIGHT = "height"
        const val KEY_SAFE_TOP = "safe_top"
        const val KEY_SAFE_BOTTOM = "safe_bottom"
        const val KEY_SAFE_START = "safe_start"
        const val KEY_SAFE_END = "safe_end"
        const val KEY_STYLE = "style"
        const val KEY_IS_ETHIOPIC = "is_ethiopic"
        const val KEY_INCLUDE_SRT = "include_srt"
        const val KEY_INCLUDE_VTT = "include_vtt"
        const val KEY_PROGRESS = "progress"
        const val KEY_OUTPUT_PATH = "output_path"
        const val KEY_ERROR = "error"

        private const val CHANNEL_ID = "qal_exports"
        private const val NOTIFICATION_ID = 4242

        fun enqueue(context: Context, request: ExportRequest, jobId: String): Operation {
            val data = workDataOf(
                KEY_JOB_ID to jobId,
                KEY_PROJECT_ID to request.projectId,
                KEY_SOURCE_PATH to request.sourcePath,
                KEY_DURATION_MS to request.durationMs,
                KEY_WIDTH to request.frame.widthPx,
                KEY_HEIGHT to request.frame.heightPx,
                KEY_SAFE_TOP to request.frame.safeTop,
                KEY_SAFE_BOTTOM to request.frame.safeBottom,
                KEY_SAFE_START to request.frame.safeStart,
                KEY_SAFE_END to request.frame.safeEnd,
                KEY_STYLE to request.style.encode(),
                KEY_IS_ETHIOPIC to request.isEthiopic,
                KEY_INCLUDE_SRT to request.includeSrt,
                KEY_INCLUDE_VTT to request.includeVtt,
            )
            val work = OneTimeWorkRequestBuilder<ExportWorker>()
                .setInputData(data)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                        .build(),
                )
                .build()
            return WorkManager.getInstance(context).enqueueUniqueWork(
                "export-$jobId",
                androidx.work.ExistingWorkPolicy.REPLACE,
                work,
            )
        }

        fun cancel(context: Context, jobId: String) {
            WorkManager.getInstance(context).cancelUniqueWork("export-$jobId")
        }
    }
}
