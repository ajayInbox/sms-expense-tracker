package com.tracker.mvp.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.tracker.mvp.data.local.entity.LocalUnparsedSmsEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UnparsedSmsDao {
    @Query(
        """
        SELECT * FROM unparsed_sms
        WHERE status IN ('PENDING', 'REPORTED')
        ORDER BY received_at_epoch_ms DESC
        """
    )
    fun observePendingOrReported(): Flow<List<LocalUnparsedSmsEntity>>

    @Query("SELECT COUNT(*) FROM unparsed_sms WHERE status IN ('PENDING', 'REPORTED')")
    fun observePendingOrReportedCount(): Flow<Int>

    @Query("SELECT * FROM unparsed_sms WHERE status IN ('PENDING', 'REPORTED') ORDER BY received_at_epoch_ms DESC")
    suspend fun getPendingOrReported(): List<LocalUnparsedSmsEntity>

    @Query("SELECT * FROM unparsed_sms WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): LocalUnparsedSmsEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM unparsed_sms WHERE sms_fingerprint = :fingerprint)")
    suspend fun existsByFingerprint(fingerprint: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: LocalUnparsedSmsEntity): Long

    @Query("UPDATE unparsed_sms SET status = :status, linked_expense_id = :linkedExpenseId WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, linkedExpenseId: String? = null)

    @Query("DELETE FROM unparsed_sms")
    suspend fun deleteAll()
}
