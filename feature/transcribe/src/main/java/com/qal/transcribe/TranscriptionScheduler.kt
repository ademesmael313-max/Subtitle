package com.qal.transcribe

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.qal.model.TokenProvider

/**
 * Enqueues transcription work.
 *
 * Two properties matter here and both are easy to get wrong:
 *
 * * **Unique work per record.** A job is enqueued by its record id with
 *   `REPLACE`, so tapping "Transcribe" twice cannot create two uploads. This is the
 *   client half of the no-duplicate-jobs guarantee; the idempotency key is the
 *   server half.
 * * **Expedited, not deferred.** Transcription is user-initiated and time-bound —
 *   the target is editable captions within 90 seconds — so it runs as an expedited
 *   job rather than waiting for a background window. If the OS refuses expedited
 *   work (quota), WorkManager downgrades it to a normal job rather than dropping it.
 */
object TranscriptionScheduler {

    fun enqueue(context: Context, recordId: String) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<TranscriptionWorker>()
            .setInputData(workDataOf(TranscriptionWorker.KEY_RECORD_ID to recordId))
            .setConstraints(constraints)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag("transcription")
            .addTag("record-$recordId")
            .build()

        WorkManager.getInstance(context)
            .enqueueUniqueWork("transcribe-$recordId", ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context, recordId: String) {
        WorkManager.getInstance(context).cancelUniqueWork("transcribe-$recordId")
    }
}
