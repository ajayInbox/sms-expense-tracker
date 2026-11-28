package com.tracker.mvp.data.repository

import com.tracker.mvp.data.local.DatabaseSeeder
import com.tracker.mvp.data.local.dao.CategoryDao
import com.tracker.mvp.data.local.dao.ExpenseDao
import com.tracker.mvp.data.local.dao.MerchantRuleDao
import com.tracker.mvp.data.local.entity.LocalCategoryEntity
import com.tracker.mvp.data.local.entity.LocalMerchantRuleEntity
import com.tracker.mvp.data.remote.ApiService
import com.tracker.mvp.data.remote.dto.CreateCategoryRequestDto
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CategoryRepository @Inject constructor(
    private val apiService: ApiService,
    private val categoryDao: CategoryDao,
    private val merchantRuleDao: MerchantRuleDao,
    private val expenseDao: ExpenseDao,
    private val databaseSeeder: DatabaseSeeder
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
            categoryDao.deleteAllUserCategories()
            categoryDao.upsertAll(remoteCats)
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
            merchantRuleDao.deleteAll()
            merchantRuleDao.upsertAll(remoteRules)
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
            expenseDao.reassignCategoryToOther(categoryId, System.currentTimeMillis())
            categoryDao.deleteById(categoryId)
        }
    }
}
