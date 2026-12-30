package com.tracker.mvp.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object ExpenseSyncState {
    const val SYNCED = "SYNCED"
    const val PENDING_CREATE = "PENDING_CREATE"
    const val PENDING_UPDATE = "PENDING_UPDATE"
    const val PENDING_DELETE = "PENDING_DELETE"
}

object ExpenseDirection {
    const val DEBIT = "DEBIT"
    const val CREDIT = "CREDIT"
    const val TRANSFER = "TRANSFER"

    fun normalize(raw: String?): String {
        val trimmed = raw?.trim()
        return when {
            trimmed.equals(CREDIT, ignoreCase = true) -> CREDIT
            trimmed.equals(TRANSFER, ignoreCase = true) -> TRANSFER
            else -> DEBIT
        }
    }
}

@Entity(
    tableName = "expenses",
    indices = [
        Index(value = ["sms_fingerprint"], unique = true),
        Index(value = ["status", "occurred_at_epoch_ms"]),
        Index(value = ["sync_state"])
    ]
)
data class LocalExpenseEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "sms_fingerprint")
    val smsFingerprint: String?,
    val status: String,
    val source: String,
    @ColumnInfo(name = "amount_paise")
    val amountPaise: Long,
    val currency: String = "INR",
    val direction: String = "DEBIT",
    val merchant: String,
    @ColumnInfo(name = "payment_instrument")
    val paymentInstrument: String?,
    @ColumnInfo(name = "account_last4")
    val accountLast4: String?,
    @ColumnInfo(name = "category_id")
    val categoryId: String,
    @ColumnInfo(name = "occurred_at_epoch_ms")
    val occurredAtEpochMs: Long,
    @ColumnInfo(name = "parser_rule_key")
    val parserRuleKey: String?,
    @ColumnInfo(name = "parse_confidence")
    val parseConfidence: String = "HIGH",
    val notes: String? = null,
    val deleted: Boolean = false,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
    @ColumnInfo(name = "raw_sms_sender")
    val rawSmsSender: String? = null,
    @ColumnInfo(name = "raw_sms_body")
    val rawSmsBody: String? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = ExpenseSyncState.PENDING_CREATE,
    @ColumnInfo(name = "sync_error")
    val syncError: String? = null
)
