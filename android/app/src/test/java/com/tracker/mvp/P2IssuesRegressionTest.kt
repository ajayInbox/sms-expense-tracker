package com.tracker.mvp

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestDriver
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import com.tracker.mvp.data.local.AppDatabase
import com.tracker.mvp.data.local.DatabaseSeeder
import com.tracker.mvp.data.local.entity.ExpenseDirection
import com.tracker.mvp.data.local.entity.ExpenseSyncState
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import com.tracker.mvp.data.local.prefs.SecretKeyProvider
import com.tracker.mvp.data.local.prefs.StoredSession
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.local.prefs.TokenStorage
import com.tracker.mvp.data.local.sms.SmsInboxReader
import com.tracker.mvp.data.remote.ApiService
import com.tracker.mvp.data.remote.AuthInterceptor
import com.tracker.mvp.data.repository.AuthRepository
import com.tracker.mvp.data.repository.CategoryRepository
import com.tracker.mvp.data.repository.ExpenseRepository
import com.tracker.mvp.data.repository.RuleRepository
import com.tracker.mvp.data.worker.InboxSyncWorker
import com.tracker.mvp.data.worker.LiveSmsWorker
import com.tracker.mvp.data.worker.WorkScheduler
import com.tracker.mvp.domain.usecase.ExportCsvUseCase
import com.tracker.mvp.domain.usecase.IngestSmsBatchUseCase
import com.tracker.mvp.domain.usecase.ReprocessUnparsedWithNewRulesUseCase
import com.tracker.mvp.presentation.screens.home.ExpensesHomeViewModel
import com.tracker.mvp.presentation.screens.onboarding.OnboardingViewModel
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
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class P2IssuesRegressionTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var server: MockWebServer
    private lateinit var json: Json
    private lateinit var tokenStorage: TokenStorage
    private lateinit var syncPreferences: SyncPreferences
    private lateinit var databaseSeeder: DatabaseSeeder
    private lateinit var parserEngine: SmsParserEngine
    private lateinit var ingestUseCase: IngestSmsBatchUseCase
    private lateinit var reprocessUseCase: ReprocessUnparsedWithNewRulesUseCase
    private lateinit var apiService: ApiService
    private lateinit var workScheduler: WorkScheduler
    private lateinit var testDriver: TestDriver
    private lateinit var categoryRepository: CategoryRepository
    private lateinit var expenseRepository: ExpenseRepository
    private lateinit var ruleRepository: RuleRepository
    private lateinit var authRepository: AuthRepository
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
        testDriver = WorkManagerTestInitHelper.getTestDriver(context)!!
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
            parserEngine = parserEngine
        )
        reprocessUseCase = ReprocessUnparsedWithNewRulesUseCase(
            unparsedSmsDao = db.unparsedSmsDao(),
            parserRuleDao = db.parserRuleDao(),
            merchantRuleDao = db.merchantRuleDao(),
            expenseDao = db.expenseDao(),
            parserEngine = parserEngine,
            apiService = apiService,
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
        ruleRepository = RuleRepository(
            apiService = apiService,
            parserRuleDao = db.parserRuleDao(),
            syncPreferences = syncPreferences,
            databaseSeeder = databaseSeeder,
            reprocessUnparsedUseCase = reprocessUseCase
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
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun confirmAllHighConfidenceDraftsIncludesPendingUpdateAndAllSyncStates() = runTest {
        databaseSeeder.ensureSeeded()
        val now = 1_732_630_000_000L
        val pendingUpdateDraft = makeExpense(
            id = "d-pending-update",
            status = "DRAFT",
            parseConfidence = "HIGH",
            syncState = ExpenseSyncState.PENDING_UPDATE,
            updatedAtMs = now
        )
        val pendingCreateDraft = makeExpense(
            id = "d-pending-create",
            status = "DRAFT",
            parseConfidence = "HIGH",
            syncState = ExpenseSyncState.PENDING_CREATE,
            updatedAtMs = now + 1
        )
        val syncedDraft = makeExpense(
            id = "d-synced",
            status = "DRAFT",
            parseConfidence = "HIGH",
            syncState = ExpenseSyncState.SYNCED,
            updatedAtMs = now + 2
        )
        val lowDraft = makeExpense(
            id = "d-low",
            status = "DRAFT",
            parseConfidence = "LOW",
            syncState = ExpenseSyncState.PENDING_UPDATE,
            updatedAtMs = now + 3
        )
        db.expenseDao().upsertAll(listOf(pendingUpdateDraft, pendingCreateDraft, syncedDraft, lowDraft))

        val confirmedCount = expenseRepository.confirmAllHighConfidenceDrafts()

        assertThat(confirmedCount).isEqualTo(3)
        assertThat(db.expenseDao().getById("d-pending-update")!!.status).isEqualTo("CONFIRMED")
        assertThat(db.expenseDao().getById("d-pending-update")!!.syncState).isEqualTo(ExpenseSyncState.PENDING_UPDATE)
        assertThat(db.expenseDao().getById("d-pending-create")!!.status).isEqualTo("CONFIRMED")
        assertThat(db.expenseDao().getById("d-pending-create")!!.syncState).isEqualTo(ExpenseSyncState.PENDING_CREATE)
        assertThat(db.expenseDao().getById("d-synced")!!.status).isEqualTo("CONFIRMED")
        assertThat(db.expenseDao().getById("d-synced")!!.syncState).isEqualTo(ExpenseSyncState.PENDING_UPDATE)
        assertThat(db.expenseDao().getById("d-low")!!.status).isEqualTo("DRAFT")
    }

    @Test
    fun outboxPushesMoreThan100UpdatesAndDeletesAndSurfacesSyncErrorsWithRecovery() = runTest {
        databaseSeeder.ensureSeeded()
        val now = 1_732_630_000_000L
        val updates = (1..105).map { idx ->
            makeExpense(
                id = "upd-$idx",
                status = "CONFIRMED",
                syncState = ExpenseSyncState.PENDING_UPDATE,
                updatedAtMs = now + idx
            )
        }
        val deletes = (1..105).map { idx ->
            makeExpense(
                id = "del-$idx",
                status = "CONFIRMED",
                deleted = true,
                syncState = ExpenseSyncState.PENDING_DELETE,
                updatedAtMs = now + 1000 + idx
            )
        }
        db.expenseDao().upsertAll(updates + deletes)

        val patchIds = mutableListOf<String>()
        val deleteIds = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    request.method == "PATCH" && path.startsWith("/api/v1/expenses/") -> {
                        val id = path.removePrefix("/api/v1/expenses/")
                        patchIds.add(id)
                        if (id == "upd-1") {
                            MockResponse().setResponseCode(400).setBody("""{"code":"BAD_REQUEST","message":"Invalid"}""")
                        } else {
                            MockResponse().setResponseCode(200).setBody(expenseJson(id))
                        }
                    }
                    request.method == "DELETE" && path.startsWith("/api/v1/expenses/") -> {
                        val id = path.removePrefix("/api/v1/expenses/")
                        deleteIds.add(id)
                        MockResponse().setResponseCode(204)
                    }
                    path == "/api/v1/categories" -> MockResponse().setResponseCode(200).setBody(
                        """[{"id":"cat_other","name":"Other","iconKey":"category","colorHex":"#94A3B8","isSystem":true,"sortOrder":90}]"""
                    )
                    path == "/api/v1/merchant-rules" -> MockResponse().setResponseCode(200).setBody("[]")
                    path.startsWith("/api/v1/expenses") -> MockResponse().setResponseCode(200).setBody(
                        """{"items":[],"serverTime":"2026-11-26T17:00:00Z","hasMore":false}"""
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        expenseRepository.syncOutboxAndPull()

        assertThat(patchIds).hasSize(105)
        assertThat(deleteIds).hasSize(105)
        assertThat(db.expenseDao().observeSyncErrorCount().first()).isEqualTo(1)
        val errored = db.expenseDao().observeSyncErrorExpenses().first().single()
        assertThat(errored.id).isEqualTo("upd-1")
        assertThat(errored.syncError).contains("HTTP_400")

        // Clearing sync errors and retrying recovers cleanly
        expenseRepository.clearSyncErrors()
        assertThat(db.expenseDao().observeSyncErrorCount().first()).isEqualTo(0)
    }

    @Test
    fun incrementalPullUsesKeysetCursorAndDoesNotDriftOnEmptyFollowup() = runTest {
        databaseSeeder.ensureSeeded()
        val id1 = UUID.randomUUID().toString()
        val id2 = UUID.randomUUID().toString()
        val paths = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                paths.add(path)
                return when {
                    path == "/api/v1/categories" -> MockResponse().setResponseCode(200).setBody(
                        """[{"id":"cat_food","name":"Food & Dining","iconKey":"restaurant","colorHex":"#FF6B6B","isSystem":true,"sortOrder":10}]"""
                    )
                    path == "/api/v1/merchant-rules" -> MockResponse().setResponseCode(200).setBody("[]")
                    path.startsWith("/api/v1/expenses") && !path.contains("afterId=") -> {
                        MockResponse().setResponseCode(200).setBody(
                            """
                            {
                              "items":[${expenseJson(id1, updatedAt = "2026-11-26T17:00:00Z")}],
                              "serverTime":"2026-11-26T17:00:00Z",
                              "hasMore":true,
                              "nextCursor":"2026-11-26T17:00:00Z|$id1"
                            }
                            """.trimIndent()
                        )
                    }
                    path.startsWith("/api/v1/expenses") && path.contains("afterId=$id1") -> {
                        MockResponse().setResponseCode(200).setBody(
                            """
                            {
                              "items":[${expenseJson(id2, updatedAt = "2026-11-26T17:00:00Z")}],
                              "serverTime":"2026-11-26T17:00:00Z",
                              "hasMore":false,
                              "nextCursor":"2026-11-26T17:00:00Z|$id2"
                            }
                            """.trimIndent()
                        )
                    }
                    path.startsWith("/api/v1/expenses") && path.contains("afterId=$id2") -> {
                        MockResponse().setResponseCode(200).setBody(
                            """{"items":[],"serverTime":"2026-11-26T18:30:00Z","hasMore":false,"nextCursor":null}"""
                        )
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        expenseRepository.syncOutboxAndPull()

        assertThat(db.expenseDao().getById(id1)).isNotNull()
        assertThat(db.expenseDao().getById(id2)).isNotNull()
        val snap1 = syncPreferences.snapshot()
        assertThat(snap1.lastExpensePullIso).isEqualTo("2026-11-26T17:00:00Z")
        assertThat(snap1.lastExpensePullAfterId).isEqualTo(id2)

        // Second sync returns empty -> cursor must NOT jump to 18:30:00Z or clear afterId
        expenseRepository.syncOutboxAndPull()
        val snap2 = syncPreferences.snapshot()
        assertThat(snap2.lastExpensePullIso).isEqualTo("2026-11-26T17:00:00Z")
        assertThat(snap2.lastExpensePullAfterId).isEqualTo(id2)
        assertThat(paths.any { it.contains("afterId=$id2") }).isTrue()
    }

    @Test
    fun logoutCancelsQueuedWorkManagerJobsAndClearsSessionAndData() = runBlocking {
        databaseSeeder.ensureSeeded()
        db.expenseDao().upsert(makeExpense(id = "e-1", status = "CONFIRMED", syncState = ExpenseSyncState.SYNCED))
        syncPreferences.setLastExpensePullCursor("2026-11-26T17:00:00Z", "e-1")

        val wm = WorkManager.getInstance(context)
        val delayedInbox = OneTimeWorkRequestBuilder<InboxSyncWorker>()
            .setInitialDelay(1, TimeUnit.HOURS)
            .build()
        wm.enqueueUniqueWork("one_time_inbox_sync", ExistingWorkPolicy.REPLACE, delayedInbox)
        val syncId = workScheduler.enqueueExpenseSync()
        val liveRequest = OneTimeWorkRequestBuilder<LiveSmsWorker>()
            .addTag(WorkScheduler.TAG_LIVE_SMS)
            .setInitialDelay(1, TimeUnit.HOURS)
            .build()
        wm.enqueue(liveRequest)

        server.enqueue(MockResponse().setResponseCode(204))
        authRepository.logout()
        shadowOf(Looper.getMainLooper()).idle()

        assertThat(wm.getWorkInfoById(delayedInbox.id).get()!!.state).isEqualTo(WorkInfo.State.CANCELLED)
        assertThat(wm.getWorkInfoById(syncId).get()!!.state).isEqualTo(WorkInfo.State.CANCELLED)
        assertThat(wm.getWorkInfoById(liveRequest.id).get()!!.state).isEqualTo(WorkInfo.State.CANCELLED)
        assertThat(tokenStorage.getSession()).isNull()
        assertThat(db.expenseDao().getById("e-1")).isNull()
        assertThat(syncPreferences.snapshot().lastExpensePullIso).isNull()
        assertThat(syncPreferences.snapshot().lastExpensePullAfterId).isNull()

        // Guard check: workers running after session clear must not insert into DB
        val liveWorker = androidx.work.testing.TestListenableWorkerBuilder<LiveSmsWorker>(context)
            .setInputData(
                androidx.work.workDataOf(
                    LiveSmsWorker.KEY_SENDER to "JD-HDFCBK-S",
                    LiveSmsWorker.KEY_BODY to "Rs.450.00 debited from A/c XX4821 on 26-11-26 to VPA swiggy@axisbank",
                    LiveSmsWorker.KEY_TIMESTAMP_MS to 1_732_630_020_000L
                )
            )
            .setWorkerFactory(object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters
                ): ListenableWorker = LiveSmsWorker(
                    appContext, workerParameters, ingestUseCase, workScheduler, syncPreferences, tokenStorage
                )
            })
            .build()
        assertThat(liveWorker.doWork()).isEqualTo(ListenableWorker.Result.success())
        assertThat(db.expenseDao().observeDraftCount().first()).isEqualTo(0)

        val inboxWorker = androidx.work.testing.TestListenableWorkerBuilder<InboxSyncWorker>(context)
            .setWorkerFactory(object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters
                ): ListenableWorker = InboxSyncWorker(
                    appContext, workerParameters, SmsInboxReader(appContext), ingestUseCase, syncPreferences, tokenStorage, workScheduler
                )
            })
            .build()
        assertThat(inboxWorker.doWork()).isEqualTo(ListenableWorker.Result.success())
        assertThat(db.expenseDao().observeDraftCount().first()).isEqualTo(0)
    }

    @Test
    fun sharedExpensesHomeViewModelKeepsCurrentMonthComparisonAndSparklineWhenBrowsingPastMonths() = runBlocking {
        databaseSeeder.ensureSeeded()
        val zone = ZoneId.systemDefault()
        val nowMonth = YearMonth.now(zone)
        val prevMonth = nowMonth.minusMonths(1)
        val oldMonth = nowMonth.minusMonths(4)

        val currentMs = nowMonth.atDay(5).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val prevMs = prevMonth.atDay(5).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val oldPrevMs = oldMonth.minusMonths(1).atDay(5).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

        db.expenseDao().upsertAll(
            listOf(
                makeExpense("cur-1", "CONFIRMED", amountPaise = 50_000L, occurredAtMs = currentMs),
                makeExpense("prev-1", "CONFIRMED", amountPaise = 80_000L, occurredAtMs = prevMs),
                makeExpense("old-prev-1", "CONFIRMED", amountPaise = 999_000L, occurredAtMs = oldPrevMs)
            )
        )

        val vm = ExpensesHomeViewModel(
            expenseRepository = expenseRepository,
            categoryRepository = categoryRepository,
            syncPreferences = syncPreferences,
            workScheduler = workScheduler,
            appContext = context
        )
        val collectJob = launch { vm.uiState.collect {} }
        awaitCondition { vm.uiState.value.unfilteredMonthTotalPaise == 50_000L }

        val initial = vm.uiState.value
        assertThat(initial.unfilteredMonthTotalPaise).isEqualTo(50_000L)
        assertThat(initial.previousMonthTotalPaise).isEqualTo(80_000L)
        val initialSparkline = initial.dailySparkline
        assertThat(initialSparkline).isNotEmpty()

        // Browse back 4 months (AllTransactionsScreen filter) -> Home totals & sparkline must stay intact!
        vm.selectMonth(oldMonth)
        awaitCondition { vm.uiState.value.selectedMonth == oldMonth }

        val afterBrowse = vm.uiState.value
        assertThat(afterBrowse.selectedMonth).isEqualTo(oldMonth)
        assertThat(afterBrowse.unfilteredMonthTotalPaise).isEqualTo(50_000L)
        assertThat(afterBrowse.previousMonthTotalPaise).isEqualTo(80_000L)
        assertThat(afterBrowse.dailySparkline).isEqualTo(initialSparkline)
        collectJob.cancel()
    }

    @Test
    fun settingsAndOnboardingViewModelsStopCollectingWorkInfoAndSurfaceCategoryErrors() = runBlocking {
        databaseSeeder.ensureSeeded()
        val settingsVm = SettingsViewModel(
            authRepository = authRepository,
            expenseRepository = expenseRepository,
            categoryRepository = categoryRepository,
            ruleRepository = ruleRepository,
            syncPreferences = syncPreferences,
            workScheduler = workScheduler,
            exportCsvUseCase = ExportCsvUseCase(db.expenseDao(), db.categoryDao())
        )
        val collectSettings = launch { settingsVm.uiState.collect {} }
        awaitCondition { settingsVm.uiState.value.categories.isNotEmpty() }

        settingsVm.syncNow()
        assertThat(settingsVm.uiState.value.isSyncingExpenses).isTrue()
        val syncWork = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork("one_time_expense_sync")
            .get()
            .single()
        testDriver.setAllConstraintsMet(syncWork.id)
        WorkManager.getInstance(context).cancelWorkById(syncWork.id).result.get()
        awaitCondition { !settingsVm.uiState.value.isSyncingExpenses }
        assertThat(settingsVm.uiState.value.statusMessage).isNotNull()
        settingsVm.clearStatusMessage()
        awaitCondition { settingsVm.uiState.value.statusMessage == null }

        // #17: Category create/delete errors populate statusMessage
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"code":"CONFLICT","message":"Duplicate"}"""))
        settingsVm.createCategory("Food", "restaurant", "#FF6B6B")
        awaitCondition { settingsVm.uiState.value.statusMessage != null }
        assertThat(settingsVm.uiState.value.statusMessage).isNotEmpty()
        settingsVm.clearStatusMessage()
        awaitCondition { settingsVm.uiState.value.statusMessage == null }

        // #16: OnboardingViewModel finishes cleanly when WorkInfo finishes
        val onboardingVm = OnboardingViewModel(syncPreferences, workScheduler)
        onboardingVm.start30DayScan()
        awaitCondition { !onboardingVm.uiState.value.isScanning }
        assertThat(onboardingVm.uiState.value.errorMessage).isNotEmpty()
        collectSettings.cancel()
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

    @Test
    fun reprocessUpgradesLowConfidenceGenericDraftWhenHigherTierRuleArrives() = runTest {
        val rawBody = "Rs.1,299.00 spent on Credit Card ending 9900 at Nykaa on 26-11-26"
        val sms = RawSms(
            sender = "AD-ONECARD",
            body = rawBody,
            receivedAtMillis = 1_732_630_020_000L
        )
        val summary = ingestUseCase(listOf(sms), "SMS_LIVE")
        val lowDraft = summary.createdDrafts.single()
        assertThat(lowDraft.parseConfidence).isEqualTo("LOW")
        assertThat(lowDraft.parserRuleKey).isEqualTo("generic_card_spent_v1")

        // Mark draft as already synced to also verify PENDING_UPDATE transition
        db.expenseDao().markSynced(listOf(lowDraft.id))

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "latestVersion": 25,
                  "rules": [
                    {
                      "ruleKey": "onecard_credit_spent_v1",
                      "bankName": "ONECARD",
                      "tier": "BANK_TEMPLATE",
                      "senderPattern": "(?i).*ONECARD.*",
                      "bodyPattern": "(?i)(?:rs\\.?|inr|₹)\\s*(?P<amount>[0-9,]+(?:\\.[0-9]{1,2})?)\\s+spent\\s+on\\s+credit\\s+card\\s+ending\\s+(?P<last4>\\d{4})\\s+at\\s+(?P<merchant>[a-z0-9._-]+)",
                      "directionDefault": "DEBIT",
                      "instrumentType": "CREDIT_CARD",
                      "priority": 10,
                      "version": 25,
                      "isActive": true
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val outcome = ruleRepository.syncRulesAndReprocess()

        assertThat(outcome.resolvedUnparsedCount).isEqualTo(1)
        val upgraded = db.expenseDao().getById(lowDraft.id)!!
        assertThat(upgraded.parseConfidence).isEqualTo("HIGH")
        assertThat(upgraded.parserRuleKey).isEqualTo("onecard_credit_spent_v1")
        assertThat(upgraded.paymentInstrument).isEqualTo("ONECARD CC ••9900")
        assertThat(upgraded.categoryId).isEqualTo("cat_shopping")
        assertThat(upgraded.syncState).isEqualTo(ExpenseSyncState.PENDING_UPDATE)
    }

    @Test
    fun transferDirectionIsPersistedAndExcludedFromSpendAndCredits() = runTest {
        assertThat(ExpenseDirection.normalize("transfer")).isEqualTo(ExpenseDirection.TRANSFER)
        assertThat(ExpenseDirection.normalize("CREDIT")).isEqualTo(ExpenseDirection.CREDIT)
        assertThat(ExpenseDirection.normalize("unknown")).isEqualTo(ExpenseDirection.DEBIT)
        assertThat(ExpenseDirection.normalize(null)).isEqualTo(ExpenseDirection.DEBIT)

        val currentMonth = YearMonth.now()
        val occurredMs = currentMonth.atDay(1).atTime(10, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        expenseRepository.saveOrUpdateExpense(
            existingId = null,
            amountPaise = 100_000L,
            merchant = "Swiggy",
            categoryId = "cat_food",
            occurredAtEpochMs = occurredMs,
            paymentInstrument = "UPI",
            notes = null,
            status = "CONFIRMED",
            rememberMerchantCategory = false,
            direction = ExpenseDirection.DEBIT
        )
        expenseRepository.saveOrUpdateExpense(
            existingId = null,
            amountPaise = 20_000L,
            merchant = "Cashback",
            categoryId = "cat_other",
            occurredAtEpochMs = occurredMs + 1_000L,
            paymentInstrument = "UPI",
            notes = null,
            status = "CONFIRMED",
            rememberMerchantCategory = false,
            direction = ExpenseDirection.CREDIT
        )
        val savedTransfer = expenseRepository.saveOrUpdateExpense(
            existingId = null,
            amountPaise = 500_000L,
            merchant = "Self Transfer",
            categoryId = "cat_transfers",
            occurredAtEpochMs = occurredMs + 2_000L,
            paymentInstrument = "UPI",
            notes = "Moved to savings",
            status = "CONFIRMED",
            rememberMerchantCategory = false,
            direction = ExpenseDirection.TRANSFER
        )
        assertThat(savedTransfer.direction).isEqualTo(ExpenseDirection.TRANSFER)

        val vm = ExpensesHomeViewModel(
            expenseRepository = expenseRepository,
            categoryRepository = categoryRepository,
            syncPreferences = syncPreferences,
            workScheduler = workScheduler,
            appContext = context
        )
        val job = launch { vm.uiState.collect {} }
        shadowOf(Looper.getMainLooper()).idle()
        val state = vm.uiState.first { it.confirmedCount == 3 }
        job.cancel()

        assertThat(state.totalSpentPaise).isEqualTo(100_000L)
        assertThat(state.unfilteredMonthTotalPaise).isEqualTo(100_000L)
        assertThat(state.totalCreditsPaise).isEqualTo(20_000L)
        assertThat(state.unfilteredMonthCreditsPaise).isEqualTo(20_000L)
        assertThat(state.totalTransfersPaise).isEqualTo(500_000L)
        assertThat(state.unfilteredMonthTransfersPaise).isEqualTo(500_000L)
        assertThat(state.categoryBreakdown.map { it.categoryId }).containsExactly("cat_food")
        assertThat(state.groups).hasSize(1)
        assertThat(state.groups.first().totalPaise).isEqualTo(100_000L)
        assertThat(state.groups.first().creditsPaise).isEqualTo(20_000L)
        assertThat(state.groups.first().transfersPaise).isEqualTo(500_000L)

        val csv = ExportCsvUseCase(db.expenseDao(), db.categoryDao())(currentMonth)
        assertThat(csv).contains("\"TRANSFER\",\"5000.00\"")
    }

    private fun makeExpense(
        id: String,
        status: String,
        amountPaise: Long = 25_000L,
        parseConfidence: String = "HIGH",
        syncState: String = ExpenseSyncState.SYNCED,
        deleted: Boolean = false,
        occurredAtMs: Long = 1_732_630_020_000L,
        updatedAtMs: Long = 1_732_630_020_000L
    ) = LocalExpenseEntity(
        id = id,
        smsFingerprint = "fp_$id",
        status = status,
        source = "SMS_LIVE",
        amountPaise = amountPaise,
        currency = "INR",
        direction = "DEBIT",
        merchant = "Swiggy",
        paymentInstrument = "UPI",
        accountLast4 = null,
        categoryId = "cat_food",
        occurredAtEpochMs = occurredAtMs,
        parserRuleKey = "hdfc_upi_debit_v1",
        parseConfidence = parseConfidence,
        notes = null,
        deleted = deleted,
        createdAtEpochMs = occurredAtMs,
        updatedAtEpochMs = updatedAtMs,
        rawSmsSender = "JD-HDFCBK-S",
        rawSmsBody = null,
        syncState = syncState,
        syncError = null
    )

    private fun expenseJson(id: String, updatedAt: String = "2026-11-26T17:00:00Z"): String =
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
          "deleted":false,
          "createdAt":"2026-11-26T14:07:00Z",
          "updatedAt":"$updatedAt"
        }
        """.trimIndent()
}
