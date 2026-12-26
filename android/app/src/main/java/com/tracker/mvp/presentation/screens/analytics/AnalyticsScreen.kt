package com.tracker.mvp.presentation.screens.analytics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tracker.mvp.presentation.components.CategoryIconMapper
import com.tracker.mvp.presentation.components.CurrencyFormatter
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsScreen(
    onBack: () -> Unit,
    onOpenExpensesWithFilter: (month: YearMonth, categoryId: String?, searchQuery: String?) -> Unit,
    viewModel: AnalyticsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val data = uiState.data
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val creditColor = if (isDark) Color(0xFF4ADE80) else Color(0xFF15803D)

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onResume()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = "Analytics",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        if (data.periodLabel.isNotBlank()) {
                            Text(
                                text = "${data.periodLabel} · ${data.totalTransactions} confirmed ${if (data.totalTransactions == 1) "txn" else "txns"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Controls: Timeframe segmented selector + period stepper
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            AnalyticsRange.entries.forEach { rangeOption ->
                                val active = uiState.range == rangeOption
                                Surface(
                                    onClick = { viewModel.selectRange(rangeOption) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active) MaterialTheme.colorScheme.surfaceContainerLowest else Color.Transparent,
                                    shadowElevation = if (active) 1.dp else 0.dp,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(vertical = 9.dp)
                                    ) {
                                        Text(
                                            text = rangeOption.shortLabel,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (active) {
                                                MaterialTheme.colorScheme.onSurface
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = viewModel::previousPeriod,
                            enabled = uiState.canGoPrevious
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronLeft,
                                contentDescription = "Previous period"
                            )
                        }
                        Text(
                            text = data.badgeLabel,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        IconButton(
                            onClick = viewModel::nextPeriod,
                            enabled = uiState.canGoNext
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Next period"
                            )
                        }
                    }
                }
            }

            if (data.totalTransactions == 0) {
                item {
                    EmptyAnalyticsCard(
                        periodLabel = data.periodLabel.ifBlank { "this period" },
                        canGoPrevious = uiState.canGoPrevious,
                        onPreviousPeriod = viewModel::previousPeriod
                    )
                }
            } else {
                // 1. Hero KPI & Net Cashflow Card
                item {
                    AnalyticsHeroCard(
                        data = data,
                        creditColor = creditColor
                    )
                }

                // 2. Spending & Cashflow Trend Chart Card
                item {
                    AnalyticsTrendCard(
                        data = data,
                        metric = uiState.trendMetric,
                        selectedBarIndex = uiState.selectedBarIndex,
                        creditColor = creditColor,
                        onSelectMetric = viewModel::selectTrendMetric,
                        onSelectBar = viewModel::selectBar
                    )
                }

                // 3. Category Breakdown Donut Card
                if (data.categoryBreakdown.isNotEmpty()) {
                    item {
                        AnalyticsCategoryCard(
                            items = data.categoryBreakdown,
                            selectedCategoryId = uiState.selectedCategoryId,
                            onToggleCategory = viewModel::toggleCategory,
                            onClearCategory = viewModel::clearCategory,
                            onViewInExpenses = { catId ->
                                onOpenExpensesWithFilter(uiState.endMonth, catId, null)
                            }
                        )
                    }
                }

                // 4. Payment Methods Split Card
                if (data.paymentMethods.isNotEmpty()) {
                    item {
                        AnalyticsInstrumentsCard(items = data.paymentMethods)
                    }
                }

                // 5. Top Merchants Card
                item {
                    val selectedCatName = data.categoryBreakdown
                        .firstOrNull { it.categoryId == uiState.selectedCategoryId }
                        ?.category?.name
                    AnalyticsMerchantsCard(
                        items = data.topMerchants,
                        activeCategoryName = selectedCatName,
                        onOpenMerchant = { merchant ->
                            onOpenExpensesWithFilter(uiState.endMonth, uiState.selectedCategoryId, merchant)
                        }
                    )
                }
            }

            // 6. Recurring Detected Card (computed from 6-month lookback ending at period end)
            if (data.recurringItems.isNotEmpty()) {
                item {
                    AnalyticsRecurringCard(
                        items = data.recurringItems,
                        estimatedMonthlyPaise = data.estimatedMonthlyRecurringPaise,
                        onOpenMerchant = { merchant ->
                            onOpenExpensesWithFilter(uiState.endMonth, null, merchant)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AnalyticsCardSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shadowElevation = 1.dp,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun AnalyticsHeroCard(
    data: AnalyticsComputedData,
    creditColor: Color
) {
    AnalyticsCardSurface {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                Text(
                    text = "Total Outflow",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = CurrencyFormatter.formatPaise(data.totalOutflowPaise),
                    style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (data.previousOutflowPaise > 0L) {
                val deltaPct = (((data.totalOutflowPaise - data.previousOutflowPaise).toDouble() /
                    data.previousOutflowPaise.toDouble()) * 100.0).roundToInt()
                val isLowerOrFlat = deltaPct <= 0
                val tint = if (isLowerOrFlat) creditColor else MaterialTheme.colorScheme.secondary
                val bg = if (isLowerOrFlat) {
                    creditColor.copy(alpha = 0.12f)
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                }
                Surface(shape = CircleShape, color = bg) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isLowerOrFlat) {
                                Icons.AutoMirrored.Rounded.TrendingDown
                            } else {
                                Icons.AutoMirrored.Rounded.TrendingUp
                            },
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "${abs(deltaPct)}% vs prev",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = tint,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        HorizontalDivider(
            thickness = 0.6.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            MetricMiniColumn(
                label = "Credits",
                value = if (data.totalCreditsPaise > 0L) {
                    "+${CurrencyFormatter.formatPaise(data.totalCreditsPaise)}"
                } else {
                    CurrencyFormatter.formatPaise(0L)
                },
                valueColor = if (data.totalCreditsPaise > 0L) creditColor else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            MetricMiniColumn(
                label = "Net Spend",
                value = CurrencyFormatter.formatPaise(data.netSpendPaise),
                valueColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            MetricMiniColumn(
                label = data.averageLabel,
                value = CurrencyFormatter.formatPaise(data.averagePaise),
                valueColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }

        if (data.transfersPaise > 0L) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "⇄ ${CurrencyFormatter.formatPaise(data.transfersPaise)} in ${data.transfersCount} ${if (data.transfersCount == 1) "transfer" else "transfers"} excluded from spend & credits",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun MetricMiniColumn(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AnalyticsTrendCard(
    data: AnalyticsComputedData,
    metric: AnalyticsTrendMetric,
    selectedBarIndex: Int?,
    creditColor: Color,
    onSelectMetric: (AnalyticsTrendMetric) -> Unit,
    onSelectBar: (Int) -> Unit
) {
    AnalyticsCardSurface {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Spending Trend",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Tap a bar to inspect period",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Row(modifier = Modifier.padding(3.dp)) {
                    listOf(
                        AnalyticsTrendMetric.SPENT to "Spent",
                        AnalyticsTrendMetric.CASHFLOW to "Cashflow"
                    ).forEach { (option, title) ->
                        val active = metric == option
                        Surface(
                            onClick = { onSelectMetric(option) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) MaterialTheme.colorScheme.surfaceContainerLowest else Color.Transparent,
                            shadowElevation = if (active) 1.dp else 0.dp
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        TrendBarChart(
            points = data.trendSeries,
            metric = metric,
            selectedIndex = selectedBarIndex,
            creditColor = creditColor,
            onSelectIndex = onSelectBar
        )

        val focusIdx = selectedBarIndex?.takeIf { it in data.trendSeries.indices }
            ?: data.trendSeries.lastIndex
        val focusPoint = data.trendSeries.getOrNull(focusIdx)
        if (focusPoint != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = focusPoint.fullLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (metric == AnalyticsTrendMetric.SPENT) {
                            CurrencyFormatter.formatPaise(focusPoint.spentPaise)
                        } else {
                            "${CurrencyFormatter.formatPaise(focusPoint.spentPaise)} / +${CurrencyFormatter.formatPaise(focusPoint.creditsPaise)}"
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun AnalyticsCategoryCard(
    items: List<AnalyticsCategoryItem>,
    selectedCategoryId: String?,
    onToggleCategory: (String) -> Unit,
    onClearCategory: () -> Unit,
    onViewInExpenses: (String) -> Unit
) {
    val selectedItem = items.firstOrNull { it.categoryId == selectedCategoryId }

    AnalyticsCardSurface {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Category Breakdown",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Tap slice to filter",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CategoryDonutChart(
                items = items,
                selectedCategoryId = selectedCategoryId,
                onToggleCategory = onToggleCategory
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items.take(5).forEach { item ->
                    val isSelected = item.categoryId == selectedCategoryId
                    val color = CategoryIconMapper.colorFor(item.category?.colorHex ?: "#94A3B8")
                    val pct = (item.fraction * 100f).roundToInt()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.surfaceContainerLow
                                else Color.Transparent
                            )
                            .clickable { onToggleCategory(item.categoryId) }
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(color)
                        )
                        Text(
                            text = item.category?.name ?: "Other",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        if (selectedItem != null) {
            HorizontalDivider(
                thickness = 0.6.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${selectedItem.category?.name ?: "Other"}: ${CurrencyFormatter.formatPaise(selectedItem.amountPaise)}",
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${selectedItem.count} ${if (selectedItem.count == 1) "expense" else "expenses"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onClearCategory) {
                        Text("Clear")
                    }
                    TextButton(onClick = { onViewInExpenses(selectedItem.categoryId) }) {
                        Text("View")
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyticsInstrumentsCard(items: List<AnalyticsInstrumentItem>) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val neutral = MaterialTheme.colorScheme.outline

    fun colorFor(bucket: PaymentMethodBucket): Color = when (bucket) {
        PaymentMethodBucket.UPI -> primary
        PaymentMethodBucket.CREDIT_CARD -> secondary
        PaymentMethodBucket.BANK -> tertiary
        PaymentMethodBucket.CASH -> Color(0xFF0EA5E9)
        PaymentMethodBucket.OTHER -> neutral
    }

    AnalyticsCardSurface {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Payment Methods",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "By outflow",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        InstrumentStackedBar(items = items, colorForBucket = ::colorFor)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pair.forEach { item ->
                        val pct = (item.fraction * 100f).roundToInt()
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(colorFor(item.bucket))
                                    )
                                    Text(
                                        text = item.bucket.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = CurrencyFormatter.formatPaise(item.amountPaise),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${item.count} ${if (item.count == 1) "txn" else "txns"} · $pct%",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyticsMerchantsCard(
    items: List<AnalyticsMerchantItem>,
    activeCategoryName: String?,
    onOpenMerchant: (String) -> Unit
) {
    AnalyticsCardSurface {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (activeCategoryName != null) "Top in $activeCategoryName" else "Top Merchants",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "Tap to view txns",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (items.isEmpty()) {
            Text(
                text = "No merchant spend matches the active filter.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items.forEach { item ->
                    val catColor = CategoryIconMapper.colorFor(item.category?.colorHex ?: "#94A3B8")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onOpenMerchant(item.merchant) }
                            .padding(vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.merchant,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${item.category?.name ?: "Other"} · ${item.count} ${if (item.count == 1) "txn" else "txns"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = CurrencyFormatter.formatPaise(item.amountPaise),
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        LinearProgressIndicator(
                            progress = { item.fractionOfTop },
                            color = catColor,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyticsRecurringCard(
    items: List<AnalyticsRecurringItem>,
    estimatedMonthlyPaise: Long,
    onOpenMerchant: (String) -> Unit
) {
    AnalyticsCardSurface {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Repeat,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Recurring Detected",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = "Est. ${CurrencyFormatter.formatPaise(estimatedMonthlyPaise)}/mo",
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.primary
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { item ->
                val daySuffix = ordinalSuffix(item.typicalDayOfMonth)
                val subtitle = buildString {
                    append("Seen ${item.monthsSeen} mos · ~${item.typicalDayOfMonth}$daySuffix")
                    item.paymentInstrumentLabel?.takeIf { it.isNotBlank() }?.let {
                        append(" · $it")
                    }
                }
                Surface(
                    onClick = { onOpenMerchant(item.merchant) },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.merchant,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = CurrencyFormatter.formatPaise(item.estimatedAmountPaise),
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyAnalyticsCard(
    periodLabel: String,
    canGoPrevious: Boolean,
    onPreviousPeriod: () -> Unit
) {
    AnalyticsCardSurface {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Insights,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp)
                )
            }
            Text(
                text = "No confirmed transactions",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Nothing confirmed for $periodLabel yet. Drafts appear here after you confirm them in Review.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (canGoPrevious) {
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedButton(onClick = onPreviousPeriod) {
                    Text("View previous period")
                }
            }
        }
    }
}

private fun ordinalSuffix(day: Int): String = when {
    day in 11..13 -> "th"
    day % 10 == 1 -> "st"
    day % 10 == 2 -> "nd"
    day % 10 == 3 -> "rd"
    else -> "th"
}
