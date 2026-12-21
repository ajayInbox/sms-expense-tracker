package com.tracker.mvp

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.tracker.mvp.data.local.AppDatabase
import com.tracker.mvp.data.local.DatabaseSeeder
import com.tracker.mvp.data.local.entity.ExpenseSyncState
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import com.tracker.mvp.data.local.prefs.SecretKeyProvider
import com.tracker.mvp.data.local.prefs.StoredSession
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.local.prefs.TokenStorage
import com.tracker.mvp.data.remote.ApiService
import com.tracker.mvp.data.repository.CategoryRepository
import com.tracker.mvp.data.repository.ExpenseRepository
import com.tracker.mvp.data.worker.WorkScheduler
import com.tracker.mvp.domain.usecase.IngestSmsBatchUseCase
import com.tracker.parser.SmsFingerprinter
import com.tracker.parser.SmsParserEngine
import com.tracker.parser.model.RawSms
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RemainingAndroidIssuesTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var server: MockWebServer
    private lateinit var expenseRepository: ExpenseRepository
    private lateinit var ingestUseCase: IngestSmsBatchUseCase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("secure_token_storage", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer()
        server.start()

        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = true }
        val apiService = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(ApiService::class.java)

        val aesKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val tokenStorage = TokenStorage(context, SecretKeyProvider { aesKey })
        tokenStorage.saveSession(StoredSession("tok", "ref", "u-1", "u@test.com", "User"))

        val syncPreferences = SyncPreferences(context)
        val databaseSeeder = DatabaseSeeder(context, db.categoryDao(), db.merchantRuleDao(), db.parserRuleDao(), json)
        val workScheduler = WorkScheduler(context)
        val categoryRepository = CategoryRepository(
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
        ingestUseCase = IngestSmsBatchUseCase(
            parserEngine = SmsParserEngine(),
            parserRuleDao = db.parserRuleDao(),
            merchantRuleDao = db.merchantRuleDao(),
            expenseDao = db.expenseDao(),
            unparsedSmsDao = db.unparsedSmsDao(),
            databaseSeeder = databaseSeeder,
            syncPreferences = syncPreferences
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
    }

    @Test
    fun clearingNotesAndInstrumentSendsEmptyStringOnPatch() = runTest {
        val exp = LocalExpenseEntity(
            id = "exp-clear-1",
            smsFingerprint = null,
            status = "CONFIRMED",
            source = "MANUAL",
            amountPaise = 25000L,
            currency = "INR",
            direction = "DEBIT",
            merchant = "Cafe",
            paymentInstrument = null,
            accountLast4 = null,
            categoryId = "cat_food",
            occurredAtEpochMs = 1_700_000_000_000L,
            parserRuleKey = null,
            parseConfidence = "HIGH",
            notes = null,
            deleted = false,
            createdAtEpochMs = 1_700_000_000_000L,
            updatedAtEpochMs = 1_700_000_000_000L,
            rawSmsSender = null,
            rawSmsBody = null,
            syncState = ExpenseSyncState.PENDING_UPDATE,
            syncError = null
        )
        db.expenseDao().upsert(exp)

        // PATCH response, categories, merchant rules, expenses pull
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"id":"exp-clear-1","status":"CONFIRMED","source":"MANUAL","amountPaise":25000,"merchant":"Cafe","categoryId":"cat_food","occurredAt":"2023-11-14T22:13:20Z","createdAt":"2023-11-14T22:13:20Z","updatedAt":"2023-11-14T22:13:20Z"}"""
            )
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"items":[],"serverTime":"2026-12-01T00:00:00Z","hasMore":false}"""))

        expenseRepository.syncOutboxAndPull()

        val patchReq = server.takeRequest()
        assertThat(patchReq.method).isEqualTo("PATCH")
        val body = patchReq.body.readUtf8()
        assertThat(body).contains(""""notes":""""")
        assertThat(body).contains(""""paymentInstrument":""""")
        assertThat(body).contains(""""accountLast4":""""")
    }

    @Test
    fun invalidPendingCreateItemIsIsolatedWithoutBlockingValidItemsOrPull() = runTest {
        val bad = LocalExpenseEntity(
            id = "bad-1", smsFingerprint = null, status = "CONFIRMED", source = "MANUAL",
            amountPaise = 1000L, currency = "INR", direction = "DEBIT", merchant = "M".repeat(200),
            paymentInstrument = "UPI", accountLast4 = null, categoryId = "cat_food",
            occurredAtEpochMs = 1_700_000_000_000L, parserRuleKey = null, parseConfidence = "HIGH",
            notes = null, deleted = false, createdAtEpochMs = 1_000L, updatedAtEpochMs = 1_000L,
            rawSmsSender = null, rawSmsBody = null, syncState = ExpenseSyncState.PENDING_CREATE, syncError = null
        )
        val good = bad.copy(id = "good-1", merchant = "Valid Coffee", updatedAtEpochMs = 2_000L)
        db.expenseDao().upsertAll(listOf(bad, good))

        // Batch returns 400 -> client probes bad (400), then good (200), then categories/rules/pull
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"code":"VALIDATION_ERROR","message":"too long"}"""))
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"code":"VALIDATION_ERROR","message":"too long"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"createdIds":["good-1"],"duplicateIds":[],"errors":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"items":[],"serverTime":"2026-12-01T00:00:00Z","hasMore":false}"""))

        expenseRepository.syncOutboxAndPull()

        assertThat(db.expenseDao().getById("good-1")?.syncState).isEqualTo(ExpenseSyncState.SYNCED)
        assertThat(db.expenseDao().getById("bad-1")?.syncError).contains("HTTP_400")
    }

    @Test
    fun adjacentMinuteBoundarySmsAreDeduplicated() = runTest {
        val body = "Rs. 500.00 debited from A/c XX1234 to swiggy@okaxis on 10-12-26"
        val tsEndOfMin = (1000L * 60_000L) + 59_800L
        val tsStartOfNextMin = (1001L * 60_000L) + 200L

        assertThat(SmsFingerprinter.adjacentFingerprints("AD-HDFCBK", body, tsStartOfNextMin))
            .contains(SmsFingerprinter.fingerprint("AD-HDFCBK", body, tsEndOfMin))

        val first = ingestUseCase(listOf(RawSms("AD-HDFCBK", body, tsEndOfMin)), source = "SMS_LIVE")
        val second = ingestUseCase(listOf(RawSms("AD-HDFCBK", body, tsStartOfNextMin)), source = "SMS_BACKFILL")

        assertThat(first.draftsCreated).isEqualTo(1)
        assertThat(second.draftsCreated).isEqualTo(0)
        assertThat(second.unparsedCreated).isEqualTo(0)
    }
}
