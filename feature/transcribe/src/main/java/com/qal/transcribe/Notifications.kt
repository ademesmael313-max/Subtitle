package com.qal.transcribe

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat

/**
 * The foreground notification for a transcription job.
 *
 * A job that can take 90 seconds must be visible while it runs, and must say what
 * it is doing rather than showing an anonymous spinner. The copy is deliberately
 * specific — "Uploading 1.2 MB", "Transcribing" — because the difference between
 * those two states is the difference between a network problem and a provider
 * problem, and the user can act on the first one.
 */
object Notifications {

    const val CHANNEL_ID = "qal_transcription"
    const val TRANSCRIPTION_ID = 4101

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Transcription",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shows progress while a clip is being transcribed."
                setShowBadge(false)
            }
        )
    }

    fun transcription(context: Context, text: String, percent: Int) = NotificationCompat.Builder(context, CHANNEL_ID)
        .setContentTitle("Qal — preparing captions")
        .setContentText(text)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setProgress(100, percent.coerceIn(0, 100), percent <= 0)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .build()
}
