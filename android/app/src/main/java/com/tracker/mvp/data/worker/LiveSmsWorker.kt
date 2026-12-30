package com.tracker.mvp.data.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.tracker.mvp.MainActivity
import com.tracker.mvp.data.local.entity.ExpenseDirection
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.local.prefs.TokenStorage
import com.tracker.mvp.domain.usecase.IngestSmsBatchUseCase
import com.tracker.parser.model.RawSms
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.text.NumberFormat
import java.util.Locale

@HiltWorker
class LiveSmsWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val ingestSmsBatchUseCase: IngestSmsBatchUseCase,
    private val workScheduler: WorkScheduler,
    private val syncPreferences: SyncPreferences,
    private val tokenStorage: TokenStorage
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (tokenStorage.getSession() == null || !syncPreferences.snapshot().autoDetectSmsEnabled) {
            return Result.success()
        }
        val sender = inputData.getString(KEY_SENDER)?.takeIf { it.isNotBlank() } ?: return Result.failure()
        val body = inputData.getString(KEY_BODY)?.takeIf { it.isNotBlank() } ?: return Result.failure()
        val timestampMs = inputData.getLong(KEY_TIMESTAMP_MS, System.currentTimeMillis())

        val summary = ingestSmsBatchUseCase(
            messages = listOf(RawSms(sender = sender, body = body, receivedAtMillis = timestampMs)),
            source = "SMS_LIVE"
        )

        if (summary.draftsCreated > 0) {
            summary.createdDrafts.firstOrNull()?.let { draft ->
                val formatted = formatRupees(draft.amountPaise)
                val prefix = when (ExpenseDirection.normalize(draft.direction)) {
                    ExpenseDirection.CREDIT -> "New credit draft"
                    ExpenseDirection.TRANSFER -> "New transfer draft"
                    else -> "New draft"
                }
                postReviewNotification(
                    notificationId = draft.id.hashCode(),
                    title = "$prefix: $formatted at ${draft.merchant}",
                    body = "Tap to review and confirm in SMS Expense Tracker"
                )
            }
            workScheduler.enqueueExpenseSync()
        } else if (summary.unparsedCreated > 0) {
            postReviewNotification(
                notificationId = ("unparsed_${sender}_${timestampMs}").hashCode(),
                title = "Unrecognized bank SMS from $sender",
                body = "Tap to log manually or report the SMS format in SMS Expense Tracker"
            )
        }

        return Result.success()
    }

    private fun postReviewNotification(
        notificationId: Int,
        title: String,
        body: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Expense Drafts",
            NotificationManager.IMPORTANCE_DEFAULT
        )
        manager.createNotificationChannel(channel)

        val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(applicationContext).notify(notificationId, notification)
        }
    }

    private fun formatRupees(amountPaise: Long): String {
        val rupees = amountPaise / 100.0
        val fmt = NumberFormat.getNumberInstance(Locale("en", "IN")).apply {
            minimumFractionDigits = if (amountPaise % 100L == 0L) 0 else 2
            maximumFractionDigits = 2
        }
        return "₹${fmt.format(rupees)}"
    }

    companion object {
        const val KEY_SENDER = "sender"
        const val KEY_BODY = "body"
        const val KEY_TIMESTAMP_MS = "timestamp_ms"
        private const val CHANNEL_ID = "expense_drafts"
    }
}
