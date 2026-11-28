package com.tracker.mvp.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "merchant_category_rules",
    indices = [Index(value = ["keyword"])]
)
data class LocalMerchantRuleEntity(
    @PrimaryKey
    val id: String,
    val keyword: String,
    @ColumnInfo(name = "category_id")
    val categoryId: String,
    val priority: Int,
    @ColumnInfo(name = "is_user_override")
    val isUserOverride: Boolean,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long
)
