package com.tracker.mvp.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "parser_rules")
data class LocalParserRuleEntity(
    @PrimaryKey
    @ColumnInfo(name = "rule_key")
    val ruleKey: String,
    @ColumnInfo(name = "bank_name")
    val bankName: String,
    val tier: String,
    @ColumnInfo(name = "sender_pattern")
    val senderPattern: String,
    @ColumnInfo(name = "body_pattern")
    val bodyPattern: String,
    @ColumnInfo(name = "direction_default")
    val directionDefault: String,
    @ColumnInfo(name = "instrument_type")
    val instrumentType: String,
    val priority: Int,
    val version: Long,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean,
    @ColumnInfo(name = "source_report_id")
    val sourceReportId: String? = null
)
