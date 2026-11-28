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
        if (tokenStorage.getSession() == null) {
            return Result.success()
        }
        return try {
            expenseRepository.syncOutboxAndPull()
            Result.success()
        } catch (e: IOException) {
            Result.retry()
        } catch (e: HttpException) {
            if (e.code() >= 500 || e.code() == 429) Result.retry() else Result.failure()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
