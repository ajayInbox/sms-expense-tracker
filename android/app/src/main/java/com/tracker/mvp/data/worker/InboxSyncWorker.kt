package com.tracker.mvp.data.worker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.local.prefs.TokenStorage
import com.tracker.mvp.data.local.sms.SmsInboxReader
import com.tracker.mvp.domain.usecase.IngestSmsBatchUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

@HiltWorker
class InboxSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val smsInboxReader: SmsInboxReader,
    private val ingestSmsBatchUseCase: IngestSmsBatchUseCase,
    private val syncPreferences: SyncPreferences,
    private val tokenStorage: TokenStorage,
    private val workScheduler: WorkScheduler
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (tokenStorage.getSession() == null) {
            return Result.success()
        }
        val hasReadSms = ContextCompat.checkSelfPermission(
            applicationContext,
            Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasReadSms) {
            return Result.failure(workDataOf("error" to "READ_SMS_NOT_GRANTED"))
        }

        val now = System.currentTimeMillis()
        val requestedDays = inputData.getInt(KEY_DAYS_BACK, -1)
        val snapshot = syncPreferences.snapshot()

        val sinceMillis = when {
            requestedDays > 0 -> now - TimeUnit.DAYS.toMillis(requestedDays.toLong())
            snapshot.lastInboxSyncEpochMs > 0L -> maxOf(0L, snapshot.lastInboxSyncEpochMs - OVERLAP_MS)
            else -> now - TimeUnit.DAYS.toMillis(DEFAULT_BACKFILL_DAYS)
        }

        val startUserId = tokenStorage.getSession()?.userId ?: return Result.success()
        var scanned = 0
        var drafts = 0
        var unparsed = 0
        var abortedDueToLogout = false

        val completed = try {
            smsInboxReader.readChunks(
                sinceMillis = sinceMillis,
                chunkSize = 200,
                shouldContinue = { !isStopped && tokenStorage.getSession()?.userId == startUserId }
            ) { chunk ->
                if (isStopped || tokenStorage.getSession()?.userId != startUserId) {
                    abortedDueToLogout = true
                    return@readChunks
                }
                val summary = ingestSmsBatchUseCase(chunk, source = "SMS_BACKFILL")
                scanned += summary.scannedCount
                drafts += summary.draftsCreated
                unparsed += summary.unparsedCreated
            }
        } catch (_: SecurityException) {
            return Result.failure()
        }

        if (!completed || abortedDueToLogout || isStopped || tokenStorage.getSession()?.userId != startUserId) {
            return if (!completed && !abortedDueToLogout && tokenStorage.getSession()?.userId == startUserId) {
                Result.retry()
            } else {
                Result.success()
            }
        }

        syncPreferences.setLastInboxSync(now, scanned, drafts, unparsed)

        if (drafts > 0) {
            workScheduler.enqueueExpenseSync()
        }

        return Result.success(
            workDataOf(
                KEY_OUT_SCANNED to scanned,
                KEY_OUT_DRAFTS to drafts,
                KEY_OUT_UNPARSED to unparsed
            )
        )
    }

    companion object {
        const val KEY_DAYS_BACK = "days_back"
        const val KEY_OUT_SCANNED = "out_scanned"
        const val KEY_OUT_DRAFTS = "out_drafts"
        const val KEY_OUT_UNPARSED = "out_unparsed"
        private const val DEFAULT_BACKFILL_DAYS = 30L
        private const val OVERLAP_MS = 5 * 60_000L
    }
}
