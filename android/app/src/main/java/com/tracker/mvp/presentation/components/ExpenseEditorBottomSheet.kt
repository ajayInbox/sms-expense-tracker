package com.tracker.mvp.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tracker.mvp.data.local.entity.ExpenseDirection
import com.tracker.mvp.data.local.entity.LocalCategoryEntity
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

data class ExpenseEditorInitialState(
    val expenseId: String? = null,
    val linkedUnparsedId: String? = null,
    val amountPaise: Long = 0L,
    val merchant: String = "",
    val categoryId: String = "cat_other",
    val occurredAtEpochMs: Long = System.currentTimeMillis(),
    val paymentInstrument: String = "Cash",
    val direction: String = "DEBIT",
    val notes: String = "",
    val rawSmsSender: String? = null,
    val rawSmsBody: String? = null,
    val isDraft: Boolean = false,
    val isLowConfidence: Boolean = false,
    val syncError: String? = null
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExpenseEditorBottomSheet(
    initial: ExpenseEditorInitialState,
    categories: List<LocalCategoryEntity>,
    onDismiss: () -> Unit,
    onSave: (
        amountPaise: Long,
        merchant: String,
        categoryId: String,
        occurredAtEpochMs: Long,
        paymentInstrument: String?,
        notes: String?,
        rememberMerchantCategory: Boolean,
        direction: String
    ) -> Unit,
    onDelete: (() -> Unit)? = null,
    onReportFormat: (() -> Unit)? = null
) {
    var amountText by remember(initial) { mutableStateOf(CurrencyFormatter.paiseToInputString(initial.amountPaise)) }
    var merchantText by remember(initial) { mutableStateOf(initial.merchant) }
    var selectedCategoryId by remember(initial) { mutableStateOf(initial.categoryId) }
    var selectedDirection by remember(initial) {
        mutableStateOf(ExpenseDirection.normalize(initial.direction))
    }
    var occurredAtMs by remember(initial) { mutableLongStateOf(initial.occurredAtEpochMs) }
    var instrumentText by remember(initial) { mutableStateOf(initial.paymentInstrument) }
    var notesText by remember(initial) { mutableStateOf(initial.notes) }
    var rememberMerchant by remember(initial) { mutableStateOf(false) }
    var rawSmsExpanded by remember(initial) { mutableStateOf(initial.linkedUnparsedId != null) }
    var validationError by remember { mutableStateOf<String?>(null) }

    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val zone = ZoneId.systemDefault()
    val dateTimeFmt = remember { DateTimeFormatter.ofPattern("dd MMM yyyy · h:mm a") }
    val selectedCategoryName = categories.firstOrNull { it.id == selectedCategoryId }?.name ?: "Category"
    val instrumentOptions = remember(initial.paymentInstrument) {
        listOfNotNull(
            initial.paymentInstrument.takeIf { it.isNotBlank() && it !in listOf("Cash", "UPI", "Card") },
            "Cash",
            "UPI",
            "Card"
        ).distinct()
    }

    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = when {
                    initial.isDraft -> "Review Draft Expense"
                    initial.expenseId != null -> "Edit Expense"
                    else -> "Add Expense"
                },
                style = MaterialTheme.typography.titleLarge
            )

            if (!initial.syncError.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Sync error: ${initial.syncError}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (!initial.rawSmsBody.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { rawSmsExpanded = !rawSmsExpanded }
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = if (rawSmsExpanded) "Hide Raw SMS (${initial.rawSmsSender.orEmpty()})"
                            else "Show Raw SMS (${initial.rawSmsSender.orEmpty()})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (rawSmsExpanded) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = initial.rawSmsBody,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (initial.isLowConfidence && onReportFormat != null && !initial.rawSmsSender.isNullOrBlank()) {
                    TextButton(onClick = onReportFormat) {
                        Text("Report SMS Format for Better Rule")
                    }
                }
            }

            Text("Type", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedDirection == ExpenseDirection.DEBIT,
                    onClick = { selectedDirection = ExpenseDirection.DEBIT },
                    label = { Text("Debit") }
                )
                FilterChip(
                    selected = selectedDirection == ExpenseDirection.CREDIT,
                    onClick = { selectedDirection = ExpenseDirection.CREDIT },
                    label = { Text("Credit") }
                )
                FilterChip(
                    selected = selectedDirection == ExpenseDirection.TRANSFER,
                    onClick = { selectedDirection = ExpenseDirection.TRANSFER },
                    label = { Text("Transfer") }
                )
            }

            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it; validationError = null },
                label = { Text("Amount (₹)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = merchantText,
                onValueChange = { merchantText = it; validationError = null },
                label = { Text("Merchant") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text("Category", style = MaterialTheme.typography.labelLarge)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                categories.chunked(3).forEach { rowCats ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowCats.forEach { cat ->
                            val isSelected = cat.id == selectedCategoryId
                            val catColor = CategoryIconMapper.colorFor(cat.colorHex)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) catColor.copy(alpha = 0.2f)
                                else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { selectedCategoryId = cat.id }
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        imageVector = CategoryIconMapper.iconFor(cat.iconKey),
                                        contentDescription = cat.name,
                                        tint = catColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = cat.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        repeat(3 - rowCats.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = dateTimeFmt.format(Instant.ofEpochMilli(occurredAtMs).atZone(zone)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(onClick = { showTimePicker = true }) {
                    Text("Time")
                }
            }

            Text("Payment Instrument", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                instrumentOptions.forEach { option ->
                    FilterChip(
                        selected = instrumentText == option,
                        onClick = { instrumentText = option },
                        label = { Text(option) }
                    )
                }
            }

            OutlinedTextField(
                value = notesText,
                onValueChange = { notesText = it },
                label = { Text("Notes (optional)") },
                maxLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            if (merchantText.isNotBlank() && !merchantText.trim().equals("unknown merchant", ignoreCase = true)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { rememberMerchant = !rememberMerchant }
                ) {
                    Checkbox(checked = rememberMerchant, onCheckedChange = { rememberMerchant = it })
                    Text(
                        text = "Always categorize ${merchantText.trim()} as $selectedCategoryName",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            if (!validationError.isNullOrBlank()) {
                Text(
                    text = validationError!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (onDelete != null) {
                    OutlinedButton(onClick = { showDeleteConfirm = true }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                Button(
                    onClick = {
                        val paise = CurrencyFormatter.parseInputToPaise(amountText)
                        val merchant = merchantText.trim()
                        if (paise == null) {
                            validationError = "Enter a valid amount greater than ₹0"
                            return@Button
                        }
                        if (merchant.isEmpty()) {
                            validationError = "Merchant name is required"
                            return@Button
                        }
                        if (merchant.length > 160) {
                            validationError = "Merchant name must be 160 characters or fewer"
                            return@Button
                        }
                        if (instrumentText.trim().length > 80) {
                            validationError = "Payment instrument must be 80 characters or fewer"
                            return@Button
                        }
                        onSave(
                            paise,
                            merchant,
                            selectedCategoryId,
                            occurredAtMs,
                            instrumentText.takeIf { it.isNotBlank() },
                            notesText.takeIf { it.isNotBlank() },
                            rememberMerchant,
                            selectedDirection
                        )
                    }
                ) {
                    Text(if (initial.isDraft) "Confirm" else "Save")
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showDatePicker) {
        val localDate = Instant.ofEpochMilli(occurredAtMs).atZone(zone).toLocalDate()
        val utcMidnightMs = localDate.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()
        val dateState = rememberDatePickerState(initialSelectedDateMillis = utcMidnightMs)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val pickedDateMs = dateState.selectedDateMillis
                        if (pickedDateMs != null) {
                            val oldZdt = Instant.ofEpochMilli(occurredAtMs).atZone(zone)
                            val newDate = Instant.ofEpochMilli(pickedDateMs).atZone(ZoneId.of("UTC")).toLocalDate()
                            occurredAtMs = ZonedDateTime.of(newDate, oldZdt.toLocalTime(), zone).toInstant().toEpochMilli()
                        }
                        showDatePicker = false
                    }
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = dateState)
        }
    }

    if (showTimePicker) {
        val oldZdt = Instant.ofEpochMilli(occurredAtMs).atZone(zone)
        val timeState = rememberTimePickerState(
            initialHour = oldZdt.hour,
            initialMinute = oldZdt.minute
        )
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showTimePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val newTime = LocalTime.of(timeState.hour, timeState.minute)
                        occurredAtMs = ZonedDateTime.of(oldZdt.toLocalDate(), newTime, zone).toInstant().toEpochMilli()
                        showTimePicker = false
                    }
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("Cancel") }
            },
            text = { TimePicker(state = timeState) }
        )
    }

    if (showDeleteConfirm && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Transaction?") },
            text = {
                Text("Remove ${merchantText.trim().ifBlank { "this transaction" }} from your ledger? You can undo right after deleting.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}
