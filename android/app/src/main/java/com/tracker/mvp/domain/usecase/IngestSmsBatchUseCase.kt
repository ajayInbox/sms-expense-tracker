package com.tracker.mvp.domain.usecase

import com.tracker.mvp.data.local.DatabaseSeeder
import com.tracker.mvp.data.local.dao.ExpenseDao
import com.tracker.mvp.data.local.dao.MerchantRuleDao
import com.tracker.mvp.data.local.dao.ParserRuleDao
import com.tracker.mvp.data.local.dao.UnparsedSmsDao
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.local.entity.ExpenseSyncState
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import com.tracker.mvp.data.local.entity.LocalMerchantRuleEntity
import com.tracker.mvp.data.local.entity.LocalParserRuleEntity
import com.tracker.mvp.data.local.entity.LocalUnparsedSmsEntity
import com.tracker.mvp.data.local.entity.UnparsedSmsStatus
import com.tracker.parser.SmsFingerprinter
import com.tracker.parser.SmsMasker
import com.tracker.parser.SmsParserEngine
import com.tracker.parser.model.Direction
import com.tracker.parser.model.InstrumentType
import com.tracker.parser.model.ParseResult
import com.tracker.parser.model.ParserRule
import com.tracker.parser.model.RawSms
import com.tracker.parser.model.RuleTier
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class IngestBatchSummary(
    val scannedCount: Int,
    val draftsCreated: Int,
    val unparsedCreated: Int,
    val ignoredCount: Int,
    val createdDrafts: List<LocalExpenseEntity>
)

@Singleton
class IngestSmsBatchUseCase @Inject constructor(
    private val databaseSeeder: DatabaseSeeder,
    private val parserRuleDao: ParserRuleDao,
    private val merchantRuleDao: MerchantRuleDao,
    private val expenseDao: ExpenseDao,
    private val unparsedSmsDao: UnparsedSmsDao,
    private val parserEngine: SmsParserEngine,
    private val syncPreferences: SyncPreferences?
) {
    constructor(
        databaseSeeder: DatabaseSeeder,
        parserRuleDao: ParserRuleDao,
        merchantRuleDao: MerchantRuleDao,
        expenseDao: ExpenseDao,
        unparsedSmsDao: UnparsedSmsDao,
        parserEngine: SmsParserEngine
    ) : this(
        databaseSeeder = databaseSeeder,
        parserRuleDao = parserRuleDao,
        merchantRuleDao = merchantRuleDao,
        expenseDao = expenseDao,
        unparsedSmsDao = unparsedSmsDao,
        parserEngine = parserEngine,
        syncPreferences = null
    )
    suspend operator fun invoke(
        messages: List<RawSms>,
        source: String
    ): IngestBatchSummary {
        if (messages.isEmpty()) {
            return IngestBatchSummary(0, 0, 0, 0, emptyList())
        }

        databaseSeeder.ensureSeeded()
        val rules = parserRuleDao.getActiveRules().map { it.toParserModel() }
        val merchantRules = merchantRuleDao.getAll()
        val includeCredits = syncPreferences?.snapshot()?.trackCreditSmsEnabled ?: true

        var draftsCreated = 0
        var unparsedCreated = 0
        var ignoredCount = 0
        val createdDrafts = mutableListOf<LocalExpenseEntity>()

        for (sms in messages) {
            val fingerprint = SmsFingerprinter.fingerprint(sms.sender, sms.body, sms.receivedAtMillis)
            val candidateFingerprints = SmsFingerprinter.adjacentFingerprints(sms.sender, sms.body, sms.receivedAtMillis)
            if (candidateFingerprints.any { fp -> expenseDao.existsByFingerprint(fp) || unparsedSmsDao.existsByFingerprint(fp) }) {
                continue
            }

            when (val result = parserEngine.parse(sms, rules, includeCredits = includeCredits)) {
                is ParseResult.Ignored -> {
                    ignoredCount++
                }
                is ParseResult.Parsed -> {
                    val now = System.currentTimeMillis()
                    val categoryId = resolveCategory(result.merchant, merchantRules)
                    val entity = LocalExpenseEntity(
                        id = UUID.randomUUID().toString(),
                        smsFingerprint = fingerprint,
                        status = "DRAFT",
                        source = source,
                        amountPaise = result.amountPaise,
                        currency = "INR",
                        direction = result.direction.name,
                        merchant = result.merchant,
                        paymentInstrument = result.paymentInstrument,
                        accountLast4 = result.accountLast4,
                        categoryId = categoryId,
                        occurredAtEpochMs = sms.receivedAtMillis,
                        parserRuleKey = result.ruleKey,
                        parseConfidence = result.confidence.name,
                        notes = null,
                        deleted = false,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now,
                        rawSmsSender = sms.sender,
                        rawSmsBody = sms.body,
                        syncState = ExpenseSyncState.PENDING_CREATE,
                        syncError = null
                    )
                    val insertedRowId = expenseDao.insertIgnore(entity)
                    if (insertedRowId != -1L) {
                        draftsCreated++
                        createdDrafts.add(entity)
                    }
                }
                is ParseResult.Unparsed -> {
                    val now = System.currentTimeMillis()
                    val entity = LocalUnparsedSmsEntity(
                        id = UUID.randomUUID().toString(),
                        smsFingerprint = fingerprint,
                        sender = sms.sender,
                        rawBody = sms.body,
                        maskedBody = SmsMasker.mask(sms.body),
                        receivedAtEpochMs = sms.receivedAtMillis,
                        failureReason = result.reason,
                        status = UnparsedSmsStatus.PENDING,
                        linkedExpenseId = null,
                        createdAtEpochMs = now
                    )
                    val insertedRowId = unparsedSmsDao.insertIgnore(entity)
                    if (insertedRowId != -1L) {
                        unparsedCreated++
                    }
                }
            }
        }

        return IngestBatchSummary(
            scannedCount = messages.size,
            draftsCreated = draftsCreated,
            unparsedCreated = unparsedCreated,
            ignoredCount = ignoredCount,
            createdDrafts = createdDrafts
        )
    }

    companion object {
        fun resolveCategory(merchant: String, rules: List<LocalMerchantRuleEntity>): String {
            val lower = merchant.lowercase(Locale.ROOT)
            return rules.firstOrNull { rule ->
                val kw = rule.keyword.trim().lowercase(Locale.ROOT)
                if (kw.isEmpty()) return@firstOrNull false
                Regex("(?<![a-z0-9])${Regex.escape(kw)}(?![a-z0-9])").containsMatchIn(lower)
            }?.categoryId ?: "cat_other"
        }

        fun LocalParserRuleEntity.toParserModel(): ParserRule = ParserRule(
            ruleKey = ruleKey,
            bankName = bankName,
            tier = RuleTier.valueOf(tier),
            senderPattern = senderPattern,
            bodyPattern = bodyPattern,
            directionDefault = Direction.valueOf(directionDefault),
            instrumentType = InstrumentType.valueOf(instrumentType),
            priority = priority,
            version = version,
            isActive = isActive
        )
    }
}
