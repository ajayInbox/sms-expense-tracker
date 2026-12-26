package com.tracker.mvp.presentation.screens.analytics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tracker.mvp.data.repository.CategoryRepository
import com.tracker.mvp.data.repository.ExpenseRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

data class AnalyticsUiState(
    val range: AnalyticsRange = AnalyticsRange.ONE_MONTH,
    val periodOffset: Int = 0,
    val canGoNext: Boolean = false,
    val canGoPrevious: Boolean = false,
    val endMonth: YearMonth = YearMonth.now(),
    val trendMetric: AnalyticsTrendMetric = AnalyticsTrendMetric.SPENT,
    val selectedCategoryId: String? = null,
    val selectedBarIndex: Int? = null,
    val data: AnalyticsComputedData = AnalyticsComputedData(
        periodLabel = "",
        badgeLabel = "",
        totalTransactions = 0,
        totalOutflowPaise = 0L,
        totalCreditsPaise = 0L,
        netSpendPaise = 0L,
        transfersPaise = 0L,
        transfersCount = 0,
        previousOutflowPaise = 0L,
        averageLabel = "Daily Avg",
        averagePaise = 0L,
        trendSeries = emptyList(),
        categoryBreakdown = emptyList(),
        paymentMethods = emptyList(),
        topMerchants = emptyList(),
        recurringItems = emptyList(),
        estimatedMonthlyRecurringPaise = 0L
    )
)

private data class AnalyticsFilterState(
    val range: AnalyticsRange,
    val periodOffset: Int,
    val trendMetric: AnalyticsTrendMetric,
    val selectedCategoryId: String?,
    val selectedBarIndex: Int?,
    val nowMonth: YearMonth
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AnalyticsViewModel @Inject constructor(
    private val expenseRepository: ExpenseRepository,
    categoryRepository: CategoryRepository
) : ViewModel() {

    private val range = MutableStateFlow(AnalyticsRange.ONE_MONTH)
    private val periodOffset = MutableStateFlow(0)
    private val trendMetric = MutableStateFlow(AnalyticsTrendMetric.SPENT)
    private val selectedCategoryId = MutableStateFlow<String?>(null)
    private val selectedBarIndex = MutableStateFlow<Int?>(null)
    private val nowMonth = MutableStateFlow(YearMonth.now())

    private val filterState = combine(
        range,
        periodOffset,
        trendMetric,
        selectedCategoryId,
        selectedBarIndex,
        nowMonth
    ) { values ->
        AnalyticsFilterState(
            range = values[0] as AnalyticsRange,
            periodOffset = values[1] as Int,
            trendMetric = values[2] as AnalyticsTrendMetric,
            selectedCategoryId = values[3] as String?,
            selectedBarIndex = values[4] as Int?,
            nowMonth = values[5] as YearMonth
        )
    }

    private val windowFlow = combine(range, periodOffset, nowMonth) { r, offset, now ->
        AnalyticsWindow.forRange(r, offset, now)
    }

    private val windowExpensesFlow = windowFlow.flatMapLatest { window ->
        // Include previous comparison window AND 6-month lookback ending at window.endMonth for recurring detection
        val recurringStart = window.endMonth.minusMonths(5)
        val queryStart = minOf(window.prevStartMonth, recurringStart)
        expenseRepository.observeConfirmedForMonths(queryStart, window.endMonth)
    }

    val uiState: StateFlow<AnalyticsUiState> = combine(
        filterState,
        windowFlow,
        windowExpensesFlow,
        categoryRepository.observeCategories(),
        expenseRepository.observeEarliestConfirmedEpochMs()
    ) { filters, window, expenses, categories, earliestMs ->
        val zone = ZoneId.systemDefault()
        val data = AnalyticsCalculator.compute(
            expenses = expenses,
            categories = categories,
            range = filters.range,
            window = window,
            selectedCategoryId = filters.selectedCategoryId,
            today = LocalDate.now(zone),
            zoneId = zone
        )
        val validCatId = filters.selectedCategoryId?.takeIf { id ->
            data.categoryBreakdown.any { it.categoryId == id }
        }
        val effectiveData = if (validCatId != filters.selectedCategoryId) {
            AnalyticsCalculator.compute(
                expenses = expenses,
                categories = categories,
                range = filters.range,
                window = window,
                selectedCategoryId = validCatId,
                today = LocalDate.now(zone),
                zoneId = zone
            )
        } else {
            data
        }
        val validBarIdx = filters.selectedBarIndex?.takeIf { it in effectiveData.trendSeries.indices }
        val earliestMonth = earliestMs?.let { YearMonth.from(Instant.ofEpochMilli(it).atZone(zone)) }
        val canGoPrev = earliestMonth == null || window.startMonth.isAfter(earliestMonth)

        AnalyticsUiState(
            range = filters.range,
            periodOffset = filters.periodOffset,
            canGoNext = filters.periodOffset > 0,
            canGoPrevious = canGoPrev,
            endMonth = window.endMonth,
            trendMetric = filters.trendMetric,
            selectedCategoryId = validCatId,
            selectedBarIndex = validBarIdx,
            data = effectiveData
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AnalyticsUiState())

    fun onResume() {
        val current = YearMonth.now()
        if (nowMonth.value != current) {
            nowMonth.value = current
        }
    }

    fun selectRange(newRange: AnalyticsRange) {
        if (range.value == newRange) return
        range.value = newRange
        periodOffset.value = 0
        selectedBarIndex.value = null
    }

    fun previousPeriod() {
        periodOffset.value = periodOffset.value + 1
        selectedBarIndex.value = null
    }

    fun nextPeriod() {
        if (periodOffset.value > 0) {
            periodOffset.value = periodOffset.value - 1
            selectedBarIndex.value = null
        }
    }

    fun selectTrendMetric(metric: AnalyticsTrendMetric) {
        trendMetric.value = metric
    }

    fun toggleCategory(categoryId: String) {
        selectedCategoryId.value = if (selectedCategoryId.value == categoryId) null else categoryId
    }

    fun clearCategory() {
        selectedCategoryId.value = null
    }

    fun selectBar(index: Int?) {
        selectedBarIndex.value = if (index != null && selectedBarIndex.value == index) null else index
    }
}
