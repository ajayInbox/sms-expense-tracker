package com.tracker.mvp

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.tracker.mvp.data.local.AppDatabase
import com.tracker.mvp.data.local.entity.ExpenseSyncState
import com.tracker.mvp.data.local.entity.LocalCategoryEntity
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import com.tracker.mvp.data.worker.SmsBroadcastReceiver
import com.tracker.mvp.domain.usecase.ExportCsvUseCase
import com.tracker.parser.SmsPreFilter
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class P0SecurityRegressionTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun exportCsvNeutralizesFormulaInjectionAndFallsBackToOtherCategoryName() = runTest {
        db.categoryDao().upsertAll(
            listOf(
                LocalCategoryEntity(
                    id = "cat_other",
                    name = "Other",
                    iconKey = "other",
                    colorHex = "#64748B",
                    isSystem = true,
                    sortOrder = 99
                )
            )
        )
        val zone = ZoneId.of("Asia/Kolkata")
        val occurredMs = LocalDate.of(2026, 12, 10).atStartOfDay(zone).plusHours(10).toInstant().toEpochMilli()
        db.expenseDao().upsert(
            LocalExpenseEntity(
                id = "exp-formula-1",
                smsFingerprint = null,
                status = "CONFIRMED",
                source = "MANUAL",
                amountPaise = 50000L,
                currency = "INR",
                direction = "DEBIT",
                merchant = "=HYPERLINK(\"https://evil.example\",\"Click\")",
                paymentInstrument = "+SUM(1,2)",
                accountLast4 = "1234",
                categoryId = "cat_missing_remote",
                occurredAtEpochMs = occurredMs,
                parserRuleKey = null,
                parseConfidence = "HIGH",
                notes = "   @cmd|'/c calc'",
                deleted = false,
                createdAtEpochMs = occurredMs,
                updatedAtEpochMs = occurredMs,
                rawSmsSender = null,
                rawSmsBody = null,
                syncState = ExpenseSyncState.SYNCED,
                syncError = null
            )
        )

        val csv = ExportCsvUseCase(db.expenseDao(), db.categoryDao())(
            startDate = LocalDate.of(2026, 12, 1),
            endDateInclusive = LocalDate.of(2026, 12, 31),
            zoneId = zone
        )

        assertThat(csv).contains("\"'=HYPERLINK(\"\"https://evil.example\"\",\"\"Click\"\")\"")
        assertThat(csv).contains("\"'+SUM(1,2)\"")
        assertThat(csv).contains("\"'   @cmd|'/c calc'\"")
        assertThat(csv).contains(",\"Other\",")
        assertThat(csv).doesNotContain("cat_missing_remote")
    }

    @Test
    fun smsBroadcastReceiverDropsOtpsPersonalNumbersAndOversizedPayloads() {
        // OTP dropped before WorkManager DB write
        assertThat(
            SmsBroadcastReceiver.shouldEnqueueSms("AD-HDFCBK", "123456 is your OTP for Rs.500.00 txn at Amazon")
        ).isFalse()

        // International and parenthesized personal numbers dropped
        assertThat(
            SmsBroadcastReceiver.shouldEnqueueSms("+14155550199", "Rs.500.00 debited from A/c XX1234")
        ).isFalse()
        assertThat(
            SmsBroadcastReceiver.shouldEnqueueSms("(+91) 98765-43210", "Rs.500.00 debited from A/c XX1234")
        ).isFalse()
        assertThat(
            SmsPreFilter.evaluate("(+91) 98765 43210", "Rs.500.00 debited from A/c XX1234")
        ).isEqualTo(SmsPreFilter.PreFilterResult.Ignored("PERSONAL_NUMBER"))

        // Oversized (> 4096 UTF-8 bytes) payload dropped to avoid WorkManager 10 KB crash
        val oversized = "Rs.500.00 debited from A/c XX1234 " + "x".repeat(SmsBroadcastReceiver.MAX_BODY_BYTES)
        assertThat(SmsBroadcastReceiver.shouldEnqueueSms("AD-HDFCBK", oversized)).isFalse()

        // Legitimate bank alert passes through
        assertThat(
            SmsBroadcastReceiver.shouldEnqueueSms(
                "AD-HDFCBK",
                "Rs.500.00 debited from A/c XX1234 to Swiggy on 10-12-26"
            )
        ).isTrue()
    }
}
