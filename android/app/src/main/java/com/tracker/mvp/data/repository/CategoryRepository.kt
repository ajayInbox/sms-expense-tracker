package com.tracker.mvp.data.repository

import androidx.room.withTransaction
import com.tracker.mvp.data.local.AppDatabase
import com.tracker.mvp.data.local.DatabaseSeeder
import com.tracker.mvp.data.local.dao.CategoryDao
import com.tracker.mvp.data.local.dao.ExpenseDao
import com.tracker.mvp.data.local.dao.MerchantRuleDao
import com.tracker.mvp.data.local.entity.ExpenseSyncState
import com.tracker.mvp.data.local.entity.LocalCategoryEntity
import com.tracker.mvp.data.local.entity.LocalMerchantRuleEntity
import com.tracker.mvp.data.remote.ApiService
import com.tracker.mvp.data.remote.dto.CreateCategoryRequestDto
import com.tracker.mvp.data.remote.dto.UpsertMerchantRuleRequestDto
import com.tracker.mvp.data.worker.WorkScheduler
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CategoryRepository @Inject constructor(
    private val apiService: ApiService,
    private val categoryDao: CategoryDao,
    private val merchantRuleDao: MerchantRuleDao,
    private val expenseDao: ExpenseDao,
    private val databaseSeeder: DatabaseSeeder,
    private val workScheduler: WorkScheduler,
    private val database: AppDatabase
) {
    fun observeCategories(): Flow<List<LocalCategoryEntity>> = categoryDao.observeAll()

    fun observeMerchantRules(): Flow<List<LocalMerchantRuleEntity>> = merchantRuleDao.observeAll()

    suspend fun ensureSeeded() {
        databaseSeeder.ensureSeeded()
    }

    suspend fun syncFromRemote() {
        databaseSeeder.ensureSeeded()
        val remoteCats = apiService.listCategories().map {
            LocalCategoryEntity(
                id = it.id,
                name = it.name,
                iconKey = it.iconKey,
                colorHex = it.colorHex,
                isSystem = it.isSystem,
                sortOrder = it.sortOrder
            )
        }
        if (remoteCats.isNotEmpty()) {
            database.withTransaction {
                categoryDao.deleteAllUserCategories()
                categoryDao.upsertAll(remoteCats)
            }
        }

        val pendingOutbox = expenseDao.getBySyncState(ExpenseSyncState.PENDING_CREATE, 500) +
            expenseDao.getBySyncState(ExpenseSyncState.PENDING_UPDATE, 500)
        val pendingOverridePairs = pendingOutbox.map {
            it.merchant.trim().lowercase(Locale.ROOT) to it.categoryId
        }.toSet()
        val preservedPendingOverrides = merchantRuleDao.getAll().filter {
            it.isUserOverride && (it.keyword.trim().lowercase(Locale.ROOT) to it.categoryId) in pendingOverridePairs
        }

        val remoteRules = apiService.listMerchantRules().map {
            val updatedMs = runCatching { Instant.parse(it.updatedAt).toEpochMilli() }
                .getOrDefault(System.currentTimeMillis())
            LocalMerchantRuleEntity(
                id = it.id,
                keyword = it.keyword,
                categoryId = it.categoryId,
                priority = it.priority,
                isUserOverride = it.isUserOverride,
                updatedAtEpochMs = updatedMs
            )
        }
        if (remoteRules.isNotEmpty()) {
            val remoteUserOverrideKeywords = remoteRules
                .filter { it.isUserOverride }
                .map { it.keyword.trim().lowercase(Locale.ROOT) }
                .toSet()
            val rulesToKeep = preservedPendingOverrides.filter {
                it.keyword.trim().lowercase(Locale.ROOT) !in remoteUserOverrideKeywords
            }
            database.withTransaction {
                merchantRuleDao.deleteAll()
                merchantRuleDao.upsertAll(remoteRules)
                if (rulesToKeep.isNotEmpty()) {
                    merchantRuleDao.upsertAll(rulesToKeep)
                }
            }
        }
    }

    suspend fun createCategory(name: String, iconKey: String, colorHex: String): Result<LocalCategoryEntity> {
        return runCatching {
            val dto = apiService.createCategory(CreateCategoryRequestDto(name.trim(), iconKey, colorHex))
            val entity = LocalCategoryEntity(
                id = dto.id,
                name = dto.name,
                iconKey = dto.iconKey,
                colorHex = dto.colorHex,
                isSystem = dto.isSystem,
                sortOrder = dto.sortOrder
            )
            categoryDao.upsertAll(listOf(entity))
            entity
        }
    }

    suspend fun deleteCustomCategory(categoryId: String): Result<Unit> {
        return runCatching {
            val response = apiService.deleteCategory(categoryId)
            if (!response.isSuccessful && response.code() != 404) {
                error("Failed to delete category (${response.code()})")
            }
            database.withTransaction {
                expenseDao.reassignCategoryToOther(categoryId, System.currentTimeMillis())
                merchantRuleDao.deleteByCategoryId(categoryId)
                categoryDao.deleteById(categoryId)
            }
            workScheduler.enqueueExpenseSync()
        }
    }

    suspend fun saveUserMerchantRule(keyword: String, categoryId: String): Result<LocalMerchantRuleEntity> {
        val normalizedKeyword = keyword.trim().lowercase(Locale.ROOT)
        if (normalizedKeyword.isEmpty() || normalizedKeyword == "unknown merchant") {
            return Result.failure(IllegalArgumentException("Enter a valid merchant keyword"))
        }
        return runCatching {
            val dto = apiService.upsertMerchantRule(
                UpsertMerchantRuleRequestDto(
                    keyword = normalizedKeyword,
                    categoryId = categoryId
                )
            )
            val updatedMs = runCatching { Instant.parse(dto.updatedAt).toEpochMilli() }
                .getOrDefault(System.currentTimeMillis())
            val entity = LocalMerchantRuleEntity(
                id = dto.id,
                keyword = dto.keyword,
                categoryId = dto.categoryId,
                priority = dto.priority,
                isUserOverride = dto.isUserOverride,
                updatedAtEpochMs = updatedMs
            )
            merchantRuleDao.deleteUserOverrideByKeyword(normalizedKeyword)
            merchantRuleDao.upsert(entity)
            entity
        }
    }

    suspend fun deleteUserMerchantRule(rule: LocalMerchantRuleEntity): Result<Unit> {
        if (!rule.isUserOverride) {
            return Result.failure(IllegalStateException("Default merchant rules cannot be deleted"))
        }
        return runCatching {
            val isServerUuid = runCatching { UUID.fromString(rule.id) }.isSuccess
            if (isServerUuid) {
                val response = apiService.deleteMerchantRule(rule.id)
                if (!response.isSuccessful && response.code() != 404) {
                    error("Failed to delete merchant rule (${response.code()})")
                }
            }
            merchantRuleDao.deleteUserOverrideByKeyword(rule.keyword)
        }
    }
}
