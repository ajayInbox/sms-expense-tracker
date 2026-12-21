package com.tracker.mvp.data.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.tracker.mvp.data.local.prefs.TokenStorage
import com.tracker.mvp.data.repository.ExpenseRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import retrofit2.HttpException
import java.io.IOException

@HiltWorker
class ExpenseSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val expenseRepository: ExpenseRepository,
    private val tokenStorage: TokenStorage
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val startUserId = tokenStorage.getSession()?.userId ?: return Result.success()
        return try {
            expenseRepository.syncOutboxAndPull(expectedUserId = startUserId)
            Result.success()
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
        private const val MAX_RETRY_ATTEMPTS = 5
    }
}
