package com.tracker.mvp.data.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WorkScheduler @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    fun schedulePeriodicSync() {
        val connected = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val ruleSync = PeriodicWorkRequestBuilder<RuleSyncWorker>(24, TimeUnit.HOURS)
            .setConstraints(connected)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        val expenseSync = PeriodicWorkRequestBuilder<ExpenseSyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(connected)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_RULE_SYNC,
            ExistingPeriodicWorkPolicy.KEEP,
            ruleSync
        )
        workManager.enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_EXPENSE_SYNC,
            ExistingPeriodicWorkPolicy.KEEP,
            expenseSync
        )
    }

    fun enqueueRuleSync(): UUID {
        val request = OneTimeWorkRequestBuilder<RuleSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        workManager.enqueueUniqueWork(UNIQUE_ONE_TIME_RULE_SYNC, ExistingWorkPolicy.REPLACE, request)
        return request.id
    }

    fun enqueueDelayedRuleSync(delaySeconds: Long = 12L): UUID {
        val request = OneTimeWorkRequestBuilder<RuleSyncWorker>()
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        workManager.enqueueUniqueWork(UNIQUE_DELAYED_RULE_SYNC, ExistingWorkPolicy.REPLACE, request)
        return request.id
    }

    fun enqueueExpenseSync(): UUID {
        val request = OneTimeWorkRequestBuilder<ExpenseSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(UNIQUE_ONE_TIME_EXPENSE_SYNC, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        return request.id
    }

    fun enqueueInboxSync(daysBack: Int? = null): UUID {
        val input = if (daysBack != null) {
            workDataOf(InboxSyncWorker.KEY_DAYS_BACK to daysBack)
        } else {
            workDataOf()
        }
        val request = OneTimeWorkRequestBuilder<InboxSyncWorker>()
            .setInputData(input)
            .build()
        workManager.enqueueUniqueWork(UNIQUE_ONE_TIME_INBOX_SYNC, ExistingWorkPolicy.REPLACE, request)
        return request.id
    }

    fun observeWorkInfo(id: UUID) = workManager.getWorkInfoByIdFlow(id)

    suspend fun cancelAllUserWorkAndAwait() {
        workManager.cancelUniqueWork(UNIQUE_ONE_TIME_INBOX_SYNC).await()
        workManager.cancelUniqueWork(UNIQUE_ONE_TIME_EXPENSE_SYNC).await()
        workManager.cancelUniqueWork(UNIQUE_ONE_TIME_RULE_SYNC).await()
        workManager.cancelUniqueWork(UNIQUE_DELAYED_RULE_SYNC).await()
        workManager.cancelAllWorkByTag(TAG_LIVE_SMS).await()
        workManager.cancelUniqueWork(UNIQUE_PERIODIC_EXPENSE_SYNC).await()
        workManager.cancelUniqueWork(UNIQUE_PERIODIC_RULE_SYNC).await()
    }

    companion object {
        const val TAG_LIVE_SMS = "live_sms_work"
        private const val UNIQUE_PERIODIC_RULE_SYNC = "periodic_rule_sync"
        private const val UNIQUE_PERIODIC_EXPENSE_SYNC = "periodic_expense_sync"
        private const val UNIQUE_ONE_TIME_RULE_SYNC = "one_time_rule_sync"
        private const val UNIQUE_DELAYED_RULE_SYNC = "delayed_rule_sync"
        private const val UNIQUE_ONE_TIME_EXPENSE_SYNC = "one_time_expense_sync"
        private const val UNIQUE_ONE_TIME_INBOX_SYNC = "one_time_inbox_sync"
    }
}
