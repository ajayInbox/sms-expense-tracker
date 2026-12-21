package com.tracker.mvp

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import com.tracker.mvp.data.local.AppDatabase
import com.tracker.mvp.data.local.DatabaseSeeder
import com.tracker.mvp.data.local.entity.ExpenseSyncState
import com.tracker.mvp.data.local.entity.LocalCategoryEntity
import com.tracker.mvp.data.local.entity.LocalMerchantRuleEntity
import com.tracker.mvp.data.local.entity.UnparsedSmsStatus
import com.tracker.mvp.data.local.prefs.SecretKeyProvider
import com.tracker.mvp.data.local.prefs.StoredSession
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.local.prefs.TokenStorage
import com.tracker.mvp.data.remote.ApiService
import com.tracker.mvp.data.remote.AuthInterceptor
import com.tracker.mvp.data.repository.CategoryRepository
import com.tracker.mvp.data.repository.ExpenseRepository
import com.tracker.mvp.data.repository.RuleRepository
import com.tracker.mvp.data.worker.WorkScheduler
import com.tracker.mvp.domain.usecase.IngestSmsBatchUseCase
import com.tracker.mvp.domain.usecase.ReprocessUnparsedWithNewRulesUseCase
import com.tracker.parser.SmsParserEngine
import com.tracker.parser.model.RawSms
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.UUID
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Phase4SyncAndIngestionTest {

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
    private lateinit var categoryRepository: CategoryRepository
    private lateinit var expenseRepository: ExpenseRepository
    private lateinit var ruleRepository: RuleRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build()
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
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
    }

    @Test
    fun duplicateLiveAndBackfillSmsWith3SecondDeltaYieldsZeroDuplicateRows() = runTest {
        val minuteStart = (1_732_630_020_000L / 60_000L) * 60_000L
        val liveSms = RawSms(
            sender = "JD-HDFCBK-S",
            body = "Rs.450.00 debited from A/c XX4821 on 26-11-26 to VPA swiggy@axisbank. Avl Bal Rs.12,400.00",
            receivedAtMillis = minuteStart + 10_000L
        )
        val backfillSms = RawSms(
            sender = "jd-hdfcbk-s",
            body = "Rs.450.00 debited   from A/c XX4821 on 26-11-26 to VPA swiggy@axisbank. Avl Bal Rs.12,400.00",
            receivedAtMillis = minuteStart + 13_000L
        )

        val liveSummary = ingestUseCase(listOf(liveSms), "SMS_LIVE")
        val backfillSummary = ingestUseCase(listOf(backfillSms), "SMS_BACKFILL")

        assertThat(liveSummary.draftsCreated).isEqualTo(1)
        assertThat(backfillSummary.draftsCreated).isEqualTo(0)

        val drafts = db.expenseDao().observeDrafts().first()
        assertThat(drafts).hasSize(1)
        assertThat(drafts[0].amountPaise).isEqualTo(45_000L)
        assertThat(drafts[0].categoryId).isEqualTo("cat_food")
        assertThat(drafts[0].rawSmsBody).isEqualTo(liveSms.body)
    }

    @Test
    fun offlineDraftQueuesPendingCreateAndSyncsCleanlyWithoutRawSmsBody() = runTest {
        val sms = RawSms(
            sender = "VM-ICICIB",
            body = "ICICI Bank Acct XX9012 debited for Rs 540.00 on 26-Nov-26 towards UPI/P2M/431298765432/Swiggy",
            receivedAtMillis = 1_732_630_020_000L
        )
        val summary = ingestUseCase(listOf(sms), "SMS_LIVE")
        assertThat(summary.draftsCreated).isEqualTo(1)
        val draftId = summary.createdDrafts.single().id

        assertThat(db.expenseDao().getPendingOutboxCount()).isEqualTo(1)

        // Mock: 1) POST /expenses/batch, 2) GET /categories, 3) GET /merchant-rules, 4) GET /expenses
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"createdIds":["$draftId"],"duplicateIds":[],"errors":[]}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"id":"cat_food","name":"Food & Dining","iconKey":"restaurant","colorHex":"#FF6B6B","isSystem":true,"sortOrder":10}]"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""[]""")
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"items":[],"serverTime":"2026-11-26T17:00:00Z","hasMore":false}"""
            )
        )

        expenseRepository.syncOutboxAndPull()

        assertThat(db.expenseDao().getPendingOutboxCount()).isEqualTo(0)
        val stored = db.expenseDao().getById(draftId)!!
        assertThat(stored.syncState).isEqualTo(ExpenseSyncState.SYNCED)
        assertThat(stored.rawSmsBody).isEqualTo(sms.body)

        val batchReq = server.takeRequest()
        assertThat(batchReq.path).isEqualTo("/api/v1/expenses/batch")
        val uploadedJson = batchReq.body.readUtf8()
        assertThat(uploadedJson).doesNotContain("rawSmsBody")
        assertThat(uploadedJson).doesNotContain("Avl Bal")
        assertThat(uploadedJson).doesNotContain("431298765432")
    }

    @Test
    fun pullingNewBackendRuleAutomaticallyConvertsMatchingUnparsedSmsIntoDraft() = runTest {
        val kotakSms = RawSms(
            sender = "JD-KOTAKB-S",
            body = "Money transferred Rs.750.00 via Kotak NetBanking Ref 999888777666",
            receivedAtMillis = 1_732_630_020_000L
        )
        val initialSummary = ingestUseCase(listOf(kotakSms), "SMS_LIVE")
        assertThat(initialSummary.unparsedCreated).isEqualTo(1)
        assertThat(db.unparsedSmsDao().observePendingOrReportedCount().first()).isEqualTo(1)
        assertThat(db.expenseDao().observeDraftCount().first()).isEqualTo(0)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "latestVersion": 19,
                  "rules": [
                    {
                      "ruleKey": "kotak_netbanking_v1",
                      "bankName": "KOTAK",
                      "tier": "BANK_TEMPLATE",
                      "senderPattern": "(?i).*KOTAK.*",
                      "bodyPattern": "(?i)money\\s+transferred\\s+(?:rs\\.?|inr|₹)\\s*(?P<amount>[0-9,]+(?:\\.[0-9]{1,2})?)\\s+via\\s+(?P<merchant>[a-z0-9._-]+(?:\\s+[a-z0-9._-]+){0,2})",
                      "directionDefault": "DEBIT",
                      "instrumentType": "BANK_ACCOUNT",
                      "priority": 10,
                      "version": 19,
                      "isActive": true,
                      "sourceReportId": "rep-123"
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val outcome = ruleRepository.syncRulesAndReprocess()

        assertThat(outcome.syncedRulesCount).isEqualTo(1)
        assertThat(outcome.resolvedUnparsedCount).isEqualTo(1)
        assertThat(outcome.latestVersion).isEqualTo(19L)

        assertThat(db.unparsedSmsDao().observePendingOrReportedCount().first()).isEqualTo(0)
        val unparsedRow = db.unparsedSmsDao().getAllForTest().single()
        assertThat(unparsedRow.status).isEqualTo(UnparsedSmsStatus.RESOLVED_BY_RULE)

        val drafts = db.expenseDao().observeDrafts().first()
        assertThat(drafts).hasSize(1)
        assertThat(drafts[0].amountPaise).isEqualTo(75_000L)
        assertThat(drafts[0].parserRuleKey).isEqualTo("kotak_netbanking_v1")
        assertThat(drafts[0].syncState).isEqualTo(ExpenseSyncState.PENDING_CREATE)
    }

    @Test
    fun reportedUnparsedSmsTriggersVerifyFailedOncePerRulesVersionWhenStillUnparsed() = runTest {
        val kotakSms = RawSms(
            sender = "JD-KOTAKB-S",
            body = "Money transferred Rs.750.00 via Kotak NetBanking Ref 999888777666",
            receivedAtMillis = 1_732_630_020_000L
        )
        ingestUseCase(listOf(kotakSms), "SMS_LIVE")
        val unparsedItem = db.unparsedSmsDao().getPendingOrReported().single()
        syncPreferences.setLocalRulesVersion(18L)

        server.enqueue(
            MockResponse().setResponseCode(202).setBody(
                """{"reportId":"rep-123","status":"OPEN","occurrenceCount":1}"""
            )
        )
        val reportResult = expenseRepository.reportUnparsedFormat(unparsedItem.id, unparsedItem.maskedBody)
        assertThat(reportResult.isSuccess).isTrue()

        val afterReport = db.unparsedSmsDao().getById(unparsedItem.id)!!
        assertThat(afterReport.status).isEqualTo(UnparsedSmsStatus.REPORTED)
        assertThat(afterReport.remoteReportId).isEqualTo("rep-123")
        assertThat(afterReport.reportedAtRulesVersion).isEqualTo(18L)

        // Consume POST /api/v1/unparsed-reports
        server.takeRequest()

        // Sync new rule version 19 that does NOT match this Kotak SMS -> verify-failed should be called once
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "latestVersion": 19,
                  "rules": [
                    {
                      "ruleKey": "ai_kotak_broken_v1",
                      "bankName": "KOTAK",
                      "tier": "BANK_TEMPLATE",
                      "senderPattern": "(?i).*KOTAK.*",
                      "bodyPattern": "(?i)nonmatching\\s+(?P<amount>[0-9]+)\\s+(?P<merchant>[a-z]+)",
                      "directionDefault": "DEBIT",
                      "instrumentType": "BANK_ACCOUNT",
                      "priority": 40,
                      "version": 19,
                      "isActive": true,
                      "sourceReportId": "rep-123"
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"reportId":"rep-123","status":"NEEDS_ADMIN_REVIEW","clientVerifyFailures":1,"deactivatedRuleKey":null}"""
            )
        )

        val outcome = ruleRepository.syncRulesAndReprocess()
        assertThat(outcome.resolvedUnparsedCount).isEqualTo(0)
        assertThat(outcome.latestVersion).isEqualTo(19L)

        val rulesReq = server.takeRequest()
        assertThat(rulesReq.path).isEqualTo("/api/v1/rules?sinceVersion=18")

        val verifyFailedReq = server.takeRequest()
        assertThat(verifyFailedReq.path).isEqualTo("/api/v1/unparsed-reports/rep-123/verify-failed")
        val verifyBody = verifyFailedReq.body.readUtf8()
        assertThat(verifyBody).contains(""""clientRulesVersion":19""")
        assertThat(verifyBody).contains(""""failureReason":"NO_MATCHING_RULE"""")

        val afterVerify = db.unparsedSmsDao().getById(unparsedItem.id)!!
        assertThat(afterVerify.verifyFailedAtRulesVersion).isEqualTo(19L)

        // Calling reprocess again at same version 19 must NOT send a duplicate verify-failed call
        reprocessUseCase()
        assertThat(server.requestCount).isEqualTo(3)
    }

    @Test
    fun lowConfidenceGenericDraftSubmitsMaskedFormatReport() = runTest {
        val genericSms = RawSms(
            sender = "AD-ONECARD",
            body = "Rs.1,299.00 spent on Credit Card ending 9900 at Nykaa on 26-11-26",
            receivedAtMillis = 1_732_630_020_000L
        )
        val summary = ingestUseCase(listOf(genericSms), "SMS_LIVE")
        val draft = summary.createdDrafts.single()
        assertThat(draft.parseConfidence).isEqualTo("LOW")

        server.enqueue(
            MockResponse().setResponseCode(202).setBody(
                """{"reportId":"rep-low-1","status":"OPEN","occurrenceCount":1}"""
            )
        )

        val res = expenseRepository.reportLowConfidenceDraftFormat(draft.id, "Rs.8,888.88 spent on Credit Card ending 0000 at Nykaa on 11-01-25")
        assertThat(res.isSuccess).isTrue()

        val req = server.takeRequest()
        assertThat(req.path).isEqualTo("/api/v1/unparsed-reports")
        assertThat(req.body.readUtf8()).contains(""""failureReason":"LOW_CONFIDENCE_GENERIC"""")
    }

    @Test
    fun crossDeviceDuplicateFingerprintReconcilesLocalIdAndAllowsSubsequentPatch() = runTest {
        val sms = RawSms(
            sender = "VM-ICICIB",
            body = "ICICI Bank Acct XX9012 debited for Rs 540.00 on 26-Nov-26 towards UPI/P2M/431298765432/Swiggy",
            receivedAtMillis = 1_732_630_020_000L
        )
        val summary = ingestUseCase(listOf(sms), "SMS_LIVE")
        val clientId = summary.createdDrafts.single().id
        val serverId = UUID.randomUUID().toString()

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"createdIds":[],"duplicateIds":["$clientId"],"errors":[],"duplicateServerIds":{"$clientId":"$serverId"}}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"id":"cat_food","name":"Food & Dining","iconKey":"restaurant","colorHex":"#FF6B6B","isSystem":true,"sortOrder":10}]"""
            )
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""[]"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"items":[],"serverTime":"2026-11-26T17:00:00Z","hasMore":false}"""
            )
        )

        expenseRepository.syncOutboxAndPull()

        assertThat(db.expenseDao().getById(clientId)).isNull()
        val reconciled = db.expenseDao().getById(serverId)!!
        assertThat(reconciled.syncState).isEqualTo(ExpenseSyncState.SYNCED)
        assertThat(reconciled.rawSmsBody).isEqualTo(sms.body)

        // Confirm locally and sync again -> PATCH targets serverId, not clientId
        expenseRepository.updateDraftStatus(serverId, "CONFIRMED")
        server.takeRequest() // batch
        server.takeRequest() // categories
        server.takeRequest() // merchant-rules
        server.takeRequest() // expenses

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "id":"$serverId",
                  "smsFingerprint":"${reconciled.smsFingerprint}",
                  "status":"CONFIRMED",
                  "source":"SMS_LIVE",
                  "amountPaise":54000,
                  "currency":"INR",
                  "direction":"DEBIT",
                  "merchant":"Swiggy",
                  "paymentInstrument":"ICICI ••9012",
                  "accountLast4":"9012",
                  "categoryId":"cat_food",
                  "occurredAt":"2026-11-26T14:07:00Z",
                  "parserRuleKey":"icici_upi_p2m_debit_v1",
                  "parseConfidence":"HIGH",
                  "notes":null,
                  "deleted":false,
                  "createdAt":"2026-11-26T14:07:00Z",
                  "updatedAt":"2026-11-26T17:05:00Z"
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"id":"cat_food","name":"Food & Dining","iconKey":"restaurant","colorHex":"#FF6B6B","isSystem":true,"sortOrder":10}]"""
            )
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""[]"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"items":[],"serverTime":"2026-11-26T17:06:00Z","hasMore":false}"""
            )
        )

        expenseRepository.syncOutboxAndPull()

        val patchReq = server.takeRequest()
        assertThat(patchReq.method).isEqualTo("PATCH")
        assertThat(patchReq.path).isEqualTo("/api/v1/expenses/$serverId")
        assertThat(db.expenseDao().getById(serverId)!!.syncState).isEqualTo(ExpenseSyncState.SYNCED)
    }

    @Test
    fun incrementalPullReconcilesPendingCreateWithMatchingSmsFingerprint() = runTest {
        val sms = RawSms(
            sender = "VM-ICICIB",
            body = "ICICI Bank Acct XX9012 debited for Rs 540.00 on 26-Nov-26 towards UPI/P2M/431298765432/Swiggy",
            receivedAtMillis = 1_732_630_020_000L
        )
        val summary = ingestUseCase(listOf(sms), "SMS_LIVE")
        val localDraft = summary.createdDrafts.single()
        val serverId = UUID.randomUUID().toString()

        // Step 1 stops early on an error before pushing this row; Step 5 pulls the same SMS from server
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"createdIds":[],"duplicateIds":[],"errors":[{"id":"${localDraft.id}","code":"TEMP","message":"retry"}]}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"id":"cat_food","name":"Food & Dining","iconKey":"restaurant","colorHex":"#FF6B6B","isSystem":true,"sortOrder":10}]"""
            )
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""[]"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "items": [{
                    "id":"$serverId",
                    "smsFingerprint":"${localDraft.smsFingerprint}",
                    "status":"CONFIRMED",
                    "source":"SMS_LIVE",
                    "amountPaise":54000,
                    "currency":"INR",
                    "direction":"DEBIT",
                    "merchant":"Swiggy",
                    "paymentInstrument":"ICICI ••9012",
                    "accountLast4":"9012",
                    "categoryId":"cat_food",
                    "occurredAt":"2026-11-26T14:07:00Z",
                    "parserRuleKey":"icici_upi_p2m_debit_v1",
                    "parseConfidence":"HIGH",
                    "notes":null,
                    "deleted":false,
                    "createdAt":"2026-11-26T14:07:00Z",
                    "updatedAt":"2026-11-26T17:05:00Z"
                  }],
                  "serverTime":"2026-11-26T17:06:00Z",
                  "hasMore":false
                }
                """.trimIndent()
            )
        )

        expenseRepository.syncOutboxAndPull()

        assertThat(db.expenseDao().getById(localDraft.id)).isNull()
        val adopted = db.expenseDao().getById(serverId)!!
        assertThat(adopted.status).isEqualTo("CONFIRMED")
        assertThat(adopted.syncState).isEqualTo(ExpenseSyncState.SYNCED)
        assertThat(adopted.rawSmsBody).isEqualTo(sms.body)
    }

    @Test
    fun manualExpenseWithRememberMerchantRuleSendsFlagAndPreservesRuleAcrossSync() = runTest {
        databaseSeeder.ensureSeeded()
        val saved = expenseRepository.saveOrUpdateExpense(
            existingId = null,
            amountPaise = 42_000L,
            merchant = "Third Wave Coffee",
            categoryId = "cat_food",
            occurredAtEpochMs = 1_732_630_020_000L,
            paymentInstrument = "UPI",
            notes = null,
            status = "CONFIRMED",
            rememberMerchantCategory = true
        )

        // First verify CategoryRepository.syncFromRemote() pushes pending local user rule and keeps it synced
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"id":"cat_food","name":"Food & Dining","iconKey":"restaurant","colorHex":"#FF6B6B","isSystem":true,"sortOrder":10}]"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"id":"remote-user-rule-1","keyword":"third wave coffee","categoryId":"cat_food","priority":10,"isUserOverride":true,"updatedAt":"2026-11-26T17:00:00Z"}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"id":"global-1","keyword":"swiggy","categoryId":"cat_food","priority":100,"isUserOverride":false,"updatedAt":"2026-11-26T10:00:00Z"},{"id":"remote-user-rule-1","keyword":"third wave coffee","categoryId":"cat_food","priority":10,"isUserOverride":true,"updatedAt":"2026-11-26T17:00:00Z"}]"""
            )
        )
        categoryRepository.syncFromRemote()
        assertThat(db.merchantRuleDao().getAll().any {
            it.isUserOverride && it.keyword == "third wave coffee" && it.categoryId == "cat_food"
        }).isTrue()
        server.takeRequest()
        server.takeRequest()
        server.takeRequest()

        // Now full syncOutboxAndPull sends rememberMerchantCategory=true on batch
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"createdIds":["${saved.id}"],"duplicateIds":[],"errors":[]}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"id":"cat_food","name":"Food & Dining","iconKey":"restaurant","colorHex":"#FF6B6B","isSystem":true,"sortOrder":10}]"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"id":"remote-user-rule-1","keyword":"third wave coffee","categoryId":"cat_food","priority":10,"isUserOverride":true,"updatedAt":"2026-11-26T17:00:00Z"}]"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"items":[],"serverTime":"2026-11-26T17:01:00Z","hasMore":false}"""
            )
        )

        expenseRepository.syncOutboxAndPull()

        val batchReq = server.takeRequest()
        assertThat(batchReq.body.readUtf8()).contains(""""rememberMerchantCategory":true""")
        assertThat(db.merchantRuleDao().getAll().any {
            it.isUserOverride && it.keyword == "third wave coffee" && it.categoryId == "cat_food"
        }).isTrue()
    }

    @Test
    fun deletingCustomCategoryRemovesLocalMerchantRulesReassignsExpensesAndEnqueuesSync() = runTest {
        databaseSeeder.ensureSeeded()
        val customCatId = "cat_coffee_custom"
        db.categoryDao().upsertAll(
            listOf(
                LocalCategoryEntity(
                    id = customCatId,
                    name = "Coffee",
                    iconKey = "coffee",
                    colorHex = "#8D6E63",
                    isSystem = false,
                    sortOrder = 100
                )
            )
        )
        db.merchantRuleDao().upsert(
            LocalMerchantRuleEntity(
                id = "user_blue tokai",
                keyword = "blue tokai",
                categoryId = customCatId,
                priority = 10,
                isUserOverride = true,
                updatedAtEpochMs = 1_732_630_000_000L
            )
        )
        val expense = expenseRepository.saveOrUpdateExpense(
            existingId = null,
            amountPaise = 35_000L,
            merchant = "Blue Tokai",
            categoryId = customCatId,
            occurredAtEpochMs = 1_732_630_020_000L,
            paymentInstrument = "UPI",
            notes = null,
            status = "CONFIRMED",
            rememberMerchantCategory = false
        )
        db.expenseDao().markSynced(listOf(expense.id))

        server.enqueue(MockResponse().setResponseCode(204))
        val res = categoryRepository.deleteCustomCategory(customCatId)
        assertThat(res.isSuccess).isTrue()

        assertThat(db.categoryDao().getAll().none { it.id == customCatId }).isTrue()
        assertThat(db.merchantRuleDao().getAll().none { it.categoryId == customCatId }).isTrue()
        val reassigned = db.expenseDao().getById(expense.id)!!
        assertThat(reassigned.categoryId).isEqualTo("cat_other")
        assertThat(reassigned.syncState).isEqualTo(ExpenseSyncState.PENDING_UPDATE)

        val workInfos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork("one_time_expense_sync")
            .get()
        assertThat(workInfos).isNotEmpty()
        assertThat(workInfos.any {
            it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING
        }).isTrue()
    }

    private suspend fun com.tracker.mvp.data.local.dao.UnparsedSmsDao.getAllForTest() =
        listOfNotNull(
            db.openHelper.writableDatabase.query("SELECT id FROM unparsed_sms LIMIT 1").use { c ->
                if (c.moveToFirst()) getById(c.getString(0)) else null
            }
        )
}
