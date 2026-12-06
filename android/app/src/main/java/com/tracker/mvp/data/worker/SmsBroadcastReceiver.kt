package com.tracker.mvp.data.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf

class SmsBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return

        val sender = messages.firstOrNull()?.displayOriginatingAddress
            ?: messages.firstOrNull()?.originatingAddress
            ?: return
        val timestampMs = messages.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()
        val fullBody = buildString {
            for (part in messages) {
                part.displayMessageBody?.let { append(it) }
            }
        }
        if (sender.isBlank() || fullBody.isBlank()) return

        val work = OneTimeWorkRequestBuilder<LiveSmsWorker>()
            .addTag(WorkScheduler.TAG_LIVE_SMS)
            .setInputData(
                workDataOf(
                    LiveSmsWorker.KEY_SENDER to sender,
                    LiveSmsWorker.KEY_BODY to fullBody,
                    LiveSmsWorker.KEY_TIMESTAMP_MS to timestampMs
                )
            )
            .build()

        WorkManager.getInstance(context).enqueue(work)
    }
}
