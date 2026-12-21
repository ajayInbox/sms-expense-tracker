package com.tracker.mvp.data.local.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import kotlinx.coroutines.flow.Flow

data class CategoryExpenseCount(
    @ColumnInfo(name = "category_id") val categoryId: String,
    @ColumnInfo(name = "active_count") val activeCount: Int
)

@Dao
interface ExpenseDao {
    @Query(
        """
        SELECT * FROM expenses
        WHERE deleted = 0
          AND status = 'CONFIRMED'
          AND occurred_at_epoch_ms >= :startMs
          AND occurred_at_epoch_ms < :endMs
        ORDER BY occurred_at_epoch_ms DESC
        """
    )
    fun observeConfirmedBetween(startMs: Long, endMs: Long): Flow<List<LocalExpenseEntity>>

    @Query(
        """
        SELECT * FROM expenses
        WHERE deleted = 0 AND status = 'DRAFT'
        ORDER BY occurred_at_epoch_ms DESC
        """
    )
    fun observeDrafts(): Flow<List<LocalExpenseEntity>>

    @Query("SELECT COUNT(*) FROM expenses WHERE deleted = 0 AND status = 'DRAFT'")
    fun observeDraftCount(): Flow<Int>

    @Query(
        """
        SELECT category_id, COUNT(*) AS active_count
        FROM expenses
        WHERE deleted = 0 AND status != 'IGNORED'
        GROUP BY category_id
        """
    )
    fun observeActiveCountsByCategory(): Flow<List<CategoryExpenseCount>>

    @Query("SELECT MIN(occurred_at_epoch_ms) FROM expenses WHERE deleted = 0 AND status = 'CONFIRMED'")
    fun observeEarliestConfirmedEpochMs(): Flow<Long?>

    @Query(
        """
        SELECT * FROM expenses
        WHERE deleted = 0 AND status = 'IGNORED'
        ORDER BY occurred_at_epoch_ms DESC
        """
    )
    fun observeIgnoredDrafts(): Flow<List<LocalExpenseEntity>>

    @Query("SELECT COUNT(*) FROM expenses WHERE sync_state != 'SYNCED'")
    fun observePendingOutboxCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM expenses WHERE sync_state != 'SYNCED'")
    suspend fun getPendingOutboxCount(): Int

    @Query("SELECT COUNT(*) FROM expenses WHERE sync_error IS NOT NULL")
    fun observeSyncErrorCount(): Flow<Int>

    @Query("SELECT * FROM expenses WHERE sync_error IS NOT NULL ORDER BY updated_at_epoch_ms DESC")
    fun observeSyncErrorExpenses(): Flow<List<LocalExpenseEntity>>

    @Query("UPDATE expenses SET sync_error = NULL WHERE sync_error IS NOT NULL")
    suspend fun clearSyncErrors()

    @Query("SELECT * FROM expenses WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): LocalExpenseEntity?

    @Query("SELECT * FROM expenses WHERE sms_fingerprint = :fingerprint LIMIT 1")
    suspend fun getByFingerprint(fingerprint: String): LocalExpenseEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM expenses WHERE sms_fingerprint = :fingerprint)")
    suspend fun existsByFingerprint(fingerprint: String): Boolean

    @Query("SELECT * FROM expenses WHERE sync_state = :syncState ORDER BY updated_at_epoch_ms ASC, id ASC LIMIT :limit")
    suspend fun getBySyncState(syncState: String, limit: Int): List<LocalExpenseEntity>

    @Query(
        """
        SELECT * FROM expenses
        WHERE sync_state = :syncState
          AND (
            updated_at_epoch_ms > :afterUpdatedAtMs
            OR (updated_at_epoch_ms = :afterUpdatedAtMs AND id > :afterId)
          )
        ORDER BY updated_at_epoch_ms ASC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getBySyncStateAfter(
        syncState: String,
        afterUpdatedAtMs: Long,
        afterId: String,
        limit: Int
    ): List<LocalExpenseEntity>

    @Query(
        """
        UPDATE expenses
        SET status = 'CONFIRMED',
            updated_at_epoch_ms = :nowMs,
            sync_state = CASE WHEN sync_state = 'PENDING_CREATE' THEN 'PENDING_CREATE' ELSE 'PENDING_UPDATE' END,
            sync_error = NULL
        WHERE deleted = 0
          AND status = 'DRAFT'
          AND parse_confidence = 'HIGH'
        """
    )
    suspend fun confirmAllHighConfidenceDrafts(nowMs: Long): Int

    @Query(
        """
        SELECT * FROM expenses
        WHERE deleted = 0
          AND status = 'DRAFT'
          AND parse_confidence IN ('LOW', 'MEDIUM')
          AND raw_sms_sender IS NOT NULL
          AND raw_sms_body IS NOT NULL
        """
    )
    suspend fun getLowConfidenceDrafts(): List<LocalExpenseEntity>

    @Query(
        """
        SELECT * FROM expenses
        WHERE deleted = 0
          AND status = 'CONFIRMED'
          AND occurred_at_epoch_ms >= :startMs
          AND occurred_at_epoch_ms < :endMs
        ORDER BY occurred_at_epoch_ms DESC
        """
    )
    suspend fun getConfirmedBetween(startMs: Long, endMs: Long): List<LocalExpenseEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: LocalExpenseEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<LocalExpenseEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalExpenseEntity)

    @Query("UPDATE expenses SET sync_state = 'SYNCED', sync_error = NULL WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)

    @Query("UPDATE expenses SET sync_state = 'SYNCED', sync_error = NULL WHERE id = :id AND updated_at_epoch_ms = :expectedUpdatedAtMs AND sync_state = :expectedSyncState")
    suspend fun markSyncedIfUnchanged(id: String, expectedUpdatedAtMs: Long, expectedSyncState: String): Int

    @Query("UPDATE expenses SET id = :serverId, sync_state = 'SYNCED', sync_error = NULL WHERE id = :clientId")
    suspend fun updateIdAndMarkSynced(clientId: String, serverId: String)

    @Query("UPDATE expenses SET id = :serverId WHERE id = :clientId")
    suspend fun updateId(clientId: String, serverId: String)

    @Query("DELETE FROM expenses WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE expenses SET category_id = 'cat_other', sync_state = CASE WHEN sync_state = 'PENDING_CREATE' THEN 'PENDING_CREATE' ELSE 'PENDING_UPDATE' END, sync_error = NULL, updated_at_epoch_ms = :nowMs WHERE category_id = :categoryId AND deleted = 0 AND sync_state != 'PENDING_DELETE'")
    suspend fun reassignCategoryToOther(categoryId: String, nowMs: Long)

    @Query("DELETE FROM expenses")
    suspend fun deleteAll()
}
