package com.tracker.mvp

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.google.common.truth.Truth.assertThat
import com.tracker.mvp.data.local.AppDatabase
import com.tracker.mvp.data.local.DatabaseSeeder
import com.tracker.mvp.data.local.entity.ExpenseSyncState
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import com.tracker.mvp.data.local.entity.LocalMerchantRuleEntity
import com.tracker.mvp.data.local.entity.LocalUnparsedSmsEntity
import com.tracker.mvp.data.local.entity.UnparsedSmsStatus
import com.tracker.mvp.data.local.prefs.SecretKeyProvider
import com.tracker.mvp.data.local.prefs.StoredSession
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.local.prefs.TokenStorage
import com.tracker.mvp.data.remote.ApiService
import com.tracker.mvp.data.remote.AuthInterceptor
import com.tracker.mvp.data.repository.AuthRepository
import com.tracker.mvp.data.repository.CategoryRepository
import com.tracker.mvp.data.repository.ExpenseRepository
import com.tracker.mvp.data.worker.LiveSmsWorker
import com.tracker.mvp.data.worker.WorkScheduler
import com.tracker.mvp.domain.usecase.ExportCsvUseCase
import com.tracker.mvp.domain.usecase.IngestSmsBatchUseCase
import com.tracker.mvp.presentation.navigation.AppShellViewModel
import com.tracker.mvp.presentation.navigation.Routes
import com.tracker.mvp.presentation.screens.home.ExpensesHomeViewModel
import com.tracker.mvp.presentation.screens.review.ReviewQueueViewModel
import com.tracker.mvp.presentation.screens.settings.SettingsViewModel
import com.tracker.parser.SmsParserEngine
import com.tracker.parser.model.RawSms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID
import javax.crypto.KeyGenerator

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OpenIssuesRegressionTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var server: MockWebServer
    private lateinit var json: Json
    private lateinit var tokenStorage: TokenStorage
    private lateinit var syncPreferences: SyncPreferences
    private lateinit var databaseSeeder: DatabaseSeeder
    private lateinit var parserEngine: SmsParserEngine
    private lateinit var ingestUseCase: IngestSmsBatchUseCase
    private lateinit var apiService: ApiService
    private lateinit var workScheduler: WorkScheduler
    private lateinit var categoryRepository: CategoryRepository
    private lateinit var expenseRepository: ExpenseRepository
    private lateinit var authRepository: AuthRepository
    private lateinit var ruleRepository: com.tracker.mvp.data.repository.RuleRepository
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setWorkerFactory(object : WorkerFactory() {
                    override fun createWorker(
                        appContext: Context,
                        workerClassName: String,
                        workerParameters: WorkerParameters
                    ): ListenableWorker? = null
                })
                .build()
        )
        workScheduler = WorkScheduler(context)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer()
        server.start()

        json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = true
        }
        val aesKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        tokenStorage = TokenStorage(context, SecretKeyProvider { aesKey })
        tokenStorage.saveSession(
            StoredSession("access-1", "refresh-1", "user-1", "alice@example.com", "Alice")
        )
        syncPreferences = SyncPreferences(context)
        databaseSeeder = DatabaseSeeder(
            context = context,
            categoryDao = db.categoryDao(),
            merchantRuleDao = db.merchantRuleDao(),
            parserRuleDao = db.parserRuleDao(),
            json = json
        )
        parserEngine = SmsParserEngine()
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(tokenStorage))
            .build()
        apiService = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(okHttp)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(ApiService::class.java)

        ingestUseCase = IngestSmsBatchUseCase(
            databaseSeeder = databaseSeeder,
            parserRuleDao = db.parserRuleDao(),
            merchantRuleDao = db.merchantRuleDao(),
            expenseDao = db.expenseDao(),
            unparsedSmsDao = db.unparsedSmsDao(),
            parserEngine = parserEngine,
            syncPreferences = syncPreferences
        )
        categoryRepository = CategoryRepository(
            apiService = apiService,
            categoryDao = db.categoryDao(),
            merchantRuleDao = db.merchantRuleDao(),
            expenseDao = db.expenseDao(),
            databaseSeeder = databaseSeeder,
            workScheduler = workScheduler,
            database = db
        )
        expenseRepository = ExpenseRepository(
            apiService = apiService,
            expenseDao = db.expenseDao(),
            unparsedSmsDao = db.unparsedSmsDao(),
            merchantRuleDao = db.merchantRuleDao(),
            categoryRepository = categoryRepository,
            syncPreferences = syncPreferences,
            database = db,
            tokenStorage = tokenStorage
        )
        ruleRepository = com.tracker.mvp.data.repository.RuleRepository(
            apiService = apiService,
            parserRuleDao = db.parserRuleDao(),
            syncPreferences = syncPreferences,
            databaseSeeder = databaseSeeder,
            reprocessUnparsedUseCase = com.tracker.mvp.domain.usecase.ReprocessUnparsedWithNewRulesUseCase(
                unparsedSmsDao = db.unparsedSmsDao(),
                parserRuleDao = db.parserRuleDao(),
                merchantRuleDao = db.merchantRuleDao(),
                expenseDao = db.expenseDao(),
                parserEngine = parserEngine,
                apiService = apiService,
                syncPreferences = syncPreferences
            )
        )
        authRepository = AuthRepository(
            apiService = apiService,
            tokenStorage = tokenStorage,
            syncPreferences = syncPreferences,
            expenseDao = db.expenseDao(),
            unparsedSmsDao = db.unparsedSmsDao(),
            categoryDao = db.categoryDao(),
            merchantRuleDao = db.merchantRuleDao(),
            databaseSeeder = databaseSeeder,
            workScheduler = workScheduler,
            json = json
        )
        runBlocking { databaseSeeder.ensureSeeded() }
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun appShellViewModelResolvesStartDestinationAsynchronouslyWithoutRunBlocking() = runBlocking {
        syncPreferences.setOnboardingCompleted(true)
        val loggedInVm = AppShellViewModel(authRepository, expenseRepository, syncPreferences)
        awaitCondition { loggedInVm.startDestination.value == Routes.MAIN }

        syncPreferences.setOnboardingCompleted(false)
        val onboardingVm = AppShellViewModel(authRepository, expenseRepository, syncPreferences)
        awaitCondition { onboardingVm.startDestination.value == Routes.ONBOARDING }

        tokenStorage.clear(emitExpired = false)
        val loggedOutVm = AppShellViewModel(authRepository, expenseRepository, syncPreferences)
        assertThat(loggedOutVm.startDestination.value).isEqualTo(Routes.SIGN_IN)
    }

    @Test
    fun activeCategoryCountsExcludeIgnoredAndDeletedRowsForDeleteConfirmation() = runBlocking {
        db.categoryDao().upsertAll(
            listOf(
                com.tracker.mvp.data.local.entity.LocalCategoryEntity(
                    id = "cat_coffee",
                    name = "Coffee",
                    iconKey = "coffee",
                    colorHex = "#8D6E63",
                    isSystem = false,
                    sortOrder = 100
                )
            )
        )
        db.expenseDao().upsertAll(
            listOf(
                makeExpense("e1", status = "CONFIRMED", categoryId = "cat_coffee"),
                makeExpense("e2", status = "DRAFT", categoryId = "cat_coffee"),
                makeExpense("e3", status = "IGNORED", categoryId = "cat_coffee"),
                makeExpense("e4", status = "CONFIRMED", categoryId = "cat_coffee", deleted = true)
            )
        )

        val settingsVm = SettingsViewModel(
            authRepository = authRepository,
            expenseRepository = expenseRepository,
            categoryRepository = categoryRepository,
            ruleRepository = ruleRepository,
            syncPreferences = syncPreferences,
            workScheduler = workScheduler,
            exportCsvUseCase = ExportCsvUseCase(db.expenseDao(), db.categoryDao())
        )
        val collectJob = launch { settingsVm.uiState.collect {} }

        awaitCondition { settingsVm.uiState.value.categoryTransactionCounts["cat_coffee"] == 2 }
        assertThat(settingsVm.uiState.value.categoryTransactionCounts["cat_coffee"]).isEqualTo(2)
        collectJob.cancel()
    }

    @Test
    fun creditTransactionsAreIngestedWhenEnabledAndExcludedFromSpendTotals() = runBlocking {
        syncPreferences.setTrackCreditSmsEnabled(true)
        val salarySms = RawSms(
            sender = "AD-HDFCBK",
            body = "INR 25,000.00 credited to HDFC Bank A/c XX4821 on 26-11-26 by Salary.",
            receivedAtMillis = System.currentTimeMillis()
        )
        val summary = ingestUseCase(listOf(salarySms), "SMS_LIVE")
        assertThat(summary.draftsCreated).isEqualTo(1)
        val creditDraft = summary.createdDrafts.single()
        assertThat(creditDraft.direction).isEqualTo("CREDIT")

        // Confirm the credit and also insert a debit in the current month
        expenseRepository.updateDraftStatus(creditDraft.id, "CONFIRMED")
        val nowMs = System.currentTimeMillis()
        db.expenseDao().upsert(
            makeExpense(
                id = "debit-1",
                status = "CONFIRMED",
                amountPaise = 40_000L,
                direction = "DEBIT",
                categoryId = "cat_food",
                occurredAtMs = nowMs
            )
        )

        val homeVm = ExpensesHomeViewModel(expenseRepository, categoryRepository, syncPreferences, workScheduler, context)
        val collectJob = launch { homeVm.uiState.collect {} }
        awaitCondition { homeVm.uiState.value.unfilteredMonthTotalPaise == 40_000L }

        assertThat(homeVm.uiState.value.unfilteredMonthTotalPaise).isEqualTo(40_000L)
        assertThat(homeVm.uiState.value.unfilteredMonthCreditsPaise).isEqualTo(2_500_000L)
        assertThat(homeVm.uiState.value.totalSpentPaise).isEqualTo(40_000L)
        assertThat(homeVm.uiState.value.totalCreditsPaise).isEqualTo(2_500_000L)
        assertThat(homeVm.uiState.value.categoryBreakdown.sumOf { it.amountPaise }).isEqualTo(40_000L)

        // When trackCreditSmsEnabled is disabled, credit SMS are ignored
        syncPreferences.setTrackCreditSmsEnabled(false)
        val refundSms = RawSms(
            sender = "AD-HDFCBK",
            body = "Refund of Rs.500.00 credited to HDFC Card XX7711 from Amazon.",
            receivedAtMillis = nowMs + 1000
        )
        val disabledSummary = ingestUseCase(listOf(refundSms), "SMS_LIVE")
        assertThat(disabledSummary.draftsCreated).isEqualTo(0)
        assertThat(disabledSummary.ignoredCount).isEqualTo(1)
        collectJob.cancel()
    }

    @Test
    fun softDeleteAndRestoreExpenseSyncsDeletedFalseAfterSync() = runBlocking {
        val expenseId = UUID.randomUUID().toString()
        db.expenseDao().upsert(
            makeExpense(
                id = expenseId,
                status = "CONFIRMED",
                syncState = ExpenseSyncState.SYNCED
            )
        )

        expenseRepository.softDeleteExpense(expenseId)
        assertThat(db.expenseDao().getById(expenseId)?.deleted).isTrue()
        assertThat(db.expenseDao().getById(expenseId)?.syncState).isEqualTo(ExpenseSyncState.PENDING_DELETE)

        // Simulate delete already synced to server
        db.expenseDao().markSynced(listOf(expenseId))

        // Restore via Undo after sync
        expenseRepository.restoreDeletedExpense(expenseId)
        val restored = db.expenseDao().getById(expenseId)!!
        assertThat(restored.deleted).isFalse()
        assertThat(restored.syncState).isEqualTo(ExpenseSyncState.PENDING_UPDATE)

        // Enqueue responses for syncOutboxAndPull: PATCH expense -> GET categories -> GET merchant-rules -> GET expenses
        server.enqueue(MockResponse().setResponseCode(200).setBody(expenseJson(expenseId, deleted = false)))
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"items":[],"serverTime":"2026-12-01T00:00:00Z","hasMore":false,"nextCursor":null}"""))

        expenseRepository.syncOutboxAndPull()

        val patchReq = server.takeRequest()
        assertThat(patchReq.method).isEqualTo("PATCH")
        assertThat(patchReq.body.readUtf8()).contains("\"deleted\":false")
        assertThat(db.expenseDao().getById(expenseId)?.syncState).isEqualTo(ExpenseSyncState.SYNCED)
    }

    @Test
    fun batchCreatePayloadDoesNotSerializeUnknownDeletedField() = runBlocking {
        val expenseId = UUID.randomUUID().toString()
        db.expenseDao().upsert(
            makeExpense(
                id = expenseId,
                status = "CONFIRMED",
                syncState = ExpenseSyncState.PENDING_CREATE
            )
        )

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"createdIds":["$expenseId"],"duplicateIds":[],"errors":[],"duplicateServerIds":{}}"""
            )
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"items":[],"serverTime":"2026-12-01T00:00:00Z","hasMore":false,"nextCursor":null}"""))

        expenseRepository.syncOutboxAndPull()

        val batchReq = server.takeRequest()
        assertThat(batchReq.method).isEqualTo("POST")
        assertThat(batchReq.path).isEqualTo("/api/v1/expenses/batch")
        assertThat(batchReq.body.readUtf8()).doesNotContain("\"deleted\"")
    }

    @Test
    fun dismissedUnparsedSmsCanBeRestoredAndDeleted() = runBlocking {
        val u1 = LocalUnparsedSmsEntity(
            id = "u-1",
            smsFingerprint = "fp-u-1",
            sender = "JD-KOTAKB",
            rawBody = "Money transferred Rs.750.00 via Kotak NetBanking",
            maskedBody = "Money transferred Rs.888.88 via Kotak NetBanking",
            receivedAtEpochMs = System.currentTimeMillis(),
            failureReason = "NO_MATCHING_RULE",
            status = UnparsedSmsStatus.PENDING,
            linkedExpenseId = null,
            createdAtEpochMs = System.currentTimeMillis()
        )
        val u2 = u1.copy(
            id = "u-2",
            smsFingerprint = "fp-u-2",
            remoteReportId = "rep-123"
        )
        db.unparsedSmsDao().insertIgnore(u1)
        db.unparsedSmsDao().insertIgnore(u2)

        val reviewVm = ReviewQueueViewModel(expenseRepository, categoryRepository, syncPreferences, workScheduler)
        val collectJob = launch { reviewVm.uiState.collect {} }

        expenseRepository.dismissUnparsed("u-1")
        expenseRepository.dismissUnparsed("u-2")
        awaitCondition { reviewVm.uiState.value.dismissedUnparsed.size == 2 }

        // Restore u-1 (returns to PENDING) and u-2 (returns to REPORTED because remoteReportId exists)
        reviewVm.restoreUnparsed("u-1")
        reviewVm.restoreUnparsed("u-2")
        awaitCondition { reviewVm.uiState.value.dismissedUnparsed.isEmpty() }

        assertThat(db.unparsedSmsDao().getById("u-1")?.status).isEqualTo(UnparsedSmsStatus.PENDING)
        assertThat(db.unparsedSmsDao().getById("u-2")?.status).isEqualTo(UnparsedSmsStatus.REPORTED)

        // Delete permanently
        reviewVm.deleteUnparsed("u-1")
        awaitCondition { reviewVm.uiState.value.unparsed.none { it.id == "u-1" } }
        assertThat(db.unparsedSmsDao().getById("u-1")).isNull()
        collectJob.cancel()
    }

    @Test
    fun olderMonthsBeyond12MonthsAppearInAvailableMonthsAndCustomRangeCsvExportWorks() = runBlocking {
        val zone = ZoneId.systemDefault()
        val oldDate = LocalDate.now(zone).minusMonths(18).withDayOfMonth(15)
        val oldMs = oldDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val recentDate = LocalDate.now(zone).withDayOfMonth(10)
        val recentMs = recentDate.atStartOfDay(zone).toInstant().toEpochMilli()

        db.expenseDao().upsertAll(
            listOf(
                makeExpense("old-1", status = "CONFIRMED", merchant = "OldCafe", occurredAtMs = oldMs),
                makeExpense("new-1", status = "CONFIRMED", merchant = "NewCafe", occurredAtMs = recentMs)
            )
        )

        val homeVm = ExpensesHomeViewModel(expenseRepository, categoryRepository, syncPreferences, workScheduler, context)
        val collectJob = launch { homeVm.uiState.collect {} }
        awaitCondition { homeVm.uiState.value.availableMonths.size >= 19 }
        assertThat(homeVm.uiState.value.availableMonths).contains(YearMonth.from(oldDate))

        val exportCsv = ExportCsvUseCase(db.expenseDao(), db.categoryDao())
        val rangeCsv = exportCsv(oldDate.minusDays(1), oldDate.plusDays(1), zone)
        assertThat(rangeCsv).contains("OldCafe")
        assertThat(rangeCsv).doesNotContain("NewCafe")
        collectJob.cancel()
    }

    @Test
    fun merchantRulesCrudAndLogoutAllEndpointWork() = runBlocking {
        val ruleUuid = UUID.randomUUID().toString()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"id":"$ruleUuid","keyword":"blue tokai","categoryId":"cat_food","priority":10,"isUserOverride":true,"updatedAt":"2026-12-01T00:00:00Z"}"""
            )
        )
        val saved = categoryRepository.saveUserMerchantRule("Blue Tokai", "cat_food").getOrThrow()
        assertThat(saved.id).isEqualTo(ruleUuid)
        assertThat(db.merchantRuleDao().getAll().any { it.id == ruleUuid && it.isUserOverride }).isTrue()

        // Default rule cannot be deleted
        val defaultRule = db.merchantRuleDao().getAll().first { !it.isUserOverride }
        val defaultDeleteResult = categoryRepository.deleteUserMerchantRule(defaultRule)
        assertThat(defaultDeleteResult.isFailure).isTrue()

        // User rule deletion hits DELETE /api/v1/merchant-rules/{id}
        server.enqueue(MockResponse().setResponseCode(204))
        categoryRepository.deleteUserMerchantRule(saved).getOrThrow()
        val delReq = server.takeRequest()
        assertThat(delReq.method).isEqualTo("POST")
        val delReq2 = server.takeRequest()
        assertThat(delReq2.method).isEqualTo("DELETE")
        assertThat(delReq2.path).isEqualTo("/api/v1/merchant-rules/$ruleUuid")
        assertThat(db.merchantRuleDao().getAll().none { it.id == ruleUuid }).isTrue()

        // Logout all devices hits POST /api/v1/auth/logout-all
        server.enqueue(MockResponse().setResponseCode(204))
        authRepository.logout(allDevices = true)
        val logoutAllReq = server.takeRequest()
        assertThat(logoutAllReq.method).isEqualTo("POST")
        assertThat(logoutAllReq.path).isEqualTo("/api/v1/auth/logout-all")
    }

    @Test
    fun liveSmsWorkerPostsNotificationWhenUnparsedSmsIsRecorded() = runBlocking {
        shadowOf(context as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNotifications = shadowOf(notificationManager)
        notificationManager.cancelAll()

        val worker = TestListenableWorkerBuilder<LiveSmsWorker>(context)
            .setInputData(
                workDataOf(
                    LiveSmsWorker.KEY_SENDER to "JD-KOTAKB-S",
                    LiveSmsWorker.KEY_BODY to "Money transferred Rs.750.00 via Kotak NetBanking Ref 999888777666",
                    LiveSmsWorker.KEY_TIMESTAMP_MS to System.currentTimeMillis()
                )
            )
            .setWorkerFactory(object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters
                ): ListenableWorker = LiveSmsWorker(
                    appContext = appContext,
                    params = workerParameters,
                    ingestSmsBatchUseCase = ingestUseCase,
                    workScheduler = workScheduler,
                    syncPreferences = syncPreferences,
                    tokenStorage = tokenStorage
                )
            })
            .build()

        val result = worker.doWork()
        assertThat(result).isEqualTo(ListenableWorker.Result.success())
        assertThat(db.unparsedSmsDao().getPendingOrReported()).hasSize(1)
        assertThat(shadowNotifications.allNotifications).hasSize(1)
        val extras = shadowNotifications.allNotifications.single().extras
        assertThat(extras.getString(android.app.Notification.EXTRA_TITLE))
            .contains("Unrecognized bank SMS from JD-KOTAKB-S")
    }

    private suspend fun awaitCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            kotlinx.coroutines.delay(25)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(predicate()).isTrue()
    }

    private fun makeExpense(
        id: String,
        status: String,
        amountPaise: Long = 25_000L,
        direction: String = "DEBIT",
        merchant: String = "Swiggy",
        categoryId: String = "cat_food",
        syncState: String = ExpenseSyncState.SYNCED,
        deleted: Boolean = false,
        occurredAtMs: Long = System.currentTimeMillis()
    ) = LocalExpenseEntity(
        id = id,
        smsFingerprint = "fp_$id",
        status = status,
        source = "SMS_LIVE",
        amountPaise = amountPaise,
        currency = "INR",
        direction = direction,
        merchant = merchant,
        paymentInstrument = "UPI",
        accountLast4 = null,
        categoryId = categoryId,
        occurredAtEpochMs = occurredAtMs,
        parserRuleKey = "hdfc_upi_debit_v1",
        parseConfidence = "HIGH",
        notes = null,
        deleted = deleted,
        createdAtEpochMs = occurredAtMs,
        updatedAtEpochMs = occurredAtMs,
        rawSmsSender = "JD-HDFCBK-S",
        rawSmsBody = null,
        syncState = syncState,
        syncError = null
    )

    private fun expenseJson(id: String, deleted: Boolean = false): String =
        """
        {
          "id":"$id",
          "smsFingerprint":"fp_$id",
          "status":"CONFIRMED",
          "source":"SMS_LIVE",
          "amountPaise":25000,
          "currency":"INR",
          "direction":"DEBIT",
          "merchant":"Swiggy",
          "paymentInstrument":"UPI",
          "accountLast4":null,
          "categoryId":"cat_food",
          "occurredAt":"2026-11-26T14:07:00Z",
          "parserRuleKey":"hdfc_upi_debit_v1",
          "parseConfidence":"HIGH",
          "notes":null,
          "deleted":$deleted,
          "createdAt":"2026-11-26T14:07:00Z",
          "updatedAt":"2026-12-01T00:00:00Z"
        }
        """.trimIndent()
}
