package com.tracker.mvp.data.repository

import com.tracker.mvp.data.local.DatabaseSeeder
import com.tracker.mvp.data.local.dao.CategoryDao
import com.tracker.mvp.data.local.dao.ExpenseDao
import com.tracker.mvp.data.local.dao.MerchantRuleDao
import com.tracker.mvp.data.local.dao.UnparsedSmsDao
import com.tracker.mvp.data.local.prefs.StoredSession
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.local.prefs.TokenStorage
import com.tracker.mvp.data.remote.ApiService
import com.tracker.mvp.data.remote.dto.ApiErrorDto
import com.tracker.mvp.data.remote.dto.LoginRequestDto
import com.tracker.mvp.data.remote.dto.LogoutRequestDto
import com.tracker.mvp.data.remote.dto.RegisterRequestDto
import com.tracker.mvp.data.worker.WorkScheduler
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepository @Inject constructor(
    private val apiService: ApiService,
    private val tokenStorage: TokenStorage,
    private val syncPreferences: SyncPreferences,
    private val expenseDao: ExpenseDao,
    private val unparsedSmsDao: UnparsedSmsDao,
    private val categoryDao: CategoryDao,
    private val merchantRuleDao: MerchantRuleDao,
    private val databaseSeeder: DatabaseSeeder,
    private val workScheduler: WorkScheduler,
    private val json: Json
) {
    val sessionFlow: StateFlow<StoredSession?> = tokenStorage.sessionFlow
    val authExpiredEvents: SharedFlow<Unit> = tokenStorage.authExpiredEvents

    suspend fun register(email: String, password: String, fullName: String): Result<StoredSession> {
        return runCatchingApi {
            val response = apiService.register(
                RegisterRequestDto(email.trim(), password, fullName.trim())
            )
            val session = StoredSession(
                accessToken = response.accessToken,
                refreshToken = response.refreshToken,
                userId = response.user.id,
                userEmail = response.user.email,
                userName = response.user.fullName
            )
            databaseSeeder.ensureSeeded()
            tokenStorage.saveSession(session)
            workScheduler.schedulePeriodicSync()
            session
        }
    }

    suspend fun login(email: String, password: String): Result<StoredSession> {
        return runCatchingApi {
            val response = apiService.login(LoginRequestDto(email.trim(), password))
            val session = StoredSession(
                accessToken = response.accessToken,
                refreshToken = response.refreshToken,
                userId = response.user.id,
                userEmail = response.user.email,
                userName = response.user.fullName
            )
            databaseSeeder.ensureSeeded()
            tokenStorage.saveSession(session)
            workScheduler.schedulePeriodicSync()
            session
        }
    }

    suspend fun pendingUnsyncedCount(): Int = expenseDao.getPendingOutboxCount()

    suspend fun logout(allDevices: Boolean = false) {
        if (allDevices) {
            runCatching { apiService.logoutAll() }
        } else {
            val refreshToken = tokenStorage.getRefreshToken()
            if (!refreshToken.isNullOrBlank()) {
                runCatching { apiService.logout(LogoutRequestDto(refreshToken)) }
            }
        }
        tokenStorage.clear(emitExpired = false)
        workScheduler.cancelAllUserWorkAndAwait()
        expenseDao.deleteAll()
        unparsedSmsDao.deleteAll()
        categoryDao.deleteAllUserCategories()
        merchantRuleDao.deleteAll()
        syncPreferences.resetUserSyncCursors()
        databaseSeeder.ensureSeeded()
    }

    private inline fun <T> runCatchingApi(block: () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: HttpException) {
            val message = parseHttpError(e) ?: "Request failed (${e.code()})"
            Result.failure(IllegalStateException(message, e))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseHttpError(e: HttpException): String? {
        return try {
            val raw = e.response()?.errorBody()?.string() ?: return null
            json.decodeFromString<ApiErrorDto>(raw).message
        } catch (_: Exception) {
            null
        }
    }
}
