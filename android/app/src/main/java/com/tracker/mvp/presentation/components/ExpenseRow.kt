package com.tracker.mvp.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tracker.mvp.data.local.entity.ExpenseDirection
import com.tracker.mvp.data.local.entity.LocalCategoryEntity
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIME_FORMATTER = DateTimeFormatter.ofPattern("h:mm a")
private val SHORT_DATE_FORMATTER = DateTimeFormatter.ofPattern("dd MMM")

@Composable
fun ExpenseRow(
    expense: LocalExpenseEntity,
    category: LocalCategoryEntity?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showRelativeDate: Boolean = false
) {
    val catColor = CategoryIconMapper.colorFor(category?.colorHex ?: "#94A3B8")
    val zone = ZoneId.systemDefault()
    val zoned = Instant.ofEpochMilli(expense.occurredAtEpochMs).atZone(zone)
    val dateText = if (showRelativeDate) {
        val today = LocalDate.now(zone)
        when (zoned.toLocalDate()) {
            today -> TIME_FORMATTER.format(zoned)
            today.minusDays(1) -> "Yesterday"
            else -> SHORT_DATE_FORMATTER.format(zoned)
        }
    } else {
        TIME_FORMATTER.format(zoned)
    }

    val categoryLabel = category?.name ?: "Other"
    val subtitle = "$categoryLabel · $dateText"
    val isSms = expense.source.startsWith("SMS", ignoreCase = true)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(catColor.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = CategoryIconMapper.iconFor(category?.iconKey ?: "category"),
                contentDescription = category?.name ?: "Category",
                tint = catColor,
                modifier = Modifier.size(21.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = expense.merchant,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val normalizedDirection = ExpenseDirection.normalize(expense.direction)
            val isCredit = normalizedDirection == ExpenseDirection.CREDIT
            val isTransfer = normalizedDirection == ExpenseDirection.TRANSFER
            Text(
                text = when {
                    isCredit -> "+ ${CurrencyFormatter.formatPaise(expense.amountPaise)}"
                    isTransfer -> "⇄ ${CurrencyFormatter.formatPaise(expense.amountPaise)}"
                    else -> CurrencyFormatter.formatPaise(expense.amountPaise)
                },
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontFeatureSettings = "tnum"
                ),
                fontWeight = FontWeight.SemiBold,
                color = when {
                    isCredit -> Color(0xFF15803D)
                    isTransfer -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                }
            )
            val hasSyncError = !expense.syncError.isNullOrBlank()
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isCredit) {
                    Surface(
                        color = Color(0xFFDCFCE7),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "Credit",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = Color(0xFF166534),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                } else if (isTransfer) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "Transfer",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                if (hasSyncError) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "Sync Error",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                Surface(
                    color = if (isSms) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = if (isSms) "SMS" else "Manual",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (isSms) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}
