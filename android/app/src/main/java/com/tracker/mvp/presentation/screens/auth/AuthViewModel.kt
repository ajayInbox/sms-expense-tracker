package com.tracker.mvp.presentation.screens.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.repository.AuthRepository
import com.tracker.mvp.data.worker.WorkScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AuthUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val syncPreferences: SyncPreferences,
    private val workScheduler: WorkScheduler
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun signIn(email: String, password: String, onSuccess: (needsOnboarding: Boolean) -> Unit) {
        if (!isValidEmail(email)) {
            _uiState.update { it.copy(errorMessage = "Enter a valid email address") }
            return
        }
        if (password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Password is required") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val result = authRepository.login(email, password)
            result.fold(
                onSuccess = {
                    workScheduler.enqueueRuleSync()
                    workScheduler.enqueueExpenseSync()
                    val needsOnboarding = !syncPreferences.snapshot().onboardingCompleted
                    _uiState.update { it.copy(isLoading = false) }
                    onSuccess(needsOnboarding)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = err.message ?: "Sign in failed")
                    }
                }
            )
        }
    }

    fun signUp(fullName: String, email: String, password: String, onSuccess: (needsOnboarding: Boolean) -> Unit) {
        if (fullName.trim().length < 2) {
            _uiState.update { it.copy(errorMessage = "Enter your full name") }
            return
        }
        if (!isValidEmail(email)) {
            _uiState.update { it.copy(errorMessage = "Enter a valid email address") }
            return
        }
        if (password.length < 8) {
            _uiState.update { it.copy(errorMessage = "Password must be at least 8 characters") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val result = authRepository.register(email, password, fullName)
            result.fold(
                onSuccess = {
                    workScheduler.enqueueRuleSync()
                    workScheduler.enqueueExpenseSync()
                    val needsOnboarding = !syncPreferences.snapshot().onboardingCompleted
                    _uiState.update { it.copy(isLoading = false) }
                    onSuccess(needsOnboarding)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = err.message ?: "Registration failed")
                    }
                }
            )
        }
    }

    private fun isValidEmail(email: String): Boolean {
        val trimmed = email.trim()
        return trimmed.contains("@") && trimmed.contains(".") && !trimmed.contains(" ")
    }
}
