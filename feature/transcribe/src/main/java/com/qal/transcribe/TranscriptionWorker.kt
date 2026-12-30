package com.qal.transcribe

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.qal.data.CaptionDao
import com.qal.data.CaptionEntity
import com.qal.data.TranscriptionDao
import com.qal.data.WordEntity
import com.qal.model.CaptionFlag
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

/**
 * One transcription job, end to end, in the background.
 *
 * WorkManager is what makes this survive the things that normally break a long
 * upload: the app going to the background, the device sleeping, the network
 * dropping. The worker is *expedited* so it runs promptly rather than waiting for
 * a background window, and it reports foreground progress because a 90-second job
 * that looks frozen is indistinguishable from a crashed one.
 *
 * Offline is a first-class state, not an error: if there is no network the worker
 * returns `Result.retry()` and WorkManager keeps it queued until connectivity
 * returns. Nothing is lost and nothing is duplicated, because the backend job id
 * is created once and reused.
 */
@HiltWorker
class TranscriptionWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val dao: TranscriptionDao,
    private val captionDao: CaptionDao,
    private val extractor: AudioExtractor,
    private val uploader: UploadClient,
    private val api: TranscriptionApi,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val recordId = inputData.getString(KEY_RECORD_ID) ?: return@withContext Result.failure()
        val record = dao.get(recordId) ?: return@withContext Result.failure()

        Notifications.ensureChannel(applicationContext)
        setForeground(foregroundInfo(recordId, 0, "Preparing"))

        // 1. Extract and compress the audio. Done once, cached on disk.
        val audioFile = extractor.extract(android.net.Uri.parse(record.sourceUri), java.io.File(outputDir(recordId), "audio.m4a"))
        dao.updateProgress(recordId, bytes = audioFile.bytes, stage = "uploading")
        setForeground(foregroundInfo(recordId, 0, "Uploading ${formatSize(audioFile.bytes)}"))

        // 2. Upload, resuming from wherever the last attempt stopped.
        if (!hasNetwork()) {
            return@withContext Result.retry()
        }
        when (val outcome = uploader.upload(record.backendJobId, audioFile.file) { sent, total ->
            val percent = if (total > 0) ((sent * 100) / total).toInt() else 0
            dao.updateProgress(recordId, bytes = sent, stage = "uploading", percent = percent)
            setForeground(foregroundInfo(recordId, percent, "Uploading"))
        }) {
            is UploadClient.Outcome.Failed -> {
                return@withContext if (outcome.retryable) Result.retry() else Result.failure()
            }
            is UploadClient.Outcome.Done -> Unit
        }

        // 3. Start the job and poll until it is ready or failed.
        api.start(record.backendJobId)
        dao.updateStage(recordId, "transcribing")
        setForeground(foregroundInfo(recordId, 100, "Transcribing"))

        var attempt = 0
        while (true) {
            if (isStopped) return@withContext Result.retry()
            val status = api.status(record.backendJobId)
            when (status.state) {
                "ready" -> {
                    val remote = api.captions(record.backendJobId)
                    val now = System.currentTimeMillis()
                    val captionEntities = remote.mapIndexed { index, caption ->
                        CaptionEntity(
                            id = "$recordId-$index",
                            projectId = record.projectId,
                            captionIndex = index,
                            text = caption.text,
                            startMs = caption.startMs,
                            endMs = caption.endMs,
                            confidence = caption.confidence,
                            translation = null,
                            flags = buildFlags(caption),
                            updatedAtEpochMs = now,
                        )
                    }
                    captionDao.replaceAll(record.projectId, captionEntities, emptyList())
                    dao.markReady(recordId, now)
                    return@withContext Result.success()
                }
                "failed" -> {
                    dao.fail(recordId, status.errorCode ?: "failed")
                    return@withContext Result.failure()
                }
                else -> {
                    attempt += 1
                    if (attempt > MAX_POLLS) {
                        dao.fail(recordId, "timeout")
                        return@withContext Result.failure()
                    }
                    delay(POLL_INTERVAL_MS)
                }
            }
        }
    }

    /** Stale and edited flags travel with the caption so the editor can ask before overwriting. */
    private fun buildFlags(caption: TranscriptionApi.RemoteCaption): String = buildList {
        if (caption.stale) add(CaptionFlag.STALE_TRANSLATION.name)
        if (caption.edited) add(CaptionFlag.MANUAL_EDIT.name)
        if (caption.confidence == null) add("NO_CONFIDENCE")
    }.joinToString(",")

    private fun hasNetwork(): Boolean {
        val manager = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val capabilities = manager?.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun outputDir(recordId: String): java.io.File =
        java.io.File(applicationContext.cacheDir, "transcribe/$recordId").apply { mkdirs() }

    private fun foregroundInfo(recordId: String, percent: Int, text: String): ForegroundInfo {
        val notification = Notifications.transcription(applicationContext, text, percent)
        return if (android.os.Build.VERSION.SDK_INT >= 31) {
            ForegroundInfo(Notifications.TRANSCRIPTION_ID, notification)
        } else {
            ForegroundInfo(Notifications.TRANSCRIPTION_ID, notification)
        }
    }

    private fun formatSize(bytes: Long): String {
        val kb = bytes / 1024.0
        return if (kb >= 1024) String.format("%.1f MB", kb / 1024.0) else String.format("%.0f KB", kb)
    }

    companion object {
        const val KEY_RECORD_ID = "record_id"
        const val POLL_INTERVAL_MS = 1_500L
        const val MAX_POLLS = 400

        fun input(recordId: String): Data = workDataOf(KEY_RECORD_ID to recordId)
    }
}
