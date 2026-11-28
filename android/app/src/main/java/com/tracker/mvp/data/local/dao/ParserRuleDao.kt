package com.tracker.mvp.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.tracker.mvp.data.local.entity.LocalParserRuleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ParserRuleDao {
    @Query("SELECT * FROM parser_rules WHERE is_active = 1 ORDER BY priority ASC")
    fun observeActiveRules(): Flow<List<LocalParserRuleEntity>>

    @Query("SELECT * FROM parser_rules WHERE is_active = 1 ORDER BY priority ASC")
    suspend fun getActiveRules(): List<LocalParserRuleEntity>

    @Query("SELECT COUNT(*) FROM parser_rules")
    suspend fun count(): Int

    @Query("SELECT COALESCE(MAX(version), 0) FROM parser_rules")
    suspend fun maxVersion(): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rules: List<LocalParserRuleEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(rules: List<LocalParserRuleEntity>)
}
