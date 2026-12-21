package com.tracker.mvp.domain.usecase

import com.tracker.mvp.data.local.dao.ExpenseDao
import com.tracker.mvp.data.local.dao.MerchantRuleDao
import com.tracker.mvp.data.local.dao.ParserRuleDao
import com.tracker.mvp.data.local.dao.UnparsedSmsDao
import com.tracker.mvp.data.local.entity.ExpenseSyncState
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import com.tracker.mvp.data.local.entity.UnparsedSmsStatus
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.remote.ApiService
import com.tracker.mvp.data.remote.dto.VerifyFailedRequestDto
import com.tracker.mvp.domain.usecase.IngestSmsBatchUseCase.Companion.toParserModel
import com.tracker.parser.SmsParserEngine
import com.tracker.parser.model.ParseResult
import com.tracker.parser.model.RawSms
import com.tracker.parser.model.RuleTier
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReprocessUnparsedWithNewRulesUseCase @Inject constructor(
    private val unparsedSmsDao: UnparsedSmsDao,
    private val parserRuleDao: ParserRuleDao,
    private val merchantRuleDao: MerchantRuleDao,
    private val expenseDao: ExpenseDao,
    private val parserEngine: SmsParserEngine,
    private val apiService: ApiService,
    private val syncPreferences: SyncPreferences
) {
    suspend operator fun invoke(): Int {
        val candidates = unparsedSmsDao.getPendingOrReported()
        val lowConfidenceDrafts = expenseDao.getLowConfidenceDrafts()
        if (candidates.isEmpty() && lowConfidenceDrafts.isEmpty()) return 0

        val activeEntities = parserRuleDao.getActiveRules()
        val rules = activeEntities.map { it.toParserModel() }
        val rulesBySourceReportId = activeEntities
            .filter { !it.sourceReportId.isNullOrBlank() }
            .associateBy { it.sourceReportId!! }
        val merchantRules = merchantRuleDao.getAll()
        val prefs = syncPreferences.snapshot()
        val localRulesVersion = prefs.localRulesVersion
        val includeCredits = prefs.trackCreditSmsEnabled
        var resolvedCount = 0

        for (item in candidates) {
            when (
                val result = parserEngine.parse(
                    RawSms(item.sender, item.rawBody, item.receivedAtEpochMs),
                    rules,
                    includeCredits = includeCredits
                )
            ) {
                is ParseResult.Parsed -> {
                    val now = System.currentTimeMillis()
                    val expenseId = UUID.randomUUID().toString()
                    val categoryId = IngestSmsBatchUseCase.resolveCategory(result.merchant, merchantRules)

                    val draft = LocalExpenseEntity(
                        id = expenseId,
                        smsFingerprint = item.smsFingerprint,
                        status = "DRAFT",
                        source = "SMS_BACKFILL",
                        amountPaise = result.amountPaise,
                        currency = "INR",
                        direction = result.direction.name,
                        merchant = result.merchant,
                        paymentInstrument = result.paymentInstrument,
                        accountLast4 = result.accountLast4,
                        categoryId = categoryId,
                        occurredAtEpochMs = item.receivedAtEpochMs,
                        parserRuleKey = result.ruleKey,
                        parseConfidence = result.confidence.name,
                        notes = null,
                        deleted = false,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now,
                        rawSmsSender = item.sender,
                        rawSmsBody = item.rawBody,
                        syncState = ExpenseSyncState.PENDING_CREATE,
                        syncError = null
                    )
                    val inserted = expenseDao.insertIgnore(draft)
                    if (inserted != -1L) {
                        unparsedSmsDao.updateStatus(item.id, UnparsedSmsStatus.RESOLVED_BY_RULE, expenseId)
                        resolvedCount++
                    } else {
                        val existing = expenseDao.getByFingerprint(item.smsFingerprint)
                        unparsedSmsDao.updateStatus(item.id, UnparsedSmsStatus.RESOLVED_BY_RULE, existing?.id)
                    }
                }
                is ParseResult.Unparsed -> {
                    val remoteReportId = item.remoteReportId
                    val reportedAtVersion = item.reportedAtRulesVersion
                    val targetedRule = remoteReportId?.let { rulesBySourceReportId[it] }
                    if (
                        item.status == UnparsedSmsStatus.REPORTED &&
                        remoteReportId != null &&
                        reportedAtVersion != null &&
                        reportedAtVersion > 0L &&
                        targetedRule != null &&
                        localRulesVersion > reportedAtVersion &&
                        (item.verifyFailedAtRulesVersion == null || item.verifyFailedAtRulesVersion < localRulesVersion)
                    ) {
                        val verifyRes = runCatching {
                            apiService.reportVerifyFailed(
                                reportId = remoteReportId,
                                request = VerifyFailedRequestDto(
                                    ruleKey = targetedRule.ruleKey,
                                    clientRulesVersion = localRulesVersion,
                                    failureReason = result.reason
                                )
                            )
                        }
                        if (verifyRes.isSuccess) {
                            unparsedSmsDao.markVerifyFailedAtVersion(item.id, localRulesVersion)
                        }
                    }
                }
                is ParseResult.Ignored -> {
                    unparsedSmsDao.updateStatus(item.id, UnparsedSmsStatus.DISMISSED, item.linkedExpenseId)
                }
            }
        }

        val higherTierRules = rules.filter { it.tier != RuleTier.GENERIC }
        if (higherTierRules.isNotEmpty()) {
            for (draft in lowConfidenceDrafts) {
                val sender = draft.rawSmsSender ?: continue
                val body = draft.rawSmsBody ?: continue
                val result = parserEngine.parse(
                    RawSms(sender, body, draft.occurredAtEpochMs),
                    higherTierRules,
                    includeCredits = includeCredits
                )
                if (result is ParseResult.Parsed) {
                    val isConfidenceUpgrade = draft.parseConfidence == "LOW" ||
                        (draft.parseConfidence == "MEDIUM" && result.confidence.name == "HIGH")
                    val isMerchantUpgrade = draft.merchant.equals("Unknown Merchant", ignoreCase = true) &&
                        !result.merchant.equals("Unknown Merchant", ignoreCase = true)
                    if (!isConfidenceUpgrade && !isMerchantUpgrade) {
                        continue
                    }
                    val now = System.currentTimeMillis()
                    val resolvedCategoryId = if (draft.categoryId == "cat_other") {
                        IngestSmsBatchUseCase.resolveCategory(result.merchant, merchantRules)
                    } else {
                        draft.categoryId
                    }
                    val nextSyncState = if (draft.syncState == ExpenseSyncState.PENDING_CREATE) {
                        ExpenseSyncState.PENDING_CREATE
                    } else {
                        ExpenseSyncState.PENDING_UPDATE
                    }
                    expenseDao.upsert(
                        draft.copy(
                            amountPaise = result.amountPaise,
                            direction = result.direction.name,
                            merchant = result.merchant,
                            paymentInstrument = result.paymentInstrument,
                            accountLast4 = result.accountLast4,
                            categoryId = resolvedCategoryId,
                            parserRuleKey = result.ruleKey,
                            parseConfidence = result.confidence.name,
                            updatedAtEpochMs = now,
                            syncState = nextSyncState,
                            syncError = null
                        )
                    )
                    resolvedCount++
                }
            }
        }
        return resolvedCount
    }
}
