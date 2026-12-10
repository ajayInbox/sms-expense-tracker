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

    @Query(
        """
        SELECT * FROM unparsed_sms
        WHERE status = 'DISMISSED'
        ORDER BY received_at_epoch_ms DESC
        """
    )
    fun observeDismissed(): Flow<List<LocalUnparsedSmsEntity>>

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

    @Query(
        """
        UPDATE unparsed_sms
        SET status = :status,
            linked_expense_id = :linkedExpenseId,
            remote_report_id = :remoteReportId,
            reported_at_rules_version = :reportedAtRulesVersion
        WHERE id = :id
        """
    )
    suspend fun markReported(
        id: String,
        status: String,
        linkedExpenseId: String?,
        remoteReportId: String,
        reportedAtRulesVersion: Long
    )

    @Query("UPDATE unparsed_sms SET verify_failed_at_rules_version = :rulesVersion WHERE id = :id")
    suspend fun markVerifyFailedAtVersion(id: String, rulesVersion: Long)

    @Query("UPDATE unparsed_sms SET linked_expense_id = :newExpenseId WHERE linked_expense_id = :oldExpenseId")
    suspend fun relinkExpenseId(oldExpenseId: String, newExpenseId: String)

    @Query("DELETE FROM unparsed_sms WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM unparsed_sms")
    suspend fun deleteAll()
}
