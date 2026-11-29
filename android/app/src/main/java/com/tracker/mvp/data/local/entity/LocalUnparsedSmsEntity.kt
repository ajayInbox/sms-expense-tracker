package com.tracker.mvp.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object UnparsedSmsStatus {
    const val PENDING = "PENDING"
    const val REPORTED = "REPORTED"
    const val LOGGED_MANUALLY = "LOGGED_MANUALLY"
    const val RESOLVED_BY_RULE = "RESOLVED_BY_RULE"
    const val DISMISSED = "DISMISSED"
}

@Entity(
    tableName = "unparsed_sms",
    indices = [
        Index(value = ["sms_fingerprint"], unique = true),
        Index(value = ["status"])
    ]
)
data class LocalUnparsedSmsEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "sms_fingerprint")
    val smsFingerprint: String,
    val sender: String,
    @ColumnInfo(name = "raw_body")
    val rawBody: String,
    @ColumnInfo(name = "masked_body")
    val maskedBody: String,
    @ColumnInfo(name = "received_at_epoch_ms")
    val receivedAtEpochMs: Long,
    @ColumnInfo(name = "failure_reason")
    val failureReason: String,
    val status: String = UnparsedSmsStatus.PENDING,
    @ColumnInfo(name = "linked_expense_id")
    val linkedExpenseId: String? = null,
    @ColumnInfo(name = "remote_report_id")
    val remoteReportId: String? = null,
    @ColumnInfo(name = "reported_at_rules_version")
    val reportedAtRulesVersion: Long? = null,
    @ColumnInfo(name = "verify_failed_at_rules_version")
    val verifyFailedAtRulesVersion: Long? = null,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long
)
