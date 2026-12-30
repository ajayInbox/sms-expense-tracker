package com.tracker.mvp.data.repository

import androidx.room.withTransaction
import com.tracker.mvp.data.local.AppDatabase
import com.tracker.mvp.data.local.dao.ExpenseDao
import com.tracker.mvp.data.local.dao.MerchantRuleDao
import com.tracker.mvp.data.local.dao.UnparsedSmsDao
import com.tracker.mvp.data.local.entity.ExpenseDirection
import com.tracker.mvp.data.local.entity.ExpenseSyncState
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import com.tracker.mvp.data.local.entity.LocalMerchantRuleEntity
import com.tracker.mvp.data.local.entity.MerchantRuleSyncState
import com.tracker.mvp.data.local.entity.LocalUnparsedSmsEntity
import com.tracker.mvp.data.local.entity.UnparsedSmsStatus
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.local.prefs.TokenStorage
import com.tracker.mvp.data.remote.ApiService
import com.tracker.mvp.data.remote.dto.ExpenseBatchItemDto
import com.tracker.mvp.data.remote.dto.ExpenseBatchRequestDto
import com.tracker.mvp.data.remote.dto.ExpenseDto
import com.tracker.mvp.data.remote.dto.PatchExpenseRequestDto
import com.tracker.mvp.data.remote.dto.SubmitUnparsedReportRequestDto
import com.tracker.parser.SmsMasker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import retrofit2.HttpException
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ExpenseRepository @Inject constructor(
    private val apiService: ApiService,
    private val expenseDao: ExpenseDao,
    private val unparsedSmsDao: UnparsedSmsDao,
    private val merchantRuleDao: MerchantRuleDao,
    private val categoryRepository: CategoryRepository,
    private val syncPreferences: SyncPreferences,
    private val database: AppDatabase,
    private val tokenStorage: TokenStorage
) {
    fun observeConfirmedForMonth(month: YearMonth, zoneId: ZoneId = ZoneId.systemDefault()): Flow<List<LocalExpenseEntity>> {
        val startMs = month.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMs = month.plusMonths(1).atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        return expenseDao.observeConfirmedBetween(startMs, endMs)
    }

    fun observeConfirmedForMonths(
        startMonth: YearMonth,
        endMonthInclusive: YearMonth,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Flow<List<LocalExpenseEntity>> {
        val startMs = startMonth.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMs = endMonthInclusive.plusMonths(1).atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        return expenseDao.observeConfirmedBetween(startMs, endMs)
    }

    fun observeDrafts(): Flow<List<LocalExpenseEntity>> = expenseDao.observeDrafts()

    fun observeIgnoredDrafts(): Flow<List<LocalExpenseEntity>> = expenseDao.observeIgnoredDrafts()

    fun observeDraftCount(): Flow<Int> = expenseDao.observeDraftCount()

    fun observeActiveCountsByCategory(): Flow<Map<String, Int>> =
        expenseDao.observeActiveCountsByCategory()
            .map { rows -> rows.associate { it.categoryId to it.activeCount } }

    fun observeEarliestConfirmedEpochMs(): Flow<Long?> = expenseDao.observeEarliestConfirmedEpochMs()

    fun observePendingOutboxCount(): Flow<Int> = expenseDao.observePendingOutboxCount()

    fun observeSyncErrorCount(): Flow<Int> = expenseDao.observeSyncErrorCount()

    fun observeSyncErrorExpenses(): Flow<List<LocalExpenseEntity>> = expenseDao.observeSyncErrorExpenses()

    suspend fun clearSyncErrors() {
        expenseDao.clearSyncErrors()
    }

    fun observePendingUnparsed(): Flow<List<LocalUnparsedSmsEntity>> = unparsedSmsDao.observePendingOrReported()

    fun observeDismissedUnparsed(): Flow<List<LocalUnparsedSmsEntity>> = unparsedSmsDao.observeDismissed()

    fun observePendingUnparsedCount(): Flow<Int> = unparsedSmsDao.observePendingOrReportedCount()

    suspend fun getExpenseById(id: String): LocalExpenseEntity? = expenseDao.getById(id)

    suspend fun getUnparsedById(id: String): LocalUnparsedSmsEntity? = unparsedSmsDao.getById(id)

    suspend fun updateDraftStatus(expenseId: String, newStatus: String) {
        val current = expenseDao.getById(expenseId) ?: return
        val nextSyncState = if (current.syncState == ExpenseSyncState.PENDING_CREATE) {
            ExpenseSyncState.PENDING_CREATE
        } else {
            ExpenseSyncState.PENDING_UPDATE
        }
        expenseDao.upsert(
            current.copy(
                status = newStatus,
                updatedAtEpochMs = System.currentTimeMillis(),
                syncState = nextSyncState,
                syncError = null
            )
        )
    }

    suspend fun confirmAllHighConfidenceDrafts(): Int {
        return expenseDao.confirmAllHighConfidenceDrafts(System.currentTimeMillis())
    }

    suspend fun saveOrUpdateExpense(
        existingId: String?,
        amountPaise: Long,
        merchant: String,
        categoryId: String,
        occurredAtEpochMs: Long,
        paymentInstrument: String?,
        notes: String?,
        status: String,
        rememberMerchantCategory: Boolean,
        linkedUnparsedId: String? = null,
        direction: String = "DEBIT"
    ): LocalExpenseEntity {
        val now = System.currentTimeMillis()
        val existing = existingId?.let { expenseDao.getById(it) }
        val normalizedDirection = ExpenseDirection.normalize(direction)
        val entity = if (existing != null) {
            val nextSync = if (existing.syncState == ExpenseSyncState.PENDING_CREATE) {
                ExpenseSyncState.PENDING_CREATE
            } else {
                ExpenseSyncState.PENDING_UPDATE
            }
            existing.copy(
                amountPaise = amountPaise,
                direction = normalizedDirection,
                merchant = merchant.trim(),
                categoryId = categoryId,
                occurredAtEpochMs = occurredAtEpochMs,
                paymentInstrument = paymentInstrument?.takeIf { it.isNotBlank() },
                notes = notes?.takeIf { it.isNotBlank() },
                status = status,
                updatedAtEpochMs = now,
                syncState = nextSync,
                syncError = null
            )
        } else {
            LocalExpenseEntity(
                id = UUID.randomUUID().toString(),
                smsFingerprint = null,
                status = status,
                source = "MANUAL",
                amountPaise = amountPaise,
                currency = "INR",
                direction = normalizedDirection,
                merchant = merchant.trim(),
                paymentInstrument = paymentInstrument?.takeIf { it.isNotBlank() },
                accountLast4 = null,
                categoryId = categoryId,
                occurredAtEpochMs = occurredAtEpochMs,
                parserRuleKey = null,
                parseConfidence = "HIGH",
                notes = notes?.takeIf { it.isNotBlank() },
                deleted = false,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
                rawSmsSender = null,
                rawSmsBody = null,
                syncState = ExpenseSyncState.PENDING_CREATE,
                syncError = null
            )
        }

        expenseDao.upsert(entity)

        if (linkedUnparsedId != null) {
            unparsedSmsDao.updateStatus(linkedUnparsedId, UnparsedSmsStatus.LOGGED_MANUALLY, entity.id)
        }

        if (rememberMerchantCategory) {
            val keyword = entity.merchant.trim().lowercase(Locale.ROOT)
            if (keyword.isNotEmpty() && keyword != "unknown merchant") {
                merchantRuleDao.deleteUserOverrideByKeyword(keyword)
                merchantRuleDao.upsert(
                    LocalMerchantRuleEntity(
                        id = "user_$keyword",
                        keyword = keyword,
                        categoryId = categoryId,
                        priority = 10,
                        isUserOverride = true,
                        updatedAtEpochMs = now,
                        syncState = MerchantRuleSyncState.PENDING_UPSERT
                    )
                )
            }
        }

        return entity
    }

    suspend fun softDeleteExpense(expenseId: String) {
        val existing = expenseDao.getById(expenseId) ?: return
        val nextSync = if (existing.syncState == ExpenseSyncState.PENDING_CREATE) {
            // Never existed on server; mark deleted & synced locally
            ExpenseSyncState.SYNCED
        } else {
            ExpenseSyncState.PENDING_DELETE
        }
        expenseDao.upsert(
            existing.copy(
                deleted = true,
                updatedAtEpochMs = System.currentTimeMillis(),
                syncState = nextSync,
                syncError = null
            )
        )
    }

    suspend fun restoreDeletedExpense(expenseId: String) {
        val existing = expenseDao.getById(expenseId) ?: return
        if (!existing.deleted) return
        expenseDao.upsert(
            existing.copy(
                deleted = false,
                updatedAtEpochMs = System.currentTimeMillis(),
                syncState = ExpenseSyncState.PENDING_UPDATE,
                syncError = null
            )
        )
    }

    suspend fun dismissUnparsed(unparsedId: String) {
        unparsedSmsDao.updateStatus(unparsedId, UnparsedSmsStatus.DISMISSED, null)
    }

    suspend fun restoreUnparsed(unparsedId: String) {
        val item = unparsedSmsDao.getById(unparsedId) ?: return
        val restoredStatus = if (!item.remoteReportId.isNullOrBlank()) {
            UnparsedSmsStatus.REPORTED
        } else {
            UnparsedSmsStatus.PENDING
        }
        unparsedSmsDao.updateStatus(unparsedId, restoredStatus, item.linkedExpenseId)
    }

    suspend fun deleteUnparsed(unparsedId: String) {
        unparsedSmsDao.deleteById(unparsedId)
    }

    suspend fun reportUnparsedFormat(unparsedId: String, maskedBody: String): Result<Unit> {
        val item = unparsedSmsDao.getById(unparsedId)
            ?: return Result.failure(IllegalStateException("Unparsed SMS not found"))
        val rulesVersion = syncPreferences.snapshot().localRulesVersion
        return runCatching {
            val response = apiService.submitUnparsedReport(
                SubmitUnparsedReportRequestDto(
                    senderHeader = item.sender,
                    maskedBody = SmsMasker.mask(maskedBody.trim()),
                    failureReason = item.failureReason,
                    clientRulesVersion = rulesVersion
                )
            )
            unparsedSmsDao.markReported(
                id = unparsedId,
                status = UnparsedSmsStatus.REPORTED,
                linkedExpenseId = item.linkedExpenseId,
                remoteReportId = response.reportId,
                reportedAtRulesVersion = rulesVersion
            )
        }
    }

    suspend fun reportLowConfidenceDraftFormat(expenseId: String, maskedBody: String): Result<Unit> {
        val draft = expenseDao.getById(expenseId)
            ?: return Result.failure(IllegalStateException("Draft expense not found"))
        val sender = draft.rawSmsSender?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("Draft SMS sender is unavailable"))
        val rulesVersion = syncPreferences.snapshot().localRulesVersion
        return runCatching {
            apiService.submitUnparsedReport(
                SubmitUnparsedReportRequestDto(
                    senderHeader = sender,
                    maskedBody = SmsMasker.mask(maskedBody.trim()),
                    failureReason = "LOW_CONFIDENCE_GENERIC",
                    clientRulesVersion = rulesVersion
                )
            )
        }
    }

    suspend fun syncOutboxAndPull(expectedUserId: String? = null) {
        fun isSessionValid(): Boolean =
            expectedUserId == null || tokenStorage.getSession()?.userId == expectedUserId

        if (!isSessionValid()) return

        // 1. Push PENDING_CREATE in batches of 100 (rawSmsBody is NEVER included)
        var createAfterMs = -1L
        var createAfterId = ""
        while (true) {
            if (!isSessionValid()) return
            val creates = expenseDao.getBySyncStateAfter(ExpenseSyncState.PENDING_CREATE, createAfterMs, createAfterId, 100)
            if (creates.isEmpty()) break
            createAfterMs = creates.last().updatedAtEpochMs
            createAfterId = creates.last().id
            val createSnapshots = creates.associateBy { it.id }

            val batchItems = creates.map { e -> e.toBatchItemDto() }
            val resp = try {
                apiService.ingestExpenseBatch(ExpenseBatchRequestDto(batchItems))
            } catch (e: HttpException) {
                if (isNonRetryableClientError(e.code())) {
                    // Isolate offending item(s) so valid creates and pull sync are never deadlocked (#38)
                    val created = mutableListOf<String>()
                    val dups = mutableListOf<String>()
                    val dupMap = mutableMapOf<String, String>()
                    val errs = mutableListOf<com.tracker.mvp.data.remote.dto.BatchItemErrorDto>()
                    for ((index, singleItem) in batchItems.withIndex()) {
                        try {
                            val singleResp = apiService.ingestExpenseBatch(ExpenseBatchRequestDto(listOf(singleItem)))
                            created.addAll(singleResp.createdIds)
                            dups.addAll(singleResp.duplicateIds)
                            dupMap.putAll(singleResp.duplicateServerIds)
                            errs.addAll(singleResp.errors)
                        } catch (singleEx: HttpException) {
                            if (isNonRetryableClientError(singleEx.code())) {
                                errs.add(
                                    com.tracker.mvp.data.remote.dto.BatchItemErrorDto(
                                        id = creates[index].id,
                                        code = "HTTP_${singleEx.code()}",
                                        message = "Create rejected by server validation"
                                    )
                                )
                            } else {
                                throw singleEx
                            }
                        }
                    }
                    com.tracker.mvp.data.remote.dto.ExpenseBatchResponseDto(
                        createdIds = created,
                        duplicateIds = dups,
                        errors = errs,
                        duplicateServerIds = dupMap
                    )
                } else {
                    throw e
                }
            }
            if (!isSessionValid()) return
            val directSyncedIds = mutableListOf<String>()
            directSyncedIds.addAll(resp.createdIds)
            for (dupId in resp.duplicateIds) {
                val serverId = resp.duplicateServerIds[dupId]
                if (serverId != null && serverId != dupId) {
                    reconcileClientDuplicate(dupId, serverId)
                } else {
                    directSyncedIds.add(dupId)
                }
            }
            for (syncedId in directSyncedIds) {
                val snap = createSnapshots[syncedId]
                if (snap != null) {
                    expenseDao.markSyncedIfUnchanged(syncedId, snap.updatedAtEpochMs, snap.syncState)
                } else {
                    expenseDao.markSynced(listOf(syncedId))
                }
            }
            if (resp.errors.isNotEmpty()) {
                for (err in resp.errors) {
                    expenseDao.getById(err.id)?.let { bad ->
                        expenseDao.upsert(bad.copy(syncError = "${err.code}: ${err.message}"))
                    }
                }
            }
            if (creates.size < 100) break
        }

        // 2. Push PENDING_UPDATE (unbounded batches of 100 via keyset cursor)
        var updateAfterMs = -1L
        var updateAfterId = ""
        while (true) {
            if (!isSessionValid()) return
            val updates = expenseDao.getBySyncStateAfter(ExpenseSyncState.PENDING_UPDATE, updateAfterMs, updateAfterId, 100)
            if (updates.isEmpty()) break
            updateAfterMs = updates.last().updatedAtEpochMs
            updateAfterId = updates.last().id

            for (item in updates) {
                if (!isSessionValid()) return
                try {
                    apiService.patchExpense(
                        item.id,
                        PatchExpenseRequestDto(
                            status = item.status,
                            amountPaise = item.amountPaise,
                            direction = item.direction,
                            merchant = item.merchant,
                            paymentInstrument = item.paymentInstrument ?: "",
                            accountLast4 = item.accountLast4 ?: "",
                            categoryId = item.categoryId,
                            occurredAt = Instant.ofEpochMilli(item.occurredAtEpochMs).toString(),
                            notes = item.notes ?: "",
                            rememberMerchantCategory = hasUserOverrideFor(item.merchant, item.categoryId),
                            deleted = item.deleted
                        )
                    )
                    expenseDao.markSyncedIfUnchanged(item.id, item.updatedAtEpochMs, item.syncState)
                } catch (e: HttpException) {
                    if (e.code() == 404 && !item.deleted) {
                        val createResp = apiService.ingestExpenseBatch(ExpenseBatchRequestDto(listOf(item.toBatchItemDto())))
                        if (item.id in createResp.createdIds || item.id in createResp.duplicateIds) {
                            val dupServerId = createResp.duplicateServerIds[item.id]
                            if (dupServerId != null && dupServerId != item.id) {
                                reconcileClientDuplicate(item.id, dupServerId)
                            } else {
                                expenseDao.markSyncedIfUnchanged(item.id, item.updatedAtEpochMs, item.syncState)
                            }
                        } else if (createResp.errors.isNotEmpty()) {
                            val err = createResp.errors.first()
                            expenseDao.upsert(item.copy(syncError = "${err.code}: ${err.message}"))
                        }
                    } else if (isNonRetryableClientError(e.code())) {
                        expenseDao.upsert(item.copy(syncError = "HTTP_${e.code()}: Update rejected"))
                    } else {
                        throw e
                    }
                }
            }
            if (updates.size < 100) break
        }

        // 3. Push PENDING_DELETE (unbounded batches of 100 via keyset cursor)
        var deleteAfterMs = -1L
        var deleteAfterId = ""
        while (true) {
            if (!isSessionValid()) return
            val deletes = expenseDao.getBySyncStateAfter(ExpenseSyncState.PENDING_DELETE, deleteAfterMs, deleteAfterId, 100)
            if (deletes.isEmpty()) break
            deleteAfterMs = deletes.last().updatedAtEpochMs
            deleteAfterId = deletes.last().id

            for (item in deletes) {
                if (!isSessionValid()) return
                val response = apiService.deleteExpense(item.id)
                when {
                    response.isSuccessful || response.code() == 404 -> {
                        expenseDao.markSyncedIfUnchanged(item.id, item.updatedAtEpochMs, item.syncState)
                    }
                    isNonRetryableClientError(response.code()) -> {
                        expenseDao.upsert(item.copy(syncError = "HTTP_${response.code()}: Delete rejected"))
                    }
                    else -> {
                        throw HttpException(response)
                    }
                }
            }
            if (deletes.size < 100) break
        }

        if (!isSessionValid()) return

        // 4. Sync categories & merchant rules before pulling expenses (FK safety)
        categoryRepository.syncFromRemote()

        if (!isSessionValid()) return

        // 5. Incremental keyset pull from backend
        val prefsSnapshot = syncPreferences.snapshot()
        var nextUpdatedSince: String? = prefsSnapshot.lastExpensePullIso ?: Instant.EPOCH.toString()
        var nextAfterId: String? = prefsSnapshot.lastExpensePullAfterId
        var cursorAdvanced = false
        var fallbackServerTime: String? = null
        while (true) {
            if (!isSessionValid()) return
            val resp = apiService.listExpenses(
                updatedSince = nextUpdatedSince,
                afterId = nextAfterId,
                includeDeleted = true,
                size = 100
            )
            if (!isSessionValid()) return
            if (resp.items.isNotEmpty()) {
                database.withTransaction {
                    val merged = resp.items.mapNotNull { remote ->
                        val existing = expenseDao.getById(remote.id)
                        if (existing != null) {
                            if (existing.syncState != ExpenseSyncState.SYNCED) {
                                null // Keep unpushed local changes
                            } else {
                                remote.toLocalEntity(existing)
                            }
                        } else {
                            val fpMatch = remote.smsFingerprint
                                ?.takeIf { it.isNotBlank() }
                                ?.let { expenseDao.getByFingerprint(it) }
                            if (fpMatch != null) {
                                unparsedSmsDao.relinkExpenseId(fpMatch.id, remote.id)
                                if (fpMatch.syncState == ExpenseSyncState.PENDING_CREATE || fpMatch.syncState == ExpenseSyncState.SYNCED) {
                                    expenseDao.deleteById(fpMatch.id)
                                    remote.toLocalEntity(fpMatch)
                                } else {
                                    expenseDao.updateId(fpMatch.id, remote.id)
                                    null
                                }
                            } else {
                                remote.toLocalEntity(null)
                            }
                        }
                    }
                    if (merged.isNotEmpty()) {
                        expenseDao.upsertAll(merged)
                    }
                }
                val parsedCursor = parseKeysetCursor(resp.nextCursor)
                if (parsedCursor != null) {
                    nextUpdatedSince = parsedCursor.first
                    nextAfterId = parsedCursor.second
                } else {
                    val lastItem = resp.items.last()
                    nextUpdatedSince = lastItem.updatedAt
                    nextAfterId = lastItem.id
                }
                cursorAdvanced = true
            } else {
                fallbackServerTime = resp.serverTime
            }
            if (!resp.hasMore || resp.items.isEmpty()) break
        }
        if (!isSessionValid()) return
        if (cursorAdvanced) {
            syncPreferences.setLastExpensePullCursor(nextUpdatedSince, nextAfterId)
        } else if (prefsSnapshot.lastExpensePullIso == null && !fallbackServerTime.isNullOrBlank()) {
            syncPreferences.setLastExpensePullCursor(fallbackServerTime, null)
        }
    }

    private suspend fun LocalExpenseEntity.toBatchItemDto(): ExpenseBatchItemDto = ExpenseBatchItemDto(
        id = id,
        smsFingerprint = smsFingerprint,
        status = status,
        source = source,
        amountPaise = amountPaise,
        currency = currency,
        direction = direction,
        merchant = merchant,
        paymentInstrument = paymentInstrument,
        accountLast4 = accountLast4,
        categoryId = categoryId,
        occurredAt = Instant.ofEpochMilli(occurredAtEpochMs).toString(),
        parserRuleKey = parserRuleKey,
        parseConfidence = parseConfidence,
        notes = notes,
        rememberMerchantCategory = hasUserOverrideFor(merchant, categoryId)
    )

    private fun isNonRetryableClientError(statusCode: Int): Boolean {
        return statusCode in 400..499 && statusCode != 401 && statusCode != 408 && statusCode != 429
    }

    private fun parseKeysetCursor(cursor: String?): Pair<String, String>? {
        if (cursor.isNullOrBlank()) return null
        val sep = cursor.indexOf('|')
        if (sep <= 0 || sep >= cursor.length - 1) return null
        return cursor.substring(0, sep) to cursor.substring(sep + 1)
    }

    private suspend fun reconcileClientDuplicate(clientId: String, serverId: String) {
        val local = expenseDao.getById(clientId) ?: return
        val existingServer = expenseDao.getById(serverId)
        if (existingServer != null) {
            if (existingServer.rawSmsBody == null && local.rawSmsBody != null) {
                expenseDao.upsert(
                    existingServer.copy(
                        rawSmsSender = existingServer.rawSmsSender ?: local.rawSmsSender,
                        rawSmsBody = local.rawSmsBody
                    )
                )
            }
            expenseDao.deleteById(clientId)
        } else {
            expenseDao.updateIdAndMarkSynced(clientId, serverId)
        }
        unparsedSmsDao.relinkExpenseId(clientId, serverId)
    }

    private suspend fun hasUserOverrideFor(merchant: String, categoryId: String): Boolean {
        val kw = merchant.trim().lowercase(Locale.ROOT)
        return merchantRuleDao.getAll().any {
            it.isUserOverride && it.keyword.equals(kw, ignoreCase = true) && it.categoryId == categoryId
        }
    }

    private fun ExpenseDto.toLocalEntity(existing: LocalExpenseEntity?): LocalExpenseEntity {
        return LocalExpenseEntity(
            id = id,
            smsFingerprint = smsFingerprint,
            status = status,
            source = source,
            amountPaise = amountPaise,
            currency = currency,
            direction = ExpenseDirection.normalize(direction),
            merchant = merchant,
            paymentInstrument = paymentInstrument,
            accountLast4 = accountLast4,
            categoryId = categoryId,
            occurredAtEpochMs = Instant.parse(occurredAt).toEpochMilli(),
            parserRuleKey = parserRuleKey,
            parseConfidence = parseConfidence,
            notes = notes,
            deleted = deleted,
            createdAtEpochMs = Instant.parse(createdAt).toEpochMilli(),
            updatedAtEpochMs = Instant.parse(updatedAt).toEpochMilli(),
            rawSmsSender = existing?.rawSmsSender,
            rawSmsBody = existing?.rawSmsBody,
            syncState = ExpenseSyncState.SYNCED,
            syncError = null
        )
    }
}
