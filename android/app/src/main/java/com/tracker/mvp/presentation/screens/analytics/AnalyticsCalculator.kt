package com.tracker.mvp.presentation.screens.analytics

import com.tracker.mvp.data.local.entity.ExpenseDirection
import com.tracker.mvp.data.local.entity.LocalCategoryEntity
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class AnalyticsRange(val shortLabel: String, val monthCount: Int) {
    ONE_MONTH("1M", 1),
    THREE_MONTHS("3M", 3),
    SIX_MONTHS("6M", 6),
    ONE_YEAR("1Y", 12)
}

enum class AnalyticsTrendMetric {
    SPENT,
    CASHFLOW
}

enum class PaymentMethodBucket(val label: String) {
    UPI("UPI"),
    CREDIT_CARD("Credit Card"),
    BANK("Bank / NEFT"),
    CASH("Cash"),
    OTHER("Other / Manual")
}

data class AnalyticsSeriesPoint(
    val label: String,
    val fullLabel: String,
    val spentPaise: Long,
    val creditsPaise: Long,
    val transfersPaise: Long,
    val transactionCount: Int
)

data class AnalyticsCategoryItem(
    val categoryId: String,
    val category: LocalCategoryEntity?,
    val amountPaise: Long,
    val count: Int,
    val fraction: Float
)

data class AnalyticsInstrumentItem(
    val bucket: PaymentMethodBucket,
    val amountPaise: Long,
    val count: Int,
    val fraction: Float
)

data class AnalyticsMerchantItem(
    val merchant: String,
    val categoryId: String,
    val category: LocalCategoryEntity?,
    val amountPaise: Long,
    val count: Int,
    val fractionOfTop: Float
)

data class AnalyticsRecurringItem(
    val merchant: String,
    val categoryId: String,
    val category: LocalCategoryEntity?,
    val estimatedAmountPaise: Long,
    val typicalDayOfMonth: Int,
    val monthsSeen: Int,
    val paymentInstrumentLabel: String?
)

data class AnalyticsWindow(
    val startMonth: YearMonth,
    val endMonth: YearMonth,
    val prevStartMonth: YearMonth,
    val prevEndMonth: YearMonth
) {
    companion object {
        fun forRange(range: AnalyticsRange, periodOffset: Int, nowMonth: YearMonth): AnalyticsWindow {
            val safeOffset = periodOffset.coerceAtLeast(0)
            val endMonth = nowMonth.minusMonths((safeOffset * range.monthCount).toLong())
            val startMonth = endMonth.minusMonths((range.monthCount - 1).toLong())
            val prevEndMonth = startMonth.minusMonths(1)
            val prevStartMonth = prevEndMonth.minusMonths((range.monthCount - 1).toLong())
            return AnalyticsWindow(
                startMonth = startMonth,
                endMonth = endMonth,
                prevStartMonth = prevStartMonth,
                prevEndMonth = prevEndMonth
            )
        }
    }
}

data class AnalyticsComputedData(
    val periodLabel: String,
    val badgeLabel: String,
    val totalTransactions: Int,
    val totalOutflowPaise: Long,
    val totalCreditsPaise: Long,
    val netSpendPaise: Long,
    val transfersPaise: Long,
    val transfersCount: Int,
    val previousOutflowPaise: Long,
    val averageLabel: String,
    val averagePaise: Long,
    val trendSeries: List<AnalyticsSeriesPoint>,
    val categoryBreakdown: List<AnalyticsCategoryItem>,
    val paymentMethods: List<AnalyticsInstrumentItem>,
    val topMerchants: List<AnalyticsMerchantItem>,
    val recurringItems: List<AnalyticsRecurringItem>,
    val estimatedMonthlyRecurringPaise: Long
)

