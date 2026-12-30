package com.tracker.mvp.presentation.screens.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.MarkEmailUnread
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tracker.mvp.presentation.components.CategoryIconMapper
import com.tracker.mvp.presentation.components.CurrencyFormatter
import com.tracker.mvp.presentation.components.ExpenseEditorBottomSheet
import com.tracker.mvp.presentation.components.ExpenseEditorInitialState
import com.tracker.mvp.presentation.components.ExpenseRow
import com.tracker.mvp.presentation.theme.AppColors
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpensesHomeScreen(
    onOpenReviewTab: () -> Unit,
    onOpenExpensesTab: () -> Unit = {},
    onOpenSettingsTab: () -> Unit = {},
    onOpenAnalytics: () -> Unit = {},
    onSelectCategoryForExpenses: (String) -> Unit = { onOpenExpensesTab() },
    viewModel: ExpensesHomeViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val categoryMap = remember(uiState.categories) { uiState.categories.associateBy { it.id } }
    var editorState by remember { mutableStateOf<ExpenseEditorInitialState?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val currentMonth = YearMonth.now()
    val currentMonthName = currentMonth.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
    val previousMonthName = currentMonth.minusMonths(1).month.getDisplayName(TextStyle.FULL, Locale.getDefault())
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        viewModel.onResume()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { editorState = ExpenseEditorInitialState() },
                shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add manual expense")
            }
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Home",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                onClick = onOpenAnalytics,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Insights,
                                        contentDescription = "Analytics",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Surface(
                                onClick = onOpenSettingsTab,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.PersonOutline,
                                        contentDescription = "Profile & Settings",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // 1. Hero Monthly Spend Card
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shadowElevation = 1.dp,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "$currentMonthName Spend",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = CurrencyFormatter.formatPaise(uiState.unfilteredMonthTotalPaise),
                                        style = MaterialTheme.typography.headlineLarge.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (uiState.unfilteredMonthCreditsPaise > 0L) {
                                        Text(
                                            text = "+ ${CurrencyFormatter.formatPaise(uiState.unfilteredMonthCreditsPaise)} credits / refunds",
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = Color(0xFF15803D)
                                        )
                                    }
                                    if (uiState.unfilteredMonthTransfersPaise > 0L) {
                                        Text(
                                            text = "⇄ ${CurrencyFormatter.formatPaise(uiState.unfilteredMonthTransfersPaise)} transfers excluded",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                val hasSyncError = uiState.syncErrorCount > 0 && !uiState.isRefreshing
                                val syncLabel = formatSyncAgeLabel(
                                    lastSyncMs = uiState.lastInboxSyncEpochMs,
                                    isSyncing = uiState.isRefreshing,
                                    pendingOutbox = uiState.pendingOutboxCount,
                                    syncErrors = uiState.syncErrorCount
                                )
                                Surface(
                                    onClick = if (hasSyncError) onOpenSettingsTab else viewModel::refresh,
                                    shape = CircleShape,
                                    color = if (hasSyncError) {
                                        MaterialTheme.colorScheme.errorContainer
                                    } else {
                                        MaterialTheme.colorScheme.primaryContainer
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (hasSyncError) MaterialTheme.colorScheme.error
                                                    else MaterialTheme.colorScheme.primary
                                                )
                                        )
                                        Text(
                                            text = syncLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (hasSyncError) {
                                                MaterialTheme.colorScheme.onErrorContainer
                                            } else {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            },
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }

                            // Comparison + Sparkline Strip
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val prev = uiState.previousMonthTotalPaise
                                    val curr = uiState.unfilteredMonthTotalPaise
                                    val (trendText, isLower) = when {
                                        prev <= 0L -> {
                                            val totalCount = uiState.categoryBreakdown.sumOf { it.count }
                                            "$totalCount transaction${if (totalCount == 1) "" else "s"} this month" to true
                                        }
                                        curr <= prev -> {
                                            val pct = (((prev - curr).toDouble() / prev) * 100.0).roundToInt()
                                            "$pct% lower than $previousMonthName" to true
                                        }
                                        else -> {
                                            val pct = (((curr - prev).toDouble() / prev) * 100.0).roundToInt()
                                            "$pct% higher than $previousMonthName" to false
                                        }
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = if (isLower) {
                                                Icons.AutoMirrored.Rounded.TrendingDown
                                            } else {
                                                Icons.AutoMirrored.Rounded.TrendingUp
                                            },
                                            contentDescription = null,
                                            tint = if (isLower) MaterialTheme.colorScheme.primary else AppColors.Secondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = trendText,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(12.dp))
                                    SpendSparkline(
                                        points = uiState.dailySparkline,
                                        lineColor = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .width(74.dp)
                                            .height(22.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. SMS Drafts Banner
                val pendingTotal = uiState.draftCount + uiState.unparsedCount
                if (pendingTotal > 0) {
                    item {
                        Surface(
                            onClick = onOpenReviewTab,
                            shape = RoundedCornerShape(18.dp),
                            color = AppColors.SecondaryBannerBg,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = AppColors.Secondary
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.MarkEmailUnread,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            val bannerLabel = when {
                                                uiState.draftCount > 0 && uiState.unparsedCount > 0 ->
                                                    "${uiState.draftCount} SMS ${if (uiState.draftCount == 1) "Draft" else "Drafts"} · ${uiState.unparsedCount} Unrecognized"
                                                uiState.draftCount > 0 ->
                                                    "${uiState.draftCount} SMS ${if (uiState.draftCount == 1) "Draft" else "Drafts"}"
                                                else ->
                                                    "${uiState.unparsedCount} Unrecognized SMS"
                                            }
                                            Text(
                                                text = bannerLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }

                                    Text(
                                        text = "Tap to review & confirm before adding to ledger",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = AppColors.OnSecondaryFixedVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Surface(
                                    shape = CircleShape,
                                    color = Color.White,
                                    shadowElevation = 1.dp,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = "Review drafts",
                                            tint = AppColors.OnSecondaryFixedVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Category Breakdown
                if (uiState.categoryBreakdown.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Category Breakdown",
                                style = MaterialTheme.typography.titleMedium,
                                fontSize = 18.sp,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Surface(
                                onClick = onOpenAnalytics,
                                shape = CircleShape,
                                color = Color.Transparent
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "Analytics",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shadowElevation = 1.dp,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                uiState.categoryBreakdown.take(5).forEach { item ->
                                    val cat = item.category
                                    val catColor = CategoryIconMapper.colorFor(cat?.colorHex ?: "#94A3B8")
                                    val pct = (item.fraction * 100f).roundToInt()

                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                viewModel.selectMonth(YearMonth.now())
                                                viewModel.selectCategory(item.categoryId)
                                                onSelectCategoryForExpenses(item.categoryId)
                                            }
                                            .padding(vertical = 2.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(catColor.copy(alpha = 0.14f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = CategoryIconMapper.iconFor(cat?.iconKey ?: "category"),
                                                    contentDescription = cat?.name ?: "Category",
                                                    tint = catColor,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = cat?.name ?: "Other",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${item.count} ${if (item.count == 1) "expense" else "expenses"} · $pct%",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Text(
                                                text = CurrencyFormatter.formatPaise(item.amountPaise),
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontFeatureSettings = "tnum"
                                                ),
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }

                                        LinearProgressIndicator(
                                            progress = { item.fraction },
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

                // 4. Recent Expenses Header
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Recent Expenses",
                            style = MaterialTheme.typography.titleMedium,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "See All",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onOpenExpensesTab)
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                }

                // 4. Recent Expenses Card
                if (uiState.recentExpenses.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "No confirmed expenses yet",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Tap + to add manually, or review parsed SMS drafts.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shadowElevation = 1.dp,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                uiState.recentExpenses.forEachIndexed { index, expense ->
                                    ExpenseRow(
                                        expense = expense,
                                        category = categoryMap[expense.categoryId],
                                        showRelativeDate = true,
                                        onClick = {
                                            editorState = ExpenseEditorInitialState(
                                                expenseId = expense.id,
                                                amountPaise = expense.amountPaise,
                                                merchant = expense.merchant,
                                                categoryId = expense.categoryId,
                                                occurredAtEpochMs = expense.occurredAtEpochMs,
                                                paymentInstrument = expense.paymentInstrument.orEmpty(),
                                                direction = expense.direction,
                                                notes = expense.notes.orEmpty(),
                                                rawSmsSender = expense.rawSmsSender,
                                                rawSmsBody = expense.rawSmsBody,
                                                isDraft = false,
                                                syncError = expense.syncError
                                            )
                                        }
                                    )
                                    if (index < uiState.recentExpenses.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            thickness = 0.6.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editorState?.let { current ->
        ExpenseEditorBottomSheet(
            initial = current,
            categories = uiState.categories,
            onDismiss = { editorState = null },
            onSave = { amount, merchant, catId, occurredMs, instrument, notes, rememberRule, direction ->
                viewModel.saveExpense(
                    existingId = current.expenseId,
                    amountPaise = amount,
                    merchant = merchant,
                    categoryId = catId,
                    occurredAtEpochMs = occurredMs,
                    paymentInstrument = instrument,
                    notes = notes,
                    rememberMerchantCategory = rememberRule,
                    direction = direction
                )
                editorState = null
            },
            onDelete = current.expenseId?.let { id ->
                {
                    val label = current.merchant.ifBlank { "transaction" }
                    viewModel.deleteExpense(id)
                    editorState = null
                    scope.launch {
                        val res = snackbarHostState.showSnackbar(
                            message = "Deleted $label",
                            actionLabel = "Undo",
                            duration = SnackbarDuration.Short
                        )
                        if (res == SnackbarResult.ActionPerformed) {
                            viewModel.restoreExpense(id)
                        }
                    }
                }
            }
        )
    }
}

@Composable
private fun SpendSparkline(
    points: List<Float>,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    if (points.size < 2) {
        Canvas(modifier = modifier) {
            val y = size.height / 2f
            drawLine(
                color = lineColor.copy(alpha = 0.35f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            if (points.size == 1) {
                drawCircle(
                    color = lineColor,
                    radius = 3.dp.toPx(),
                    center = Offset(size.width, y)
                )
            }
        }
        return
    }
    val displayPoints = points
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val pad = 3.dp.toPx()
        val usableH = (h - pad * 2).coerceAtLeast(1f)
        val stepX = w / (displayPoints.size - 1).coerceAtLeast(1)

        val path = Path()
        var lastPoint = Offset.Zero
        displayPoints.forEachIndexed { idx, norm ->
            val x = idx * stepX
            val y = h - pad - (norm.coerceIn(0f, 1f) * usableH)
            val pt = Offset(x, y)
            if (idx == 0) {
                path.moveTo(pt.x, pt.y)
            } else {
                val prevX = (idx - 1) * stepX
                val prevY = h - pad - (displayPoints[idx - 1].coerceIn(0f, 1f) * usableH)
                val ctrlX = (prevX + pt.x) / 2f
                path.cubicTo(ctrlX, prevY, ctrlX, pt.y, pt.x, pt.y)
            }
            lastPoint = pt
        }

        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawCircle(
            color = lineColor,
            radius = 3.dp.toPx(),
            center = lastPoint
        )
    }
}

private fun formatSyncAgeLabel(
    lastSyncMs: Long,
    isSyncing: Boolean,
    pendingOutbox: Int,
    syncErrors: Int = 0
): String {
    if (isSyncing) return "Syncing..."
    if (syncErrors > 0) return "$syncErrors sync error${if (syncErrors == 1) "" else "s"}"
    if (pendingOutbox > 0) return "$pendingOutbox pending"
    if (lastSyncMs <= 0L) return "Not synced yet"
    val diffMs = maxOf(0L, System.currentTimeMillis() - lastSyncMs)
    val mins = TimeUnit.MILLISECONDS.toMinutes(diffMs)
    return when {
        mins < 1 -> "Synced just now"
        mins < 60 -> "Synced ${mins}m ago"
        else -> {
            val hrs = TimeUnit.MILLISECONDS.toHours(diffMs)
            if (hrs < 24) "Synced ${hrs}h ago" else "Synced ${TimeUnit.MILLISECONDS.toDays(diffMs)}d ago"
        }
    }
}
