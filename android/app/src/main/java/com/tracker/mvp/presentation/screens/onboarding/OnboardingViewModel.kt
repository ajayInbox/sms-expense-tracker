package com.tracker.mvp.presentation.screens.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.worker.InboxSyncWorker
import com.tracker.mvp.data.worker.WorkScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OnboardingUiState(
    val isScanning: Boolean = false,
    val scanComplete: Boolean = false,
    val scannedCount: Int = 0,
    val draftsCount: Int = 0,
    val unparsedCount: Int = 0,
    val errorMessage: String? = null
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val syncPreferences: SyncPreferences,
    private val workScheduler: WorkScheduler
) : ViewModel() {

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    fun start30DayScan() {
        if (_uiState.value.isScanning) return
        val workId = workScheduler.enqueueInboxSync(daysBack = 30)
        _uiState.update { it.copy(isScanning = true, scanComplete = false, errorMessage = null) }

        viewModelScope.launch {
            try {
                val info = workScheduler.observeWorkInfo(workId)
                    .first { it != null && it.state.isFinished }
                if (info?.state == WorkInfo.State.SUCCEEDED) {
                    val scanned = info.outputData.getInt(InboxSyncWorker.KEY_OUT_SCANNED, 0)
                    val drafts = info.outputData.getInt(InboxSyncWorker.KEY_OUT_DRAFTS, 0)
                    val unparsed = info.outputData.getInt(InboxSyncWorker.KEY_OUT_UNPARSED, 0)
                    syncPreferences.setOnboardingCompleted(true)
                    _uiState.update {
                        it.copy(
                            isScanning = false,
                            scanComplete = true,
                            scannedCount = scanned,
                            draftsCount = drafts,
                            unparsedCount = unparsed
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isScanning = false,
                            errorMessage = "Could not scan SMS inbox. You can retry or skip for now."
                        )
                    }
                }
            } finally {
                if (_uiState.value.isScanning) {
                    _uiState.update { it.copy(isScanning = false) }
                }
            }
        }
    }

    fun completeOnboardingAndContinue(onDone: () -> Unit) {
        viewModelScope.launch {
            syncPreferences.setOnboardingCompleted(true)
            onDone()
        }
    }
}
