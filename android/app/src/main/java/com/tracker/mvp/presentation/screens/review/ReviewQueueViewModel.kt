package com.tracker.mvp.presentation.screens.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import com.tracker.mvp.data.local.entity.LocalCategoryEntity
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import com.tracker.mvp.data.local.entity.LocalUnparsedSmsEntity
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.local.prefs.SyncPrefsSnapshot
import com.tracker.mvp.data.repository.CategoryRepository
import com.tracker.mvp.data.repository.ExpenseRepository
import com.tracker.mvp.data.worker.InboxSyncWorker
import com.tracker.mvp.data.worker.WorkScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ReviewQueueUiState(
    val drafts: List<LocalExpenseEntity> = emptyList(),
    val dismissedDrafts: List<LocalExpenseEntity> = emptyList(),
    val unparsed: List<LocalUnparsedSmsEntity> = emptyList(),
    val dismissedUnparsed: List<LocalUnparsedSmsEntity> = emptyList(),
    val categories: List<LocalCategoryEntity> = emptyList(),
    val highConfidenceDraftCount: Int = 0,
    val lastInboxSyncEpochMs: Long = 0L,
    val autoDetectSmsEnabled: Boolean = true,
    val isSyncingInbox: Boolean = false,
    val syncStatusMessage: String? = null,
    val isReporting: Boolean = false,
    val reportError: String? = null
)

