package com.tracker.mvp.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.tracker.mvp.data.local.entity.LocalMerchantRuleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MerchantRuleDao {
    @Query("SELECT * FROM merchant_category_rules WHERE sync_state != 'PENDING_DELETE' ORDER BY priority ASC, keyword ASC")
    fun observeAll(): Flow<List<LocalMerchantRuleEntity>>

    @Query("SELECT * FROM merchant_category_rules WHERE sync_state != 'PENDING_DELETE' ORDER BY priority ASC, keyword ASC")
    suspend fun getAll(): List<LocalMerchantRuleEntity>

    @Query("SELECT * FROM merchant_category_rules ORDER BY priority ASC, keyword ASC")
    suspend fun getAllIncludingPending(): List<LocalMerchantRuleEntity>

    @Query("SELECT * FROM merchant_category_rules WHERE sync_state = :syncState")
    suspend fun getBySyncState(syncState: String): List<LocalMerchantRuleEntity>

    @Query("DELETE FROM merchant_category_rules WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM merchant_category_rules")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<LocalMerchantRuleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: LocalMerchantRuleEntity)

    @Query("DELETE FROM merchant_category_rules WHERE LOWER(keyword) = LOWER(:keyword) AND is_user_override = 1")
    suspend fun deleteUserOverrideByKeyword(keyword: String)

    @Query("DELETE FROM merchant_category_rules WHERE category_id = :categoryId")
    suspend fun deleteByCategoryId(categoryId: String)

    @Query("DELETE FROM merchant_category_rules")
    suspend fun deleteAll()
}
