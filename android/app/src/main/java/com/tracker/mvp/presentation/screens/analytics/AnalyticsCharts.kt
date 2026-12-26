package com.tracker.mvp.presentation.screens.analytics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tracker.mvp.presentation.components.CategoryIconMapper
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun TrendBarChart(
    points: List<AnalyticsSeriesPoint>,
    metric: AnalyticsTrendMetric,
    selectedIndex: Int?,
    creditColor: Color,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (points.isEmpty()) return

    val primaryColor = MaterialTheme.colorScheme.primary
    val primaryMuted = primaryColor.copy(alpha = 0.65f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val selectedLabelColor = MaterialTheme.colorScheme.onSurface

    val maxVal = points.maxOfOrNull {
        if (metric == AnalyticsTrendMetric.SPENT) it.spentPaise
        else maxOf(it.spentPaise, it.creditsPaise)
    }?.takeIf { it > 0L } ?: 1L

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = if (metric == AnalyticsTrendMetric.SPENT) {
                    "Spending trend bar chart with ${points.size} periods"
                } else {
                    "Cashflow bar chart comparing spending and credits across ${points.size} periods"
                }
            },
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(144.dp)
                .pointerInput(points.size, onSelectIndex) {
                    detectTapGestures { offset ->
                        if (size.width > 0 && points.isNotEmpty()) {
                            val idx = ((offset.x / size.width) * points.size)
                                .toInt()
                                .coerceIn(0, points.lastIndex)
                            onSelectIndex(idx)
                        }
                    }
                }
        ) {
            val topPad = 10.dp.toPx()
            val bottomPad = 4.dp.toPx()
            val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
            val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)

            listOf(0f, 0.5f, 1f).forEach { fraction ->
                val y = topPad + plotH * (1f - fraction)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = if (fraction == 0f) null else dash
                )
            }

            val slotW = size.width / points.size
            points.forEachIndexed { idx, point ->
                val isSelected = selectedIndex == idx
                val dimAlpha = if (selectedIndex == null || isSelected) 1f else 0.35f
                val cx = slotW * idx + slotW / 2f

                if (metric == AnalyticsTrendMetric.SPENT) {
                    val barW = minOf(28.dp.toPx(), slotW * 0.56f)
                    val h = ((point.spentPaise.toFloat() / maxVal.toFloat()) * plotH)
                        .let { if (point.spentPaise > 0L) maxOf(it, 4.dp.toPx()) else 0f }
                    if (h > 0f) {
                        drawRoundRect(
                            color = (if (isSelected) primaryColor else primaryMuted).copy(alpha = dimAlpha),
                            topLeft = Offset(cx - barW / 2f, topPad + plotH - h),
                            size = Size(barW, h),
                            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                        )
                    }
                } else {
                    val gap = 2.dp.toPx()
                    val barW = minOf(13.dp.toPx(), (slotW * 0.72f - gap) / 2f).coerceAtLeast(3.dp.toPx())
                    val spentH = ((point.spentPaise.toFloat() / maxVal.toFloat()) * plotH)
                        .let { if (point.spentPaise > 0L) maxOf(it, 4.dp.toPx()) else 0f }
                    val creditH = ((point.creditsPaise.toFloat() / maxVal.toFloat()) * plotH)
                        .let { if (point.creditsPaise > 0L) maxOf(it, 4.dp.toPx()) else 0f }
                    if (spentH > 0f) {
                        drawRoundRect(
                            color = primaryColor.copy(alpha = dimAlpha),
                            topLeft = Offset(cx - barW - gap / 2f, topPad + plotH - spentH),
                            size = Size(barW, spentH),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                    }
                    if (creditH > 0f) {
                        drawRoundRect(
                            color = creditColor.copy(alpha = dimAlpha),
                            topLeft = Offset(cx + gap / 2f, topPad + plotH - creditH),
                            size = Size(barW, creditH),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            points.forEachIndexed { idx, point ->
                val isSelected = selectedIndex == idx
                Text(
                    text = point.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) selectedLabelColor else labelColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun CategoryDonutChart(
    items: List<AnalyticsCategoryItem>,
    selectedCategoryId: String?,
    onToggleCategory: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedItem = items.firstOrNull { it.categoryId == selectedCategoryId }
    val centerPrimary = if (selectedItem != null) {
        "${(selectedItem.fraction * 100f).roundToInt()}%"
    } else {
        "${items.size}"
    }
    val centerSecondary = if (selectedItem != null) {
        (selectedItem.category?.name ?: "Other").substringBefore(" ")
    } else {
        if (items.size == 1) "category" else "categories"
    }
    val trackColor = MaterialTheme.colorScheme.surfaceContainerLow

    Box(
        modifier = modifier
            .size(136.dp)
            .semantics {
                contentDescription = "Category breakdown donut chart showing ${items.size} categories"
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(items) {
                    detectTapGestures { offset ->
                        if (items.isEmpty()) return@detectTapGestures
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val dx = offset.x - cx
                        val dy = offset.y - cy
                        val radius = minOf(cx, cy)
                        val dist = hypot(dx, dy)
                        if (dist < radius * 0.42f || dist > radius * 1.05f) return@detectTapGestures

                        // Angle measured clockwise from 12 o'clock (-90 degrees)
                        var angleDeg = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat() + 90f
                        if (angleDeg < 0f) angleDeg += 360f

                        var acc = 0f
                        for (item in items) {
                            val sweep = item.fraction * 360f
                            if (angleDeg in acc..(acc + sweep)) {
                                onToggleCategory(item.categoryId)
                                return@detectTapGestures
                            }
                            acc += sweep
                        }
                    }
                }
        ) {
            val baseStroke = 18.dp.toPx()
            val selectedExtra = 4.dp.toPx()
            val inset = (baseStroke + selectedExtra) / 2f + 2.dp.toPx()
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val topLeft = Offset(inset, inset)

            if (items.isEmpty()) {
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = baseStroke)
                )
                return@Canvas
            }

            val gapDeg = if (items.size > 1) 2.5f else 0f
            var startAngle = -90f
            for (item in items) {
                val rawSweep = (item.fraction * 360f).coerceAtLeast(0f)
                val sweep = (rawSweep - gapDeg).coerceAtLeast(if (rawSweep > 0f) 1f else 0f)
                val isSelected = selectedCategoryId == item.categoryId
                val dimAlpha = if (selectedCategoryId == null || isSelected) 1f else 0.28f
                val color = CategoryIconMapper.colorFor(item.category?.colorHex ?: "#94A3B8")
                drawArc(
                    color = color.copy(alpha = dimAlpha),
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(
                        width = if (isSelected) baseStroke + selectedExtra else baseStroke,
                        cap = StrokeCap.Butt
                    )
                )
                startAngle += rawSweep
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 24.dp)
        ) {
            Text(
                text = centerPrimary,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = centerSecondary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun InstrumentStackedBar(
    items: List<AnalyticsInstrumentItem>,
    colorForBucket: (PaymentMethodBucket) -> Color,
    modifier: Modifier = Modifier
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerLow
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
            .semantics {
                contentDescription = "Payment method distribution bar with ${items.size} methods"
            }
    ) {
        if (items.isEmpty()) {
            drawRoundRect(
                color = trackColor,
                size = size,
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
            )
            return@Canvas
        }
        val gap = if (items.size > 1) 2.dp.toPx() else 0f
        val totalGaps = gap * (items.size - 1)
        val usableW = (size.width - totalGaps).coerceAtLeast(1f)
        var x = 0f
        items.forEachIndexed { idx, item ->
            val segW = if (idx == items.lastIndex) {
                (size.width - x).coerceAtLeast(0f)
            } else {
                (item.fraction * usableW).coerceAtLeast(if (item.amountPaise > 0L) 3.dp.toPx() else 0f)
            }
            if (segW > 0f) {
                drawRoundRect(
                    color = colorForBucket(item.bucket),
                    topLeft = Offset(x, 0f),
                    size = Size(segW, size.height),
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                )
            }
            x += segW + gap
        }
    }
}
