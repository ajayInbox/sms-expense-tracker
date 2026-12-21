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
import retrofit2.HttpException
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
        val startUserId = tokenStorage.getSession()?.userId ?: return Result.success()
        return try {
            val outcome = ruleRepository.syncRulesAndReprocess()
            if (tokenStorage.getSession()?.userId != startUserId) {
                return Result.success()
            }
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
            if (runAttemptCount >= MAX_RETRY_ATTEMPTS) Result.failure() else Result.retry()
        } catch (e: HttpException) {
            val retryable = e.code() >= 500 || e.code() == 429 || e.code() == 408
            if (retryable && runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
        } catch (_: Exception) {
            if (runAttemptCount >= MAX_RETRY_ATTEMPTS) Result.failure() else Result.retry()
        }
    }

    companion object {
        const val KEY_OUT_SYNCED = "out_synced"
        const val KEY_OUT_RESOLVED = "out_resolved"
        const val KEY_OUT_VERSION = "out_version"
        private const val MAX_RETRY_ATTEMPTS = 5
    }
}
