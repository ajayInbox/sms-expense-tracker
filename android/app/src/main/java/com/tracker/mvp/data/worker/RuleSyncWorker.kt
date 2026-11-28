package com.tracker.mvp.data.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.tracker.mvp.data.local.prefs.TokenStorage
import com.tracker.mvp.data.repository.RuleRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.IOException

@HiltWorker
class RuleSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val ruleRepository: RuleRepository,
    private val tokenStorage: TokenStorage,
    private val workScheduler: WorkScheduler
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (tokenStorage.getSession() == null) {
            return Result.success()
        }
        return try {
            val outcome = ruleRepository.syncRulesAndReprocess()
            if (outcome.resolvedUnparsedCount > 0) {
                workScheduler.enqueueExpenseSync()
            }
            Result.success(
                workDataOf(
                    KEY_OUT_SYNCED to outcome.syncedRulesCount,
                    KEY_OUT_RESOLVED to outcome.resolvedUnparsedCount,
                    KEY_OUT_VERSION to outcome.latestVersion
                )
            )
        } catch (e: IOException) {
            Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val KEY_OUT_SYNCED = "out_synced"
        const val KEY_OUT_RESOLVED = "out_resolved"
        const val KEY_OUT_VERSION = "out_version"
    }
}
