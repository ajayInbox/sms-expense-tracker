package com.tracker.mvp

import com.google.common.truth.Truth.assertThat
import com.tracker.mvp.data.local.entity.ExpenseDirection
import com.tracker.mvp.data.local.entity.ExpenseSyncState
import com.tracker.mvp.data.local.entity.LocalCategoryEntity
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import com.tracker.mvp.presentation.screens.analytics.AnalyticsCalculator
import com.tracker.mvp.presentation.screens.analytics.AnalyticsRange
import com.tracker.mvp.presentation.screens.analytics.AnalyticsWindow
import com.tracker.mvp.presentation.screens.analytics.PaymentMethodBucket
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class AnalyticsCalculatorTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val categories = listOf(
        LocalCategoryEntity("cat_food", "Food & Dining", "restaurant", "#FF6B6B", true, 10),
        LocalCategoryEntity("cat_bills", "Bills & Recharge", "receipt_long", "#FFA07A", true, 40),
        LocalCategoryEntity("cat_subscriptions", "Subscriptions", "subscriptions", "#FD79A8", true, 70),
        LocalCategoryEntity("cat_transfers", "Transfers", "swap_horiz", "#74B9FF", true, 80),
        LocalCategoryEntity("cat_other", "Other", "category", "#B2BEC3", true, 90)
    )

    @Test
    fun windowComputesExpectedNonOverlappingComparisonRanges() {
        val now = YearMonth.of(2026, 12)
        val w1 = AnalyticsWindow.forRange(AnalyticsRange.ONE_MONTH, 0, now)
        assertThat(w1.startMonth).isEqualTo(YearMonth.of(2026, 12))
        assertThat(w1.endMonth).isEqualTo(YearMonth.of(2026, 12))
        assertThat(w1.prevStartMonth).isEqualTo(YearMonth.of(2026, 11))
        assertThat(w1.prevEndMonth).isEqualTo(YearMonth.of(2026, 11))

        val w3 = AnalyticsWindow.forRange(AnalyticsRange.THREE_MONTHS, 1, now)
        assertThat(w3.startMonth).isEqualTo(YearMonth.of(2026, 7))
        assertThat(w3.endMonth).isEqualTo(YearMonth.of(2026, 9))
        assertThat(w3.prevStartMonth).isEqualTo(YearMonth.of(2026, 4))
        assertThat(w3.prevEndMonth).isEqualTo(YearMonth.of(2026, 6))
    }

    @Test
    fun computeExcludesDraftIgnoredDeletedAndTransfersFromSpendAndCredits() {
        val dec = YearMonth.of(2026, 12)
        val window = AnalyticsWindow.forRange(AnalyticsRange.ONE_MONTH, 0, dec)
        val expenses = listOf(
            expense("d1", dec, 2, 100_000L, ExpenseDirection.DEBIT, "Swiggy", "cat_food", "UPI"),
            expense("d2", dec, 10, 50_000L, ExpenseDirection.DEBIT, "Airtel", "cat_bills", "HDFC Credit Card"),
            expense("c1", dec, 12, 20_000L, ExpenseDirection.CREDIT, "Cashback", "cat_other", "UPI"),
            expense("t1", dec, 15, 500_000L, ExpenseDirection.TRANSFER, "Self Transfer", "cat_transfers", "Bank Account"),
            expense("draft1", dec, 16, 90_000L, ExpenseDirection.DEBIT, "DraftItem", "cat_food", "UPI", status = "DRAFT"),
            expense("ign1", dec, 17, 90_000L, ExpenseDirection.DEBIT, "IgnoredItem", "cat_food", "UPI", status = "IGNORED"),
            expense("del1", dec, 18, 90_000L, ExpenseDirection.DEBIT, "DeletedItem", "cat_food", "UPI", deleted = true),
            // Previous month debit & transfer (transfer must not affect previousOutflowPaise)
            expense("prevD", YearMonth.of(2026, 11), 5, 200_000L, ExpenseDirection.DEBIT, "Rent", "cat_bills", "NEFT"),
            expense("prevT", YearMonth.of(2026, 11), 6, 400_000L, ExpenseDirection.TRANSFER, "Sweep", "cat_transfers", "Bank")
        )

        val result = AnalyticsCalculator.compute(
            expenses = expenses,
            categories = categories,
            range = AnalyticsRange.ONE_MONTH,
            window = window,
            selectedCategoryId = null,
            today = LocalDate.of(2026, 12, 15),
            zoneId = zone
        )

        assertThat(result.totalTransactions).isEqualTo(4) // 2 debits + 1 credit + 1 transfer
        assertThat(result.totalOutflowPaise).isEqualTo(150_000L)
        assertThat(result.totalCreditsPaise).isEqualTo(20_000L)
        assertThat(result.netSpendPaise).isEqualTo(130_000L)
        assertThat(result.transfersPaise).isEqualTo(500_000L)
        assertThat(result.transfersCount).isEqualTo(1)
        assertThat(result.previousOutflowPaise).isEqualTo(200_000L)
        assertThat(result.averageLabel).isEqualTo("Daily Avg")
        assertThat(result.averagePaise).isEqualTo(150_000L / 15)
        assertThat(result.trendSeries).hasSize(5) // Dec has 31 days -> W1..W5
        assertThat(result.categoryBreakdown.map { it.categoryId }).containsExactly("cat_food", "cat_bills").inOrder()
        assertThat(result.paymentMethods.map { it.bucket }).containsExactly(
            PaymentMethodBucket.UPI,
            PaymentMethodBucket.CREDIT_CARD
        ).inOrder()
    }

    @Test
    fun categoryFilterScopesTopMerchantsAndPaymentClassificationWorks() {
        val dec = YearMonth.of(2026, 12)
        val window = AnalyticsWindow.forRange(AnalyticsRange.ONE_MONTH, 0, dec)
        val expenses = listOf(
            expense("1", dec, 1, 80_000L, ExpenseDirection.DEBIT, "Swiggy", "cat_food", "UPI"),
            expense("2", dec, 2, 120_000L, ExpenseDirection.DEBIT, "Amazon", "cat_other", "Cash")
        )

        val filtered = AnalyticsCalculator.compute(
            expenses = expenses,
            categories = categories,
            range = AnalyticsRange.ONE_MONTH,
            window = window,
            selectedCategoryId = "cat_food",
            today = LocalDate.of(2026, 12, 20),
            zoneId = zone
        )
        assertThat(filtered.topMerchants.map { it.merchant }).containsExactly("Swiggy")
        assertThat(AnalyticsCalculator.classifyPaymentMethod("ICICI UPI")).isEqualTo(PaymentMethodBucket.UPI)
        assertThat(AnalyticsCalculator.classifyPaymentMethod("HDFC Credit Card ••4821")).isEqualTo(PaymentMethodBucket.CREDIT_CARD)
        assertThat(AnalyticsCalculator.classifyPaymentMethod("NEFT A/C 1234")).isEqualTo(PaymentMethodBucket.BANK)
        assertThat(AnalyticsCalculator.classifyPaymentMethod("Cash")).isEqualTo(PaymentMethodBucket.CASH)
        assertThat(AnalyticsCalculator.classifyPaymentMethod(null)).isEqualTo(PaymentMethodBucket.OTHER)
    }

    @Test
    fun recurringDetectionFindsSubscriptionsAndRentWhileSkippingHabitualAndNoisyMerchants() {
        val dec = YearMonth.of(2026, 12)
        val nov = YearMonth.of(2026, 11)
        val oct = YearMonth.of(2026, 10)
        val window = AnalyticsWindow.forRange(AnalyticsRange.THREE_MONTHS, 0, dec)

        val expenses = buildList {
            // Netflix: 2 months in cat_subscriptions -> detected
            add(expense("nf1", nov, 15, 64_900L, ExpenseDirection.DEBIT, "Netflix", "cat_subscriptions", "AutoPay UPI"))
            add(expense("nf2", dec, 15, 64_900L, ExpenseDirection.DEBIT, "Netflix", "cat_subscriptions", "AutoPay UPI"))
            // House Rent: 3 months in cat_other with exact same amount -> detected
            add(expense("r1", oct, 5, 1_350_000L, ExpenseDirection.DEBIT, "House Rent", "cat_other", "NEFT"))
            add(expense("r2", nov, 5, 1_350_000L, ExpenseDirection.DEBIT, "House Rent", "cat_other", "NEFT"))
            add(expense("r3", dec, 5, 1_350_000L, ExpenseDirection.DEBIT, "House Rent", "cat_other", "NEFT"))
            // Swiggy: 3 txns in a month -> habitual, must be excluded
            repeat(3) { i ->
                add(expense("sw_o_$i", oct, i + 1, 30_000L, ExpenseDirection.DEBIT, "Swiggy", "cat_food", "UPI"))
                add(expense("sw_n_$i", nov, i + 1, 30_000L, ExpenseDirection.DEBIT, "Swiggy", "cat_food", "UPI"))
                add(expense("sw_d_$i", dec, i + 1, 30_000L, ExpenseDirection.DEBIT, "Swiggy", "cat_food", "UPI"))
            }
            // Noisy merchant: >25% variance -> excluded
            add(expense("ns1", oct, 10, 50_000L, ExpenseDirection.DEBIT, "Electricity", "cat_bills", "UPI"))
            add(expense("ns2", nov, 10, 200_000L, ExpenseDirection.DEBIT, "Electricity", "cat_bills", "UPI"))
            // Generic transfer -> excluded
            add(expense("gt1", oct, 2, 500_000L, ExpenseDirection.DEBIT, "Self Transfer", "cat_other", "Bank"))
            add(expense("gt2", nov, 2, 500_000L, ExpenseDirection.DEBIT, "Self Transfer", "cat_other", "Bank"))
            add(expense("gt3", dec, 2, 500_000L, ExpenseDirection.DEBIT, "Self Transfer", "cat_other", "Bank"))
        }

        val result = AnalyticsCalculator.compute(
            expenses = expenses,
            categories = categories,
            range = AnalyticsRange.THREE_MONTHS,
            window = window,
            selectedCategoryId = null,
            today = LocalDate.of(2026, 12, 26),
            zoneId = zone
        )

        assertThat(result.recurringItems.map { it.merchant }).containsExactly("House Rent", "Netflix").inOrder()
        assertThat(result.estimatedMonthlyRecurringPaise).isEqualTo(1_414_900L)
        assertThat(result.averageLabel).isEqualTo("Monthly Avg")
        assertThat(result.trendSeries).hasSize(3)
    }

    @Test
    fun emptyPeriodProducesCleanZeroStateAndFourWeeksForFebNonLeapYear() {
        val feb = YearMonth.of(2026, 2)
        val window = AnalyticsWindow.forRange(AnalyticsRange.ONE_MONTH, 0, feb)
        val result = AnalyticsCalculator.compute(
            expenses = emptyList(),
            categories = categories,
            range = AnalyticsRange.ONE_MONTH,
            window = window,
            selectedCategoryId = null,
            today = LocalDate.of(2026, 2, 20),
            zoneId = zone
        )
        assertThat(result.totalTransactions).isEqualTo(0)
        assertThat(result.totalOutflowPaise).isEqualTo(0L)
        assertThat(result.trendSeries).hasSize(4) // 28-day February
        assertThat(result.categoryBreakdown).isEmpty()
        assertThat(result.paymentMethods).isEmpty()
        assertThat(result.topMerchants).isEmpty()
        assertThat(result.recurringItems).isEmpty()
    }

    private fun expense(
        id: String,
        month: YearMonth,
        day: Int,
        amountPaise: Long,
        direction: String,
        merchant: String,
        categoryId: String,
        instrument: String?,
        status: String = "CONFIRMED",
        deleted: Boolean = false
    ): LocalExpenseEntity {
        val ts = month.atDay(day).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        return LocalExpenseEntity(
            id = id,
            smsFingerprint = "fp_$id",
            status = status,
            source = "SMS_LIVE",
            amountPaise = amountPaise,
            currency = "INR",
            direction = direction,
            merchant = merchant,
            paymentInstrument = instrument,
            accountLast4 = null,
            categoryId = categoryId,
            occurredAtEpochMs = ts,
            parserRuleKey = null,
            parseConfidence = "HIGH",
            notes = null,
            deleted = deleted,
            createdAtEpochMs = ts,
            updatedAtEpochMs = ts,
            syncState = ExpenseSyncState.SYNCED
        )
    }
}