object AnalyticsCalculator {
    private val MONTH_YEAR_FMT = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())
    private val SHORT_MONTH_YEAR_FMT = DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())
    private val SHORT_MONTH_FMT = DateTimeFormatter.ofPattern("MMM", Locale.getDefault())
    private val RECURRING_LOOKBACK_MONTHS = 6L
    private val GENERIC_MERCHANT_NAMES = setOf(
        "other",
        "unknown",
        "transfer",
        "self transfer",
        "upi",
        "payment",
        "expense",
        "cash",
        "atm"
    )
    private val RECURRING_FRIENDLY_CATEGORIES = setOf("cat_subscriptions", "cat_bills")

    fun compute(
        expenses: List<LocalExpenseEntity>,
        categories: List<LocalCategoryEntity>,
        range: AnalyticsRange,
        window: AnalyticsWindow,
        selectedCategoryId: String?,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): AnalyticsComputedData {
        val categoryById = categories.associateBy { it.id }

        val periodStartMs = window.startMonth.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val periodEndMs = window.endMonth.plusMonths(1).atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val prevStartMs = window.prevStartMonth.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val prevEndMs = window.prevEndMonth.plusMonths(1).atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()

        val activeExpenses = expenses.filter { !it.deleted && it.status == "CONFIRMED" }
        val inPeriod = activeExpenses.filter { it.occurredAtEpochMs in periodStartMs until periodEndMs }
        val inPrevPeriod = activeExpenses.filter { it.occurredAtEpochMs in prevStartMs until prevEndMs }

        val debits = inPeriod.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.DEBIT }
        val credits = inPeriod.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.CREDIT }
        val transfers = inPeriod.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.TRANSFER }
        val prevDebits = inPrevPeriod.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.DEBIT }

        val totalOutflow = debits.sumOf { it.amountPaise }
        val totalCredits = credits.sumOf { it.amountPaise }
        val netSpend = totalOutflow - totalCredits
        val transfersTotal = transfers.sumOf { it.amountPaise }
        val previousOutflow = prevDebits.sumOf { it.amountPaise }

        val (avgLabel, avgPaise) = if (range == AnalyticsRange.ONE_MONTH) {
            val divisor = if (window.endMonth == YearMonth.from(today)) {
                today.dayOfMonth.coerceAtLeast(1)
            } else {
                window.endMonth.lengthOfMonth()
            }
            "Daily Avg" to (totalOutflow / divisor)
        } else {
            "Monthly Avg" to (totalOutflow / range.monthCount)
        }

        val trendSeries = buildTrendSeries(inPeriod, range, window, zoneId)
        val categoryBreakdown = buildCategoryBreakdown(debits, totalOutflow, categoryById)
        val paymentMethods = buildInstrumentBreakdown(debits, totalOutflow)
        val topMerchants = buildTopMerchants(debits, selectedCategoryId, categoryById)

        val recurringStart = window.endMonth.minusMonths(RECURRING_LOOKBACK_MONTHS - 1)
        val recurringStartMs = recurringStart.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val recurringCandidates = activeExpenses.filter {
            it.occurredAtEpochMs in recurringStartMs until periodEndMs &&
                ExpenseDirection.normalize(it.direction) == ExpenseDirection.DEBIT
        }
        val recurringItems = detectRecurring(recurringCandidates, categoryById, zoneId)

        val badgeLabel = when (range) {
            AnalyticsRange.ONE_MONTH -> window.endMonth.format(SHORT_MONTH_YEAR_FMT)
            AnalyticsRange.ONE_YEAR -> {
                if (window.startMonth.year == window.endMonth.year) {
                    "${window.endMonth.year}"
                } else {
                    "${window.startMonth.format(SHORT_MONTH_YEAR_FMT)} – ${window.endMonth.format(SHORT_MONTH_YEAR_FMT)}"
                }
            }
            else -> "${window.startMonth.format(SHORT_MONTH_FMT)} – ${window.endMonth.format(SHORT_MONTH_YEAR_FMT)}"
        }

        val periodLabel = when (range) {
            AnalyticsRange.ONE_MONTH -> window.endMonth.format(MONTH_YEAR_FMT)
            else -> badgeLabel
        }

        return AnalyticsComputedData(
            periodLabel = periodLabel,
            badgeLabel = badgeLabel,
            totalTransactions = inPeriod.size,
            totalOutflowPaise = totalOutflow,
            totalCreditsPaise = totalCredits,
            netSpendPaise = netSpend,
            transfersPaise = transfersTotal,
            transfersCount = transfers.size,
            previousOutflowPaise = previousOutflow,
            averageLabel = avgLabel,
            averagePaise = avgPaise,
            trendSeries = trendSeries,
            categoryBreakdown = categoryBreakdown,
            paymentMethods = paymentMethods,
            topMerchants = topMerchants,
            recurringItems = recurringItems,
            estimatedMonthlyRecurringPaise = recurringItems.sumOf { it.estimatedAmountPaise }
        )
    }

    fun classifyPaymentMethod(rawInstrument: String?): PaymentMethodBucket {
        val value = rawInstrument?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (value.isEmpty()) return PaymentMethodBucket.OTHER
        return when {
            "upi" in value -> PaymentMethodBucket.UPI
            "credit" in value || "card" in value -> PaymentMethodBucket.CREDIT_CARD
            "cash" in value -> PaymentMethodBucket.CASH
            "bank" in value || "neft" in value || "imps" in value || "rtgs" in value ||
                "account" in value || "a/c" in value || "netbanking" in value -> PaymentMethodBucket.BANK
            else -> PaymentMethodBucket.OTHER
        }
    }

    private fun buildTrendSeries(
        inPeriod: List<LocalExpenseEntity>,
        range: AnalyticsRange,
        window: AnalyticsWindow,
        zoneId: ZoneId
    ): List<AnalyticsSeriesPoint> {
        if (range == AnalyticsRange.ONE_MONTH) {
            val month = window.endMonth
            val monthLen = month.lengthOfMonth()
            val bucketCount = if (monthLen > 28) 5 else 4
            val spent = LongArray(bucketCount)
            val credits = LongArray(bucketCount)
            val transfers = LongArray(bucketCount)
            val counts = IntArray(bucketCount)
            for (expense in inPeriod) {
                val day = Instant.ofEpochMilli(expense.occurredAtEpochMs).atZone(zoneId).dayOfMonth
                val idx = ((day - 1) / 7).coerceIn(0, bucketCount - 1)
                counts[idx]++
                when (ExpenseDirection.normalize(expense.direction)) {
                    ExpenseDirection.DEBIT -> spent[idx] += expense.amountPaise
                    ExpenseDirection.CREDIT -> credits[idx] += expense.amountPaise
                    ExpenseDirection.TRANSFER -> transfers[idx] += expense.amountPaise
                }
            }
            return (0 until bucketCount).map { idx ->
                val startDay = idx * 7 + 1
                val endDay = minOf((idx + 1) * 7, monthLen)
                val shortMonth = month.format(SHORT_MONTH_FMT)
                AnalyticsSeriesPoint(
                    label = "W${idx + 1}",
                    fullLabel = "W${idx + 1} ($startDay–$endDay $shortMonth)",
                    spentPaise = spent[idx],
                    creditsPaise = credits[idx],
                    transfersPaise = transfers[idx],
                    transactionCount = counts[idx]
                )
            }
        }

        val byMonth = inPeriod.groupBy {
            YearMonth.from(Instant.ofEpochMilli(it.occurredAtEpochMs).atZone(zoneId))
        }
        val points = mutableListOf<AnalyticsSeriesPoint>()
        var cursor = window.startMonth
        while (!cursor.isAfter(window.endMonth)) {
            val items = byMonth[cursor].orEmpty()
            val spent = items.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.DEBIT }.sumOf { it.amountPaise }
            val credits = items.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.CREDIT }.sumOf { it.amountPaise }
            val transfers = items.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.TRANSFER }.sumOf { it.amountPaise }
            val shortLabel = if (range == AnalyticsRange.ONE_YEAR) {
                cursor.format(SHORT_MONTH_FMT).take(1)
            } else {
                cursor.format(SHORT_MONTH_FMT)
            }
            points.add(
                AnalyticsSeriesPoint(
                    label = shortLabel,
                    fullLabel = cursor.format(SHORT_MONTH_YEAR_FMT),
                    spentPaise = spent,
                    creditsPaise = credits,
                    transfersPaise = transfers,
                    transactionCount = items.size
                )
            )
            cursor = cursor.plusMonths(1)
        }
        return points
    }

    private fun buildCategoryBreakdown(
        debits: List<LocalExpenseEntity>,
        totalOutflow: Long,
        categoryById: Map<String, LocalCategoryEntity>
    ): List<AnalyticsCategoryItem> {
        if (debits.isEmpty()) return emptyList()
        return debits.groupBy { it.categoryId }
            .entries
            .map { (catId, items) ->
                val sum = items.sumOf { it.amountPaise }
                AnalyticsCategoryItem(
                    categoryId = catId,
                    category = categoryById[catId],
                    amountPaise = sum,
                    count = items.size,
                    fraction = if (totalOutflow > 0L) (sum.toFloat() / totalOutflow.toFloat()).coerceIn(0f, 1f) else 0f
                )
            }
            .sortedByDescending { it.amountPaise }
    }

    private fun buildInstrumentBreakdown(
        debits: List<LocalExpenseEntity>,
        totalOutflow: Long
    ): List<AnalyticsInstrumentItem> {
        if (debits.isEmpty()) return emptyList()
        return debits.groupBy { classifyPaymentMethod(it.paymentInstrument) }
            .entries
            .map { (bucket, items) ->
                val sum = items.sumOf { it.amountPaise }
                AnalyticsInstrumentItem(
                    bucket = bucket,
                    amountPaise = sum,
                    count = items.size,
                    fraction = if (totalOutflow > 0L) (sum.toFloat() / totalOutflow.toFloat()).coerceIn(0f, 1f) else 0f
                )
            }
            .sortedByDescending { it.amountPaise }
    }

    private fun buildTopMerchants(
        debits: List<LocalExpenseEntity>,
        selectedCategoryId: String?,
        categoryById: Map<String, LocalCategoryEntity>
    ): List<AnalyticsMerchantItem> {
        val scoped = if (selectedCategoryId != null) {
            debits.filter { it.categoryId == selectedCategoryId }
        } else {
            debits
        }
        if (scoped.isEmpty()) return emptyList()
        val grouped = scoped.groupBy { it.merchant.trim().lowercase(Locale.ROOT) }
            .values
            .map { items ->
                val total = items.sumOf { it.amountPaise }
                val latest = items.maxByOrNull { it.occurredAtEpochMs } ?: items.first()
                val dominantCatId = items.groupingBy { it.categoryId }.eachCount().maxByOrNull { it.value }?.key
                    ?: latest.categoryId
                Triple(latest.merchant.trim(), dominantCatId, Pair(total, items.size))
            }
            .sortedByDescending { it.third.first }
            .take(6)

        val maxAmount = grouped.firstOrNull()?.third?.first ?: 0L
        return grouped.map { (merchantName, catId, amountAndCount) ->
            AnalyticsMerchantItem(
                merchant = merchantName,
                categoryId = catId,
                category = categoryById[catId],
                amountPaise = amountAndCount.first,
                count = amountAndCount.second,
                fractionOfTop = if (maxAmount > 0L) {
                    (amountAndCount.first.toFloat() / maxAmount.toFloat()).coerceIn(0.08f, 1f)
                } else {
                    0f
                }
            )
        }
    }

    private fun detectRecurring(
        debits: List<LocalExpenseEntity>,
        categoryById: Map<String, LocalCategoryEntity>,
        zoneId: ZoneId
    ): List<AnalyticsRecurringItem> {
        if (debits.isEmpty()) return emptyList()

        return debits.groupBy { it.merchant.trim().lowercase(Locale.ROOT) }
            .mapNotNull { (normMerchant, items) ->
                if (normMerchant.length < 2 || normMerchant in GENERIC_MERCHANT_NAMES) return@mapNotNull null

                val byMonth = items.groupBy {
                    YearMonth.from(Instant.ofEpochMilli(it.occurredAtEpochMs).atZone(zoneId))
                }
                // Ignore frequent habitual spending (e.g. food delivery ordered many times every month)
                if (byMonth.values.any { it.size > 2 }) return@mapNotNull null

                val monthCount = byMonth.size
                val dominantCatId = items.groupingBy { it.categoryId }.eachCount().maxByOrNull { it.value }?.key
                    ?: items.first().categoryId
                val isRecurringCategory = dominantCatId in RECURRING_FRIENDLY_CATEGORIES
                val minMonths = if (isRecurringCategory) 2 else 3
                if (monthCount < minMonths) return@mapNotNull null

                // Compare single-month spend (largest txn if 2 in same month, otherwise the sole txn)
                val monthlyAmounts = byMonth.values.map { monthItems ->
                    monthItems.maxOf { it.amountPaise }
                }.sorted()
                val median = monthlyAmounts[monthlyAmounts.size / 2]
                if (median <= 0L) return@mapNotNull null

                val maxDeviation = monthlyAmounts.maxOf { abs(it - median).toDouble() / median.toDouble() }
                val maxAllowedDeviation = if (isRecurringCategory) 0.25 else 0.15
                if (maxDeviation > maxAllowedDeviation) return@mapNotNull null

                val latest = items.maxByOrNull { it.occurredAtEpochMs } ?: items.first()
                val avgDay = items.map {
                    Instant.ofEpochMilli(it.occurredAtEpochMs).atZone(zoneId).dayOfMonth
                }.average().roundToInt().coerceIn(1, 31)

                val bucket = classifyPaymentMethod(latest.paymentInstrument)
                val instrumentLabel = when {
                    !latest.paymentInstrument.isNullOrBlank() -> latest.paymentInstrument
                    bucket != PaymentMethodBucket.OTHER -> bucket.label
                    else -> null
                }

                AnalyticsRecurringItem(
                    merchant = latest.merchant.trim(),
                    categoryId = dominantCatId,
                    category = categoryById[dominantCatId],
                    estimatedAmountPaise = median,
                    typicalDayOfMonth = avgDay,
                    monthsSeen = monthCount,
                    paymentInstrumentLabel = instrumentLabel
                )
            }
            .sortedByDescending { it.estimatedAmountPaise }
            .take(8)
    }
}
