package com.tracker.mvp.presentation.screens.home

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import com.tracker.mvp.data.local.entity.ExpenseDirection
import com.tracker.mvp.data.local.entity.LocalCategoryEntity
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.repository.CategoryRepository
import com.tracker.mvp.data.repository.ExpenseRepository
import com.tracker.mvp.data.worker.WorkScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

enum class SourceFilter {
    ALL,
    SMS,
    MANUAL
}

data class DayExpenseGroup(
    val date: LocalDate,
    val totalPaise: Long,
    val creditsPaise: Long = 0L,
    val transfersPaise: Long = 0L,
    val items: List<LocalExpenseEntity>
)

data class CategorySpendBreakdown(
    val category: LocalCategoryEntity?,
    val categoryId: String,
    val amountPaise: Long,
    val count: Int,
    val fraction: Float
)

data class ExpensesHomeUiState(
    val selectedMonth: YearMonth = YearMonth.now(),
    val availableMonths: List<YearMonth> = (0..11).map { YearMonth.now().minusMonths(it.toLong()) },
    val searchQuery: String = "",
    val selectedCategoryId: String? = null,
    val sourceFilter: SourceFilter = SourceFilter.ALL,
    val totalSpentPaise: Long = 0L,
    val totalCreditsPaise: Long = 0L,
    val totalTransfersPaise: Long = 0L,
    val unfilteredMonthTotalPaise: Long = 0L,
    val unfilteredMonthCreditsPaise: Long = 0L,
    val unfilteredMonthTransfersPaise: Long = 0L,
    val previousMonthTotalPaise: Long = 0L,
    val dailySparkline: List<Float> = emptyList(),
    val confirmedCount: Int = 0,
    val draftCount: Int = 0,
    val unparsedCount: Int = 0,
    val pendingOutboxCount: Int = 0,
    val syncErrorCount: Int = 0,
    val lastInboxSyncEpochMs: Long = 0L,
    val categories: List<LocalCategoryEntity> = emptyList(),
    val categoryBreakdown: List<CategorySpendBreakdown> = emptyList(),
    val recentExpenses: List<LocalExpenseEntity> = emptyList(),
    val groups: List<DayExpenseGroup> = emptyList(),
    val isRefreshing: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ExpensesHomeViewModel @Inject constructor(
    private val expenseRepository: ExpenseRepository,
    categoryRepository: CategoryRepository,
    syncPreferences: SyncPreferences,
    private val workScheduler: WorkScheduler,
    @ApplicationContext private val appContext: Context
) : ViewModel() {

    private val homeMonth = MutableStateFlow(YearMonth.now())
    private val selectedMonth = MutableStateFlow(homeMonth.value)
    private val searchQuery = MutableStateFlow("")
    private val selectedCategoryId = MutableStateFlow<String?>(null)
    private val sourceFilter = MutableStateFlow(SourceFilter.ALL)
    private val isRefreshing = MutableStateFlow(false)

    private val monthExpensesFlow = selectedMonth.flatMapLatest { month ->
        expenseRepository.observeConfirmedForMonth(month)
    }

    private val currentMonthExpensesFlow = homeMonth.flatMapLatest { month ->
        expenseRepository.observeConfirmedForMonth(month)
    }
    private val homePreviousMonthExpensesFlow = homeMonth.flatMapLatest { month ->
        expenseRepository.observeConfirmedForMonth(month.minusMonths(1))
    }

    val uiState: StateFlow<ExpensesHomeUiState> = combine(
        selectedMonth,
        searchQuery,
        selectedCategoryId,
        sourceFilter,
        monthExpensesFlow,
        homePreviousMonthExpensesFlow,
        currentMonthExpensesFlow,
        categoryRepository.observeCategories(),
        expenseRepository.observeDraftCount(),
        expenseRepository.observePendingUnparsedCount(),
        expenseRepository.observePendingOutboxCount(),
        expenseRepository.observeSyncErrorCount(),
        expenseRepository.observeEarliestConfirmedEpochMs(),
        syncPreferences.preferencesFlow,
        isRefreshing
    ) { values ->
        val month = values[0] as YearMonth
        val query = values[1] as String
        val catFilter = values[2] as String?
        val srcFilter = values[3] as SourceFilter
        @Suppress("UNCHECKED_CAST")
        val expenses = values[4] as List<LocalExpenseEntity>
        @Suppress("UNCHECKED_CAST")
        val prevExpenses = values[5] as List<LocalExpenseEntity>
        @Suppress("UNCHECKED_CAST")
        val currentMonthExpenses = values[6] as List<LocalExpenseEntity>
        @Suppress("UNCHECKED_CAST")
        val categories = values[7] as List<LocalCategoryEntity>
        val draftCount = values[8] as Int
        val unparsedCount = values[9] as Int
        val outboxCount = values[10] as Int
        val syncErrorCount = values[11] as Int
        val earliestConfirmedMs = values[12] as Long?
        val syncPrefs = values[13] as com.tracker.mvp.data.local.prefs.SyncPrefsSnapshot
        val refreshing = values[14] as Boolean

        val categoryNameById = categories.associate { it.id to it.name }
        val trimmedQuery = query.trim()

        val filtered = expenses.filter { item ->
            val matchesCat = catFilter == null || item.categoryId == catFilter
            val matchesSource = when (srcFilter) {
                SourceFilter.ALL -> true
                SourceFilter.SMS -> item.source.startsWith("SMS", ignoreCase = true)
                SourceFilter.MANUAL -> item.source.equals("MANUAL", ignoreCase = true)
            }
            val matchesQuery = trimmedQuery.isBlank() ||
                item.merchant.contains(trimmedQuery, ignoreCase = true) ||
                (categoryNameById[item.categoryId]?.contains(trimmedQuery, ignoreCase = true) == true)
            matchesCat && matchesSource && matchesQuery
        }

        val zone = ZoneId.systemDefault()
        val availableMonths = buildAvailableMonths(homeMonth.value, earliestConfirmedMs, month, zone)
        val grouped = filtered
            .groupBy { Instant.ofEpochMilli(it.occurredAtEpochMs).atZone(zone).toLocalDate() }
            .entries
            .sortedByDescending { it.key }
            .map { (date, items) ->
                DayExpenseGroup(
                    date = date,
                    totalPaise = items.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.DEBIT }.sumOf { it.amountPaise },
                    creditsPaise = items.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.CREDIT }.sumOf { it.amountPaise },
                    transfersPaise = items.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.TRANSFER }.sumOf { it.amountPaise },
                    items = items
                )
            }

        val currentMonthDebits = currentMonthExpenses.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.DEBIT }
        val currentMonthCredits = currentMonthExpenses.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.CREDIT }
        val currentMonthTransfers = currentMonthExpenses.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.TRANSFER }
        val prevMonthDebits = prevExpenses.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.DEBIT }
        val filteredDebits = filtered.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.DEBIT }
        val filteredCredits = filtered.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.CREDIT }
        val filteredTransfers = filtered.filter { ExpenseDirection.normalize(it.direction) == ExpenseDirection.TRANSFER }

        val sparkline = buildSparklinePoints(currentMonthDebits, homeMonth.value, zone)
        val currentMonthTotal = currentMonthDebits.sumOf { it.amountPaise }
        val currentMonthCreditsTotal = currentMonthCredits.sumOf { it.amountPaise }
        val currentMonthTransfersTotal = currentMonthTransfers.sumOf { it.amountPaise }
        val categoryById = categories.associateBy { it.id }
        val breakdown = currentMonthDebits
            .groupBy { it.categoryId }
            .entries
            .map { (catId, items) ->
                val sum = items.sumOf { it.amountPaise }
                CategorySpendBreakdown(
                    category = categoryById[catId],
                    categoryId = catId,
                    amountPaise = sum,
                    count = items.size,
                    fraction = if (currentMonthTotal > 0L) (sum.toFloat() / currentMonthTotal.toFloat()).coerceIn(0f, 1f) else 0f
                )
            }
            .sortedByDescending { it.amountPaise }

        ExpensesHomeUiState(
            selectedMonth = month,
            availableMonths = availableMonths,
            searchQuery = query,
            selectedCategoryId = catFilter,
            sourceFilter = srcFilter,
            totalSpentPaise = filteredDebits.sumOf { it.amountPaise },
            totalCreditsPaise = filteredCredits.sumOf { it.amountPaise },
            totalTransfersPaise = filteredTransfers.sumOf { it.amountPaise },
            unfilteredMonthTotalPaise = currentMonthTotal,
            unfilteredMonthCreditsPaise = currentMonthCreditsTotal,
            unfilteredMonthTransfersPaise = currentMonthTransfersTotal,
            previousMonthTotalPaise = prevMonthDebits.sumOf { it.amountPaise },
            dailySparkline = sparkline,
            confirmedCount = filtered.size,
            draftCount = draftCount,
            unparsedCount = unparsedCount,
            pendingOutboxCount = outboxCount,
            syncErrorCount = syncErrorCount,
            lastInboxSyncEpochMs = syncPrefs.lastInboxSyncEpochMs,
            categories = categories,
            categoryBreakdown = breakdown,
            recentExpenses = currentMonthExpenses.take(5),
            groups = grouped,
            isRefreshing = refreshing
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExpensesHomeUiState())

    private fun buildAvailableMonths(
        currentMonth: YearMonth,
        earliestConfirmedMs: Long?,
        selectedMonth: YearMonth,
        zone: ZoneId
    ): List<YearMonth> {
        val defaultStart = currentMonth.minusMonths(11)
        val earliestDataMonth = earliestConfirmedMs?.let {
            YearMonth.from(Instant.ofEpochMilli(it).atZone(zone))
        }
        val minMonth = listOfNotNull(defaultStart, earliestDataMonth, selectedMonth).minOrNull() ?: defaultStart
        val maxMonth = maxOf(currentMonth, selectedMonth)
        val months = mutableListOf<YearMonth>()
        var cursor = maxMonth
        while (!cursor.isBefore(minMonth)) {
            months.add(cursor)
            cursor = cursor.minusMonths(1)
        }
        return months
    }

    private fun buildSparklinePoints(
        expenses: List<LocalExpenseEntity>,
        month: YearMonth,
        zone: ZoneId
    ): List<Float> {
        if (expenses.isEmpty()) return emptyList()
        val dailyTotals = LongArray(month.lengthOfMonth())
        for (expense in expenses) {
            val day = Instant.ofEpochMilli(expense.occurredAtEpochMs).atZone(zone).dayOfMonth
            if (day in 1..dailyTotals.size) {
                dailyTotals[day - 1] += expense.amountPaise
            }
        }
        val cumulative = FloatArray(dailyTotals.size)
        var running = 0L
        for (i in dailyTotals.indices) {
            running += dailyTotals[i]
            cumulative[i] = running.toFloat()
        }
        val maxVal = cumulative.lastOrNull()?.takeIf { it > 0f } ?: return emptyList()
        // Sample down to ~8 points for a smooth sparkline
        val step = maxOf(1, cumulative.size / 8)
        val sampled = mutableListOf<Float>()
        for (i in cumulative.indices step step) {
            sampled.add(cumulative[i] / maxVal)
        }
        if (sampled.lastOrNull() != 1f) {
            sampled.add(1f)
        }
        return sampled
    }

    fun onResume() {
        val now = YearMonth.now()
        if (homeMonth.value != now) {
            homeMonth.value = now
        }
    }

    fun selectMonth(month: YearMonth) {
        selectedMonth.value = month
    }

    fun previousMonth() {
        selectedMonth.value = selectedMonth.value.minusMonths(1)
    }

    fun nextMonth() {
        selectedMonth.value = selectedMonth.value.plusMonths(1)
    }

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun selectCategory(categoryId: String?) {
        selectedCategoryId.value = categoryId
    }

    fun toggleSourceFilter(filter: SourceFilter) {
        sourceFilter.value = if (sourceFilter.value == filter) SourceFilter.ALL else filter
    }

    fun refresh() {
        if (isRefreshing.value) return
        viewModelScope.launch {
            isRefreshing.value = true
            try {
                onResume()
                expenseRepository.clearSyncErrors()
                val hasReadSms = ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.READ_SMS
                ) == PackageManager.PERMISSION_GRANTED
                val workIds = buildList {
                    add(workScheduler.enqueueRuleSync())
                    if (hasReadSms) {
                        add(workScheduler.enqueueInboxSync())
                    }
                    add(workScheduler.enqueueExpenseSync())
                }
                withTimeoutOrNull(15_000L) {
                    workIds.forEach { id ->
                        workScheduler.observeWorkInfo(id)
                            .first { it != null && it.state.isFinished }
                    }
                }
            } finally {
                isRefreshing.value = false
            }
        }
    }

    fun saveExpense(
        existingId: String?,
        amountPaise: Long,
        merchant: String,
        categoryId: String,
        occurredAtEpochMs: Long,
        paymentInstrument: String?,
        notes: String?,
        rememberMerchantCategory: Boolean,
        direction: String = "DEBIT"
    ) {
        viewModelScope.launch {
            expenseRepository.saveOrUpdateExpense(
                existingId = existingId,
                amountPaise = amountPaise,
                merchant = merchant,
                categoryId = categoryId,
                occurredAtEpochMs = occurredAtEpochMs,
                paymentInstrument = paymentInstrument,
                notes = notes,
                status = "CONFIRMED",
                rememberMerchantCategory = rememberMerchantCategory,
                direction = direction
            )
            // Ensure the newly saved/edited transaction is visible on All Transactions
            val targetMonth = YearMonth.from(
                Instant.ofEpochMilli(occurredAtEpochMs).atZone(ZoneId.systemDefault())
            )
            selectedMonth.value = targetMonth
            if (existingId == null && sourceFilter.value == SourceFilter.SMS) {
                sourceFilter.value = SourceFilter.ALL
            }
            if (selectedCategoryId.value != null && selectedCategoryId.value != categoryId) {
                selectedCategoryId.value = null
            }
            val q = searchQuery.value.trim()
            if (q.isNotEmpty() && !merchant.contains(q, ignoreCase = true)) {
                searchQuery.value = ""
            }
            workScheduler.enqueueExpenseSync()
        }
    }

    fun deleteExpense(expenseId: String) {
        viewModelScope.launch {
            expenseRepository.softDeleteExpense(expenseId)
            workScheduler.enqueueExpenseSync()
        }
    }

    fun restoreExpense(expenseId: String) {
        viewModelScope.launch {
            expenseRepository.restoreDeletedExpense(expenseId)
            workScheduler.enqueueExpenseSync()
        }
    }
}
