package com.tracker.mvp

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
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
import com.tracker.mvp.data.remote.ApiService
import com.tracker.mvp.data.remote.AuthInterceptor
import com.tracker.mvp.data.repository.CategoryRepository
import com.tracker.mvp.data.repository.ExpenseRepository
import com.tracker.mvp.data.worker.WorkScheduler
import com.tracker.mvp.domain.usecase.ExportCsvUseCase
import com.tracker.mvp.presentation.screens.home.ExpensesHomeViewModel
import com.tracker.mvp.presentation.screens.home.SourceFilter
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
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.KeyGenerator

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TransferDirectionTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var server: MockWebServer
    private lateinit var json: Json
    private lateinit var tokenStorage: TokenStorage
    private lateinit var syncPreferences: SyncPreferences
    private lateinit var databaseSeeder: DatabaseSeeder
    private lateinit var apiService: ApiService
    private lateinit var workScheduler: WorkScheduler
    private lateinit var categoryRepository: CategoryRepository
    private lateinit var expenseRepository: ExpenseRepository
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build()
        )
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer()
        server.start()
        json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        tokenStorage = TokenStorage(context, SecretKeyProvider { key })
        tokenStorage.saveSession(
            StoredSession(
                accessToken = "test-access",
                refreshToken = "test-refresh",
                userId = UUID.randomUUID().toString(),
                userEmail = "tester@example.com",
                userName = "Tester"
            )
        )
        syncPreferences = SyncPreferences(context)
        databaseSeeder = DatabaseSeeder(
            context = context,
            categoryDao = db.categoryDao(),
            merchantRuleDao = db.merchantRuleDao(),
            parserRuleDao = db.parserRuleDao(),
            json = json
        )
        runBlocking { databaseSeeder.ensureSeeded() }

        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(tokenStorage))
            .build()
        apiService = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(ApiService::class.java)
        workScheduler = WorkScheduler(context)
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
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
        tokenStorage.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun normalizeHandlesCaseWhitespaceAndFallbacks() {
        assertThat(ExpenseDirection.normalize("TRANSFER")).isEqualTo(ExpenseDirection.TRANSFER)
        assertThat(ExpenseDirection.normalize("transfer")).isEqualTo(ExpenseDirection.TRANSFER)
        assertThat(ExpenseDirection.normalize("  TrAnSfEr  ")).isEqualTo(ExpenseDirection.TRANSFER)
        assertThat(ExpenseDirection.normalize("CREDIT")).isEqualTo(ExpenseDirection.CREDIT)
        assertThat(ExpenseDirection.normalize("  credit ")).isEqualTo(ExpenseDirection.CREDIT)
        assertThat(ExpenseDirection.normalize("DEBIT")).isEqualTo(ExpenseDirection.DEBIT)
        assertThat(ExpenseDirection.normalize("debit")).isEqualTo(ExpenseDirection.DEBIT)
        assertThat(ExpenseDirection.normalize("")).isEqualTo(ExpenseDirection.DEBIT)
        assertThat(ExpenseDirection.normalize("   ")).isEqualTo(ExpenseDirection.DEBIT)
        assertThat(ExpenseDirection.normalize("OTHER")).isEqualTo(ExpenseDirection.DEBIT)
        assertThat(ExpenseDirection.normalize(null)).isEqualTo(ExpenseDirection.DEBIT)
    }

    @Test
    fun repositoryTransitionsPreserveMetadataConfirmAndSoftDelete() = runTest {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        db.expenseDao().upsert(
            LocalExpenseEntity(
                id = id,
                smsFingerprint = "fp_preserve_$id",
                status = "DRAFT",
                source = "SMS_LIVE",
                amountPaise = 150_000L,
                currency = "INR",
                direction = ExpenseDirection.DEBIT,
                merchant = "HDFC Card Bill",
                paymentInstrument = "UPI",
                accountLast4 = "4321",
                categoryId = "cat_transfers",
                occurredAtEpochMs = now,
                parserRuleKey = "hdfc_upi_debit_v1",
                parseConfidence = "HIGH",
                notes = "Bill",
                deleted = false,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
                rawSmsSender = "JD-HDFCBK",
                rawSmsBody = "Rs.1500 debited",
                syncState = ExpenseSyncState.SYNCED
            )
        )

        val updated = expenseRepository.saveOrUpdateExpense(
            existingId = id,
            amountPaise = 150_000L,
            merchant = "HDFC Card Bill",
            categoryId = "cat_transfers",
            occurredAtEpochMs = now,
            paymentInstrument = "UPI",
            notes = "Bill",
            status = "DRAFT",
            rememberMerchantCategory = false,
            direction = "  transfer "
        )
        assertThat(updated.direction).isEqualTo(ExpenseDirection.TRANSFER)
        assertThat(updated.syncState).isEqualTo(ExpenseSyncState.PENDING_UPDATE)
        assertThat(updated.smsFingerprint).isEqualTo("fp_preserve_$id")
        assertThat(updated.rawSmsBody).isEqualTo("Rs.1500 debited")

        // confirmAllHighConfidenceDrafts keeps TRANSFER direction
        val confirmedCount = db.expenseDao().confirmAllHighConfidenceDrafts(now + 10L)
        assertThat(confirmedCount).isEqualTo(1)
        val afterConfirm = db.expenseDao().getById(id)!!
        assertThat(afterConfirm.status).isEqualTo("CONFIRMED")
        assertThat(afterConfirm.direction).isEqualTo(ExpenseDirection.TRANSFER)

        // Transition TRANSFER -> CREDIT -> DEBIT -> TRANSFER
        val asCredit = expenseRepository.saveOrUpdateExpense(
            existingId = id,
            amountPaise = 150_000L,
            merchant = "HDFC Card Bill",
            categoryId = "cat_transfers",
            occurredAtEpochMs = now,
            paymentInstrument = "UPI",
            notes = "Bill",
            status = "CONFIRMED",
            rememberMerchantCategory = false,
            direction = ExpenseDirection.CREDIT
        )
        assertThat(asCredit.direction).isEqualTo(ExpenseDirection.CREDIT)

        val backToTransfer = expenseRepository.saveOrUpdateExpense(
            existingId = id,
            amountPaise = 150_000L,
            merchant = "HDFC Card Bill",
            categoryId = "cat_transfers",
            occurredAtEpochMs = now,
            paymentInstrument = "UPI",
            notes = "Bill",
            status = "CONFIRMED",
            rememberMerchantCategory = false,
            direction = ExpenseDirection.TRANSFER
        )
        assertThat(backToTransfer.direction).isEqualTo(ExpenseDirection.TRANSFER)

        // Soft-delete & restore preserves TRANSFER
        expenseRepository.softDeleteExpense(id)
        val deleted = db.expenseDao().getById(id)!!
        assertThat(deleted.deleted).isTrue()
        assertThat(deleted.direction).isEqualTo(ExpenseDirection.TRANSFER)

        expenseRepository.restoreDeletedExpense(id)
        val restored = db.expenseDao().getById(id)!!
        assertThat(restored.deleted).isFalse()
        assertThat(restored.direction).isEqualTo(ExpenseDirection.TRANSFER)
    }

    @Test
    fun syncOutboxAndPullRoundTripsTransferDirection() = runTest {
        val createId = UUID.randomUUID().toString()
        val updateId = UUID.randomUUID().toString()
        val remotePullId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()

        db.expenseDao().upsert(
            LocalExpenseEntity(
                id = createId,
                smsFingerprint = "fp_create_$createId",
                status = "CONFIRMED",
                source = "SMS_LIVE",
                amountPaise = 300_000L,
                currency = "INR",
                direction = ExpenseDirection.TRANSFER,
                merchant = "Self Transfer",
                paymentInstrument = "UPI",
                accountLast4 = "9999",
                categoryId = "cat_transfers",
                occurredAtEpochMs = now,
                parserRuleKey = null,
                parseConfidence = "HIGH",
                notes = "Savings",
                deleted = false,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
                rawSmsSender = "VM-HDFCBK",
                rawSmsBody = "SECRET RAW SMS BODY",
                syncState = ExpenseSyncState.PENDING_CREATE
            )
        )
        db.expenseDao().upsert(
            LocalExpenseEntity(
                id = updateId,
                smsFingerprint = null,
                status = "CONFIRMED",
                source = "MANUAL",
                amountPaise = 400_000L,
                currency = "INR",
                direction = ExpenseDirection.TRANSFER,
                merchant = "Card Bill",
                paymentInstrument = "Bank",
                accountLast4 = null,
                categoryId = "cat_transfers",
                occurredAtEpochMs = now,
                parserRuleKey = null,
                parseConfidence = "HIGH",
                notes = null,
                deleted = false,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
                rawSmsSender = null,
                rawSmsBody = null,
                syncState = ExpenseSyncState.PENDING_UPDATE
            )
        )

        val recordedBodies = CopyOnWriteArrayList<Pair<String, String>>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val body = request.body.readUtf8()
                recordedBodies.add("${request.method} $path" to body)
                return when {
                    path.startsWith("/api/v1/expenses/batch") -> MockResponse()
                        .setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody("""{"createdIds":["$createId"],"duplicateIds":[],"errors":[],"duplicateServerIds":{}}""")
                    request.method == "PATCH" && path.startsWith("/api/v1/expenses/$updateId") -> MockResponse()
                        .setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody(expenseDtoJson(updateId, "TRANSFER"))
                    request.method == "GET" && path.startsWith("/api/v1/categories") -> MockResponse()
                        .setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody("[]")
                    request.method == "GET" && path.startsWith("/api/v1/merchant-rules") -> MockResponse()
                        .setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody("[]")
                    request.method == "GET" && path.startsWith("/api/v1/expenses") -> MockResponse()
                        .setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody(
                            """
                            {
                              "items":[${expenseDtoJson(remotePullId, "transfer")}],
                              "serverTime":"2026-12-26T08:00:00Z",
                              "hasMore":false,
                              "nextCursor":null
                            }
                            """.trimIndent()
                        )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        expenseRepository.syncOutboxAndPull()

        val batchReq = recordedBodies.first { it.first.startsWith("POST /api/v1/expenses/batch") }.second
        assertThat(batchReq).contains("\"direction\":\"TRANSFER\"")
        assertThat(batchReq).doesNotContain("SECRET RAW SMS BODY")

        val patchReq = recordedBodies.first { it.first.startsWith("PATCH /api/v1/expenses/$updateId") }.second
        assertThat(patchReq).contains("\"direction\":\"TRANSFER\"")

        val pulled = db.expenseDao().getById(remotePullId)
        assertThat(pulled).isNotNull()
        assertThat(pulled!!.direction).isEqualTo(ExpenseDirection.TRANSFER)
        assertThat(pulled.syncState).isEqualTo(ExpenseSyncState.SYNCED)
        assertThat(db.expenseDao().getById(createId)!!.syncState).isEqualTo(ExpenseSyncState.SYNCED)
        assertThat(db.expenseDao().getById(updateId)!!.syncState).isEqualTo(ExpenseSyncState.SYNCED)
    }

    @Test
    fun homeViewModelHandlesTransferOnlyMonthFilteringEditAndCsvExclusion() = runTest {
        val currentMonth = YearMonth.now()
        val prevMonth = currentMonth.minusMonths(1)
        val zone = ZoneId.systemDefault()
        val currMs = currentMonth.atDay(2).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val prevMs = prevMonth.atDay(15).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

        // Previous month has ONLY a confirmed transfer -> previousMonthTotalPaise must stay 0
        db.expenseDao().upsert(
            makeTransfer("prev-transfer", amountPaise = 900_000L, occurredAtMs = prevMs, source = "MANUAL")
        )
        // Current month: 1 confirmed manual transfer, 1 draft transfer, 1 ignored transfer, 1 deleted transfer
        val manualId = "curr-manual-transfer"
        db.expenseDao().upsert(
            makeTransfer(manualId, amountPaise = 250_000L, occurredAtMs = currMs, source = "MANUAL", merchant = "Savings Sweep")
        )
        db.expenseDao().upsert(
            makeTransfer("curr-draft-transfer", amountPaise = 100_000L, occurredAtMs = currMs, status = "DRAFT")
        )
        db.expenseDao().upsert(
            makeTransfer("curr-ignored-transfer", amountPaise = 100_000L, occurredAtMs = currMs, status = "IGNORED")
        )
        db.expenseDao().upsert(
            makeTransfer("curr-deleted-transfer", amountPaise = 100_000L, occurredAtMs = currMs, deleted = true)
        )

        val vm = ExpensesHomeViewModel(expenseRepository, categoryRepository, syncPreferences, workScheduler, context)
        val job = launch { vm.uiState.collect {} }
        shadowOf(Looper.getMainLooper()).idle()

        val transferOnlyState = vm.uiState.first { it.confirmedCount == 1 }
        assertThat(transferOnlyState.totalSpentPaise).isEqualTo(0L)
        assertThat(transferOnlyState.unfilteredMonthTotalPaise).isEqualTo(0L)
        assertThat(transferOnlyState.totalCreditsPaise).isEqualTo(0L)
        assertThat(transferOnlyState.unfilteredMonthCreditsPaise).isEqualTo(0L)
        assertThat(transferOnlyState.previousMonthTotalPaise).isEqualTo(0L)
        assertThat(transferOnlyState.dailySparkline).isEmpty()
        assertThat(transferOnlyState.categoryBreakdown).isEmpty()
        assertThat(transferOnlyState.totalTransfersPaise).isEqualTo(250_000L)
        assertThat(transferOnlyState.unfilteredMonthTransfersPaise).isEqualTo(250_000L)
        assertThat(transferOnlyState.recentExpenses.map { it.id }).containsExactly(manualId)
        assertThat(transferOnlyState.groups.first().transfersPaise).isEqualTo(250_000L)

        // Source filter SMS excludes the manual transfer
        vm.toggleSourceFilter(SourceFilter.SMS)
        shadowOf(Looper.getMainLooper()).idle()
        val smsFiltered = vm.uiState.first { it.sourceFilter == SourceFilter.SMS }
        assertThat(smsFiltered.totalTransfersPaise).isEqualTo(0L)
        assertThat(smsFiltered.unfilteredMonthTransfersPaise).isEqualTo(250_000L)

        // Clear filter and add a DEBIT, then convert it to TRANSFER via vm.saveExpense
        vm.toggleSourceFilter(SourceFilter.SMS)
        shadowOf(Looper.getMainLooper()).idle()
        vm.saveExpense(
            existingId = null,
            amountPaise = 80_000L,
            merchant = "Amex Bill",
            categoryId = "cat_bills",
            occurredAtEpochMs = currMs + 5_000L,
            paymentInstrument = "UPI",
            notes = null,
            rememberMerchantCategory = false,
            direction = ExpenseDirection.DEBIT
        )
        shadowOf(Looper.getMainLooper()).idle()
        val withDebit = vm.uiState.first { it.confirmedCount == 2 && it.unfilteredMonthTotalPaise == 80_000L }
        assertThat(withDebit.totalSpentPaise).isEqualTo(80_000L)
        assertThat(withDebit.categoryBreakdown.map { it.categoryId }).containsExactly("cat_bills")

        val debitId = withDebit.recentExpenses.first { it.merchant == "Amex Bill" }.id
        vm.saveExpense(
            existingId = debitId,
            amountPaise = 80_000L,
            merchant = "Amex Bill",
            categoryId = "cat_bills",
            occurredAtEpochMs = currMs + 5_000L,
            paymentInstrument = "UPI",
            notes = null,
            rememberMerchantCategory = false,
            direction = ExpenseDirection.TRANSFER
        )
        shadowOf(Looper.getMainLooper()).idle()
        val afterConvert = vm.uiState.first {
            it.totalSpentPaise == 0L &&
                it.unfilteredMonthTotalPaise == 0L &&
                it.totalTransfersPaise == 330_000L &&
                it.unfilteredMonthTransfersPaise == 330_000L
        }
        assertThat(afterConvert.categoryBreakdown).isEmpty()
        assertThat(afterConvert.dailySparkline).isEmpty()

        // Search filters transfers accurately
        vm.updateSearchQuery("Savings")
        shadowOf(Looper.getMainLooper()).idle()
        val searched = vm.uiState.first { it.searchQuery == "Savings" }
        assertThat(searched.totalTransfersPaise).isEqualTo(250_000L)

        // CSV includes only confirmed non-deleted rows (2 transfers, no draft/ignored/deleted)
        val csv = ExportCsvUseCase(db.expenseDao(), db.categoryDao())(currentMonth)
        assertThat(csv).contains("\"Savings Sweep\",\"Transfers\",\"TRANSFER\",\"2500.00\"")
        assertThat(csv).contains("\"Amex Bill\",\"Bills & Recharge\",\"TRANSFER\",\"800.00\"")
        assertThat(csv).doesNotContain("1000.00")

        job.cancel()
    }

    private fun makeTransfer(
        id: String,
        amountPaise: Long,
        occurredAtMs: Long,
        status: String = "CONFIRMED",
        source: String = "SMS_LIVE",
        merchant: String = "Transfer",
        deleted: Boolean = false
    ) = LocalExpenseEntity(
        id = id,
        smsFingerprint = "fp_$id",
        status = status,
        source = source,
        amountPaise = amountPaise,
        currency = "INR",
        direction = ExpenseDirection.TRANSFER,
        merchant = merchant,
        paymentInstrument = "UPI",
        accountLast4 = null,
        categoryId = "cat_transfers",
        occurredAtEpochMs = occurredAtMs,
        parserRuleKey = null,
        parseConfidence = "HIGH",
        notes = null,
        deleted = deleted,
        createdAtEpochMs = occurredAtMs,
        updatedAtEpochMs = occurredAtMs,
        rawSmsSender = null,
        rawSmsBody = null,
        syncState = ExpenseSyncState.SYNCED
    )

    private fun expenseDtoJson(id: String, direction: String): String =
        """
        {
          "id":"$id",
          "smsFingerprint":null,
          "status":"CONFIRMED",
          "source":"MANUAL",
          "amountPaise":400000,
          "currency":"INR",
          "direction":"$direction",
          "merchant":"Card Bill",
          "paymentInstrument":"Bank",
          "accountLast4":null,
          "categoryId":"cat_transfers",
          "occurredAt":"2026-12-26T08:00:00Z",
          "parserRuleKey":null,
          "parseConfidence":"HIGH",
          "notes":null,
          "deleted":false,
          "createdAt":"2026-12-26T08:00:00Z",
          "updatedAt":"2026-12-26T08:00:00Z"
        }
        """.trimIndent()
}