@HiltViewModel
class ReviewQueueViewModel @Inject constructor(
    private val expenseRepository: ExpenseRepository,
    categoryRepository: CategoryRepository,
    syncPreferences: SyncPreferences,
    private val workScheduler: WorkScheduler
) : ViewModel() {

    private val isSyncingInbox = MutableStateFlow(false)
    private val syncStatusMessage = MutableStateFlow<String?>(null)
    private val isReporting = MutableStateFlow(false)
    private val reportError = MutableStateFlow<String?>(null)

    val uiState: StateFlow<ReviewQueueUiState> = combine(
        expenseRepository.observeDrafts(),
        expenseRepository.observeIgnoredDrafts(),
        expenseRepository.observePendingUnparsed(),
        expenseRepository.observeDismissedUnparsed(),
        categoryRepository.observeCategories(),
        syncPreferences.preferencesFlow,
        isSyncingInbox,
        syncStatusMessage,
        isReporting,
        reportError
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val drafts = values[0] as List<LocalExpenseEntity>
        @Suppress("UNCHECKED_CAST")
        val dismissed = values[1] as List<LocalExpenseEntity>
        @Suppress("UNCHECKED_CAST")
        val unparsed = values[2] as List<LocalUnparsedSmsEntity>
        @Suppress("UNCHECKED_CAST")
        val dismissedUnparsed = values[3] as List<LocalUnparsedSmsEntity>
        @Suppress("UNCHECKED_CAST")
        val categories = values[4] as List<LocalCategoryEntity>
        val syncPrefs = values[5] as SyncPrefsSnapshot
        val syncing = values[6] as Boolean
        val syncMsg = values[7] as String?
        val reporting = values[8] as Boolean
        val err = values[9] as String?

        ReviewQueueUiState(
            drafts = drafts,
            dismissedDrafts = dismissed,
            unparsed = unparsed,
            dismissedUnparsed = dismissedUnparsed,
            categories = categories,
            highConfidenceDraftCount = drafts.count { it.parseConfidence == "HIGH" },
            lastInboxSyncEpochMs = syncPrefs.lastInboxSyncEpochMs,
            autoDetectSmsEnabled = syncPrefs.autoDetectSmsEnabled,
            isSyncingInbox = syncing,
            syncStatusMessage = syncMsg,
            isReporting = reporting,
            reportError = err
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReviewQueueUiState())

    fun clearSyncStatusMessage() {
        syncStatusMessage.value = null
    }

    fun syncInbox(daysBack: Int? = null) {
        if (isSyncingInbox.value) return
        val workId = workScheduler.enqueueInboxSync(daysBack)
        isSyncingInbox.value = true
        viewModelScope.launch {
            try {
                val info = workScheduler.observeWorkInfo(workId)
                    .first { it != null && it.state.isFinished }
                if (info?.state == WorkInfo.State.SUCCEEDED) {
                    val scanned = info.outputData.getInt(InboxSyncWorker.KEY_OUT_SCANNED, 0)
                    val drafts = info.outputData.getInt(InboxSyncWorker.KEY_OUT_DRAFTS, 0)
                    val unparsed = info.outputData.getInt(InboxSyncWorker.KEY_OUT_UNPARSED, 0)
                    syncStatusMessage.value = "Scanned $scanned SMS → $drafts drafts, $unparsed unrecognized"
                } else {
                    syncStatusMessage.value = "SMS inbox scan failed"
                }
            } finally {
                isSyncingInbox.value = false
            }
        }
    }

    fun confirmDraft(expenseId: String) {
        viewModelScope.launch {
            expenseRepository.updateDraftStatus(expenseId, "CONFIRMED")
            workScheduler.enqueueExpenseSync()
        }
    }

    fun ignoreDraft(expenseId: String) {
        viewModelScope.launch {
            expenseRepository.updateDraftStatus(expenseId, "IGNORED")
            workScheduler.enqueueExpenseSync()
        }
    }

    fun undoToDraft(expenseId: String) {
        viewModelScope.launch {
            expenseRepository.updateDraftStatus(expenseId, "DRAFT")
            workScheduler.enqueueExpenseSync()
        }
    }

    fun confirmAllHighConfidence() {
        viewModelScope.launch {
            val count = expenseRepository.confirmAllHighConfidenceDrafts()
            if (count > 0) workScheduler.enqueueExpenseSync()
        }
    }

    fun saveEditedExpense(
        existingId: String?,
        linkedUnparsedId: String?,
        amountPaise: Long,
        merchant: String,
        categoryId: String,
        occurredAtEpochMs: Long,
        paymentInstrument: String?,
        notes: String?,
        rememberMerchantCategory: Boolean,
        direction: String = "DEBIT"
    ) {
        viewModelScope.launch {
            expenseRepository.saveOrUpdateExpense(
                existingId = existingId,
                amountPaise = amountPaise,
                merchant = merchant,
                categoryId = categoryId,
                occurredAtEpochMs = occurredAtEpochMs,
                paymentInstrument = paymentInstrument,
                notes = notes,
                status = "CONFIRMED",
                rememberMerchantCategory = rememberMerchantCategory,
                linkedUnparsedId = linkedUnparsedId,
                direction = direction
            )
            workScheduler.enqueueExpenseSync()
        }
    }

    fun deleteDraft(expenseId: String) {
        viewModelScope.launch {
            expenseRepository.softDeleteExpense(expenseId)
            workScheduler.enqueueExpenseSync()
        }
    }

    fun restoreExpense(expenseId: String) {
        viewModelScope.launch {
            expenseRepository.restoreDeletedExpense(expenseId)
            workScheduler.enqueueExpenseSync()
        }
    }

    fun dismissUnparsed(unparsedId: String) {
        viewModelScope.launch {
            expenseRepository.dismissUnparsed(unparsedId)
        }
    }

    fun restoreUnparsed(unparsedId: String) {
        viewModelScope.launch {
            expenseRepository.restoreUnparsed(unparsedId)
        }
    }

    fun deleteUnparsed(unparsedId: String) {
        viewModelScope.launch {
            expenseRepository.deleteUnparsed(unparsedId)
        }
    }

    fun clearReportError() {
        reportError.value = null
    }

    fun submitMaskedReport(unparsedId: String, maskedBody: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            isReporting.value = true
            reportError.value = null
            val res = expenseRepository.reportUnparsedFormat(unparsedId, maskedBody)
            isReporting.value = false
            res.fold(
                onSuccess = {
                    workScheduler.enqueueDelayedRuleSync()
                    onSuccess()
                },
                onFailure = { err -> reportError.value = err.message ?: "Failed to submit report" }
            )
        }
    }

    fun submitDraftMaskedReport(expenseId: String, maskedBody: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            isReporting.value = true
            reportError.value = null
            val res = expenseRepository.reportLowConfidenceDraftFormat(expenseId, maskedBody)
            isReporting.value = false
            res.fold(
                onSuccess = {
                    workScheduler.enqueueDelayedRuleSync()
                    onSuccess()
                },
                onFailure = { err -> reportError.value = err.message ?: "Failed to submit report" }
            )
        }
    }
}
