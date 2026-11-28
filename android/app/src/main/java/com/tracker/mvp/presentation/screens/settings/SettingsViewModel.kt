package com.tracker.mvp.presentation.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import com.tracker.mvp.data.local.entity.LocalCategoryEntity
import com.tracker.mvp.data.local.prefs.StoredSession
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.local.prefs.SyncPrefsSnapshot
import com.tracker.mvp.data.repository.AuthRepository
import com.tracker.mvp.data.repository.CategoryRepository
import com.tracker.mvp.data.repository.ExpenseRepository
import com.tracker.mvp.data.repository.RuleRepository
import com.tracker.mvp.data.worker.InboxSyncWorker
import com.tracker.mvp.data.worker.RuleSyncWorker
import com.tracker.mvp.data.worker.WorkScheduler
import com.tracker.mvp.domain.usecase.ExportCsvUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.YearMonth
import javax.inject.Inject

data class SettingsUiState(
    val userName: String = "",
    val userEmail: String = "",
    val pendingOutboxCount: Int = 0,
    val draftCount: Int = 0,
    val syncPrefs: SyncPrefsSnapshot = SyncPrefsSnapshot(),
    val activeRulesCount: Int = 0,
    val categories: List<LocalCategoryEntity> = emptyList(),
    val isSyncingExpenses: Boolean = false,
    val isScanningInbox: Boolean = false,
    val isUpdatingRules: Boolean = false,
    val statusMessage: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val expenseRepository: ExpenseRepository,
    private val categoryRepository: CategoryRepository,
    private val ruleRepository: RuleRepository,
    private val syncPreferences: SyncPreferences,
    private val workScheduler: WorkScheduler,
    private val exportCsvUseCase: ExportCsvUseCase
) : ViewModel() {

    private val isSyncingExpenses = MutableStateFlow(false)
    private val isScanningInbox = MutableStateFlow(false)
    private val isUpdatingRules = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        authRepository.sessionFlow,
        expenseRepository.observePendingOutboxCount(),
        expenseRepository.observeDraftCount(),
        syncPreferences.preferencesFlow,
        ruleRepository.observeActiveRules(),
        categoryRepository.observeCategories(),
        isSyncingExpenses,
        isScanningInbox,
        isUpdatingRules,
        statusMessage
    ) { values ->
        val session = values[0] as? StoredSession
        val outbox = values[1] as Int
        val drafts = values[2] as Int
        val prefs = values[3] as SyncPrefsSnapshot
        @Suppress("UNCHECKED_CAST")
        val rules = values[4] as List<*>
        @Suppress("UNCHECKED_CAST")
        val cats = values[5] as List<LocalCategoryEntity>
        SettingsUiState(
            userName = session?.userName.orEmpty(),
            userEmail = session?.userEmail.orEmpty(),
            pendingOutboxCount = outbox,
            draftCount = drafts,
            syncPrefs = prefs,
            activeRulesCount = rules.size,
            categories = cats,
            isSyncingExpenses = values[6] as Boolean,
            isScanningInbox = values[7] as Boolean,
            isUpdatingRules = values[8] as Boolean,
            statusMessage = values[9] as String?
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun clearStatusMessage() {
        statusMessage.value = null
    }

    fun setAutoDetectSmsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            syncPreferences.setAutoDetectSmsEnabled(enabled)
        }
    }

    fun setAppThemeMode(mode: String) {
        viewModelScope.launch {
            syncPreferences.setAppThemeMode(mode)
        }
    }

    fun syncNow() {
        val workId = workScheduler.enqueueExpenseSync()
        isSyncingExpenses.value = true
        viewModelScope.launch {
            workScheduler.observeWorkInfo(workId).collect { info ->
                if (info == null) return@collect
                if (info.state.isFinished) {
                    isSyncingExpenses.value = false
                    statusMessage.value = if (info.state == WorkInfo.State.SUCCEEDED) {
                        "Sync completed"
                    } else {
                        "Sync failed; will retry automatically"
                    }
                }
            }
        }
    }

    fun scanInbox(daysBack: Int = 30) {
        val workId = workScheduler.enqueueInboxSync(daysBack)
        isScanningInbox.value = true
        viewModelScope.launch {
            workScheduler.observeWorkInfo(workId).collect { info ->
                if (info == null) return@collect
                if (info.state.isFinished) {
                    isScanningInbox.value = false
                    if (info.state == WorkInfo.State.SUCCEEDED) {
                        val scanned = info.outputData.getInt(InboxSyncWorker.KEY_OUT_SCANNED, 0)
                        val drafts = info.outputData.getInt(InboxSyncWorker.KEY_OUT_DRAFTS, 0)
                        val unparsed = info.outputData.getInt(InboxSyncWorker.KEY_OUT_UNPARSED, 0)
                        statusMessage.value = "Scanned $scanned SMS → $drafts drafts, $unparsed unrecognized"
                    } else {
                        statusMessage.value = "SMS inbox scan failed"
                    }
                }
            }
        }
    }

    fun checkForRuleUpdates() {
        val workId = workScheduler.enqueueRuleSync()
        isUpdatingRules.value = true
        viewModelScope.launch {
            workScheduler.observeWorkInfo(workId).collect { info ->
                if (info == null) return@collect
                if (info.state.isFinished) {
                    isUpdatingRules.value = false
                    if (info.state == WorkInfo.State.SUCCEEDED) {
                        val synced = info.outputData.getInt(RuleSyncWorker.KEY_OUT_SYNCED, 0)
                        val resolved = info.outputData.getInt(RuleSyncWorker.KEY_OUT_RESOLVED, 0)
                        val version = info.outputData.getLong(RuleSyncWorker.KEY_OUT_VERSION, 0L)
                        statusMessage.value = when {
                            resolved > 0 -> "Rules updated to v$version · $resolved unparsed SMS converted to drafts!"
                            synced > 0 -> "Rules updated to v$version ($synced new/updated)"
                            else -> "Rules are up to date (v$version)"
                        }
                    } else {
                        statusMessage.value = "Could not fetch rule updates"
                    }
                }
            }
        }
    }

    suspend fun buildCurrentMonthCsv(): String = exportCsvUseCase(YearMonth.now())

    fun createCategory(name: String, iconKey: String, colorHex: String) {
        viewModelScope.launch {
            categoryRepository.createCategory(name, iconKey, colorHex)
                .onFailure { statusMessage.value = it.message ?: "Could not create category" }
        }
    }

    fun deleteCategory(categoryId: String) {
        viewModelScope.launch {
            categoryRepository.deleteCustomCategory(categoryId)
                .onFailure { statusMessage.value = it.message ?: "Could not delete category" }
        }
    }

    fun logout(onLoggedOut: () -> Unit) {
        viewModelScope.launch {
            authRepository.logout()
            onLoggedOut()
        }
    }
}
