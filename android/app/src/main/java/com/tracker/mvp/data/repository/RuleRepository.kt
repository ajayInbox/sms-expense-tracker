package com.tracker.mvp.data.repository

import com.tracker.mvp.data.local.DatabaseSeeder
import com.tracker.mvp.data.local.dao.ParserRuleDao
import com.tracker.mvp.data.local.entity.LocalParserRuleEntity
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.remote.ApiService
import com.tracker.mvp.domain.usecase.ReprocessUnparsedWithNewRulesUseCase
import com.tracker.parser.SmsParserEngine
import com.tracker.parser.model.Direction
import com.tracker.parser.model.InstrumentType
import com.tracker.parser.model.ParserRule
import com.tracker.parser.model.RuleTier
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

data class RuleSyncOutcome(
    val syncedRulesCount: Int,
    val resolvedUnparsedCount: Int,
    val latestVersion: Long
)

@Singleton
class RuleRepository @Inject constructor(
    private val apiService: ApiService,
    private val parserRuleDao: ParserRuleDao,
    private val syncPreferences: SyncPreferences,
    private val databaseSeeder: DatabaseSeeder,
    private val reprocessUnparsedUseCase: ReprocessUnparsedWithNewRulesUseCase
) {
    fun observeActiveRules(): Flow<List<LocalParserRuleEntity>> = parserRuleDao.observeActiveRules()

    suspend fun syncRulesAndReprocess(): RuleSyncOutcome {
        databaseSeeder.ensureSeeded()
        val sinceVersion = syncPreferences.snapshot().localRulesVersion
        val response = apiService.getRules(sinceVersion)

        val validEntities = mutableListOf<LocalParserRuleEntity>()
        var minSkippedVersion: Long? = null
        for (dto in response.rules) {
            val model = runCatching {
                ParserRule(
                    ruleKey = dto.ruleKey,
                    bankName = dto.bankName,
                    tier = RuleTier.valueOf(dto.tier),
                    senderPattern = dto.senderPattern,
                    bodyPattern = dto.bodyPattern,
                    directionDefault = Direction.valueOf(dto.directionDefault),
                    instrumentType = InstrumentType.valueOf(dto.instrumentType),
                    priority = dto.priority,
                    version = dto.version,
                    isActive = dto.isActive
                )
            }.getOrNull()

            if (model == null || !SmsParserEngine.isValidRe2Rule(model)) {
                minSkippedVersion = minSkippedVersion?.let { minOf(it, dto.version) } ?: dto.version
                continue
            }

            validEntities.add(
                LocalParserRuleEntity(
                    ruleKey = dto.ruleKey,
                    bankName = dto.bankName,
                    tier = dto.tier,
                    senderPattern = dto.senderPattern,
                    bodyPattern = dto.bodyPattern,
                    directionDefault = dto.directionDefault,
                    instrumentType = dto.instrumentType,
                    priority = dto.priority,
                    version = dto.version,
                    isActive = dto.isActive,
                    sourceReportId = dto.sourceReportId
                )
            )
        }

        if (validEntities.isNotEmpty()) {
            parserRuleDao.upsertAll(validEntities)
        }

        val effectiveVersion = if (minSkippedVersion != null) {
            maxOf(sinceVersion, minSkippedVersion - 1L)
        } else {
            maxOf(sinceVersion, response.latestVersion)
        }
        syncPreferences.setLocalRulesVersion(effectiveVersion)

        val resolvedCount = if (validEntities.isNotEmpty() || effectiveVersion > sinceVersion) {
            reprocessUnparsedUseCase()
        } else {
            0
        }

        return RuleSyncOutcome(
            syncedRulesCount = validEntities.size,
            resolvedUnparsedCount = resolvedCount,
            latestVersion = effectiveVersion
        )
    }
}
