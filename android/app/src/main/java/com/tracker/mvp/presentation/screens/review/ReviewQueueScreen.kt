package com.tracker.mvp.presentation.screens.review

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tracker.mvp.data.local.entity.ExpenseDirection
import com.tracker.mvp.data.local.entity.LocalCategoryEntity
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import com.tracker.mvp.data.local.entity.LocalUnparsedSmsEntity
import com.tracker.mvp.data.local.entity.UnparsedSmsStatus
import com.tracker.mvp.presentation.components.CategoryIconMapper
import com.tracker.mvp.presentation.components.CurrencyFormatter
import com.tracker.mvp.presentation.components.ExpenseEditorBottomSheet
import com.tracker.mvp.presentation.components.ExpenseEditorInitialState
import com.tracker.mvp.presentation.components.ReportMaskedSmsDialog
import com.tracker.mvp.presentation.components.ReportMaskedSmsTarget
import com.tracker.mvp.presentation.theme.AppColors
import com.tracker.parser.SmsMasker
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.math.abs

private val REVIEW_DATE_FMT = DateTimeFormatter.ofPattern("dd MMM")

@Composable
fun ReviewQueueScreen(
    viewModel: ReviewQueueViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val categoryMap = remember(uiState.categories) { uiState.categories.associateBy { it.id } }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Pending, 1=Dismissed, 2=Unparsed
    var editorState by remember { mutableStateOf<ExpenseEditorInitialState?>(null) }
    var reportingTarget by remember { mutableStateOf<ReportMaskedSmsTarget?>(null) }
    var showSyncDurationSheet by remember { mutableStateOf(false) }
    var pendingSyncDaysBack by remember { mutableStateOf<Int?>(null) }
    var draftPendingDelete by remember { mutableStateOf<LocalExpenseEntity?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.READ_SMS] == true) {
            viewModel.syncInbox(pendingSyncDaysBack)
        } else {
            scope.launch {
                snackbarHostState.showSnackbar("SMS permission is required to sync inbox")
            }
        }
    }

    LaunchedEffect(uiState.syncStatusMessage) {
        val msg = uiState.syncStatusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSyncStatusMessage()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Top Header: SMS Drafts + Sync Inbox button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SMS Drafts",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Surface(
                    onClick = { showSyncDurationSheet = true },
                    enabled = !uiState.isSyncingInbox,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (uiState.isSyncingInbox) "Syncing..." else "Sync Inbox",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Subheader: Pending count + Sync status + Segmented Pill Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Text(
                            text = "${uiState.drafts.size} Pending Review",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    val syncText = formatLastSync(uiState.lastInboxSyncEpochMs)
                    val detectText = if (uiState.autoDetectSmsEnabled) "SMS Auto-detection active" else "Auto-detection paused"
                    Text(
                        text = "$syncText • $detectText",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Segmented Toggle Pill
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                ) {
                    Row(modifier = Modifier.padding(3.dp)) {
                        SegmentedPillTab(
                            label = "Pending (${uiState.drafts.size})",
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 }
                        )
                        SegmentedPillTab(
                            label = "Dismissed (${uiState.dismissedDrafts.size})",
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 }
                        )
                    }
                }
            }

            // Optional Unparsed pill strip if active or dismissed unparsed SMS exist
            if (uiState.unparsed.isNotEmpty() || uiState.dismissedUnparsed.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        onClick = { selectedTab = if (selectedTab == 2) 0 else 2 },
                        shape = CircleShape,
                        color = if (selectedTab == 2) AppColors.Secondary else AppColors.SecondaryBannerBg
                    ) {
                        val badgeLabel = when {
                            selectedTab == 2 -> "Viewing Unrecognized SMS (Tap to return)"
                            uiState.unparsed.isNotEmpty() -> "${uiState.unparsed.size} Unrecognized SMS need attention"
                            else -> "Manage ${uiState.dismissedUnparsed.size} Dismissed Unrecognized SMS"
                        }
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selectedTab == 2) Color.White else AppColors.OnSecondaryFixedVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(10.dp))
            }

            when (selectedTab) {
                0 -> DraftsList(
                    drafts = uiState.drafts,
                    highConfidenceCount = uiState.highConfidenceDraftCount,
                    categoryMap = categoryMap,
                    onConfirmAllHigh = viewModel::confirmAllHighConfidence,
                    onConfirm = { draft ->
                        viewModel.confirmDraft(draft.id)
                        scope.launch {
                            val res = snackbarHostState.showSnackbar(
                                message = "Confirmed ${draft.merchant}",
                                actionLabel = "Undo",
                                duration = SnackbarDuration.Short
                            )
                            if (res == SnackbarResult.ActionPerformed) viewModel.undoToDraft(draft.id)
                        }
                    },
                    onIgnore = { draft ->
                        viewModel.ignoreDraft(draft.id)
                        scope.launch {
                            val res = snackbarHostState.showSnackbar(
                                message = "Dismissed ${draft.merchant}",
                                actionLabel = "Undo",
                                duration = SnackbarDuration.Short
                            )
                            if (res == SnackbarResult.ActionPerformed) viewModel.undoToDraft(draft.id)
                        }
                    },
                    onEdit = { draft ->
                        editorState = ExpenseEditorInitialState(
                            expenseId = draft.id,
                            amountPaise = draft.amountPaise,
                            merchant = draft.merchant,
                            categoryId = draft.categoryId,
                            occurredAtEpochMs = draft.occurredAtEpochMs,
                            paymentInstrument = draft.paymentInstrument.orEmpty(),
                            direction = draft.direction,
                            notes = draft.notes.orEmpty(),
                            rawSmsSender = draft.rawSmsSender,
                            rawSmsBody = draft.rawSmsBody,
                            isDraft = true,
                            isLowConfidence = draft.parseConfidence == "LOW",
                            syncError = draft.syncError
                        )
                    },
                    onReportLowConfidence = { draft ->
                        val sender = draft.rawSmsSender.orEmpty()
                        val rawBody = draft.rawSmsBody.orEmpty()
                        if (sender.isNotBlank() && rawBody.isNotBlank()) {
                            viewModel.clearReportError()
                            reportingTarget = ReportMaskedSmsTarget(
                                id = draft.id,
                                sender = sender,
                                rawBody = rawBody,
                                maskedBody = SmsMasker.mask(rawBody),
                                isLowConfidenceDraft = true
                            )
                        }
                    }
                )

                1 -> DismissedDraftsList(
                    items = uiState.dismissedDrafts,
                    categoryMap = categoryMap,
                    onEdit = { draft ->
                        editorState = ExpenseEditorInitialState(
                            expenseId = draft.id,
                            amountPaise = draft.amountPaise,
                            merchant = draft.merchant,
                            categoryId = draft.categoryId,
                            occurredAtEpochMs = draft.occurredAtEpochMs,
                            paymentInstrument = draft.paymentInstrument.orEmpty(),
                            direction = draft.direction,
                            notes = draft.notes.orEmpty(),
                            rawSmsSender = draft.rawSmsSender,
                            rawSmsBody = draft.rawSmsBody,
                            isDraft = true,
                            isLowConfidence = draft.parseConfidence == "LOW",
                            syncError = draft.syncError
                        )
                    },
                    onRestore = { draft -> viewModel.undoToDraft(draft.id) },
                    onConfirm = { draft -> viewModel.confirmDraft(draft.id) },
                    onDelete = { draft -> draftPendingDelete = draft }
                )

                else -> UnparsedList(
                    items = uiState.unparsed,
                    dismissedItems = uiState.dismissedUnparsed,
                    onDismiss = viewModel::dismissUnparsed,
                    onRestoreDismissed = viewModel::restoreUnparsed,
                    onDeleteDismissed = viewModel::deleteUnparsed,
                    onLogManually = { item ->
                        editorState = ExpenseEditorInitialState(
                            linkedUnparsedId = item.id,
                            occurredAtEpochMs = item.receivedAtEpochMs,
                            paymentInstrument = "UPI",
                            rawSmsSender = item.sender,
                            rawSmsBody = item.rawBody,
                            isDraft = false
                        )
                    },
                    onReportFormat = { item ->
                        viewModel.clearReportError()
                        reportingTarget = ReportMaskedSmsTarget(
                            id = item.id,
                            sender = item.sender,
                            rawBody = item.rawBody,
                            maskedBody = item.maskedBody,
                            isLowConfidenceDraft = false
                        )
                    }
                )
            }
        }
    }

    editorState?.let { current ->
        ExpenseEditorBottomSheet(
            initial = current,
            categories = uiState.categories,
            onDismiss = { editorState = null },
            onSave = { amount, merchant, catId, occurredMs, instrument, notes, rememberRule, direction ->
                viewModel.saveEditedExpense(
                    existingId = current.expenseId,
                    linkedUnparsedId = current.linkedUnparsedId,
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
                    val label = current.merchant.ifBlank { "draft" }
                    viewModel.deleteDraft(id)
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
            },
            onReportFormat = if (
                current.isLowConfidence &&
                current.expenseId != null &&
                !current.rawSmsSender.isNullOrBlank() &&
                !current.rawSmsBody.isNullOrBlank()
            ) {
                {
                    editorState = null
                    viewModel.clearReportError()
                    reportingTarget = ReportMaskedSmsTarget(
                        id = current.expenseId,
                        sender = current.rawSmsSender,
                        rawBody = current.rawSmsBody,
                        maskedBody = SmsMasker.mask(current.rawSmsBody),
                        isLowConfidenceDraft = true
                    )
                }
            } else {
                null
            }
        )
    }

    reportingTarget?.let { target ->
        ReportMaskedSmsDialog(
            target = target,
            isSubmitting = uiState.isReporting,
            errorMessage = uiState.reportError,
            onDismiss = { reportingTarget = null },
            onSubmit = { maskedBody ->
                val onSuccess: () -> Unit = {
                    reportingTarget = null
                    scope.launch {
                        snackbarHostState.showSnackbar("Masked template submitted")
                    }
                }
                if (target.isLowConfidenceDraft) {
                    viewModel.submitDraftMaskedReport(target.id, maskedBody, onSuccess)
                } else {
                    viewModel.submitMaskedReport(target.id, maskedBody, onSuccess)
                }
            }
        )
    }

    draftPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { draftPendingDelete = null },
            title = { Text("Delete Draft?") },
            text = { Text("Delete ${target.merchant} (${CurrencyFormatter.formatPaise(target.amountPaise)})? You can undo right after.") },
            confirmButton = {
                Button(
                    onClick = {
                        draftPendingDelete = null
                        viewModel.deleteDraft(target.id)
                        scope.launch {
                            val res = snackbarHostState.showSnackbar(
                                message = "Deleted ${target.merchant}",
                                actionLabel = "Undo",
                                duration = SnackbarDuration.Short
                            )
                            if (res == SnackbarResult.ActionPerformed) {
                                viewModel.restoreExpense(target.id)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { draftPendingDelete = null }) { Text("Cancel") }
            }
        )
    }

    if (showSyncDurationSheet) {
        SyncDurationBottomSheet(
            lastInboxSyncEpochMs = uiState.lastInboxSyncEpochMs,
            onDismiss = { showSyncDurationSheet = false },
            onSelectDuration = { daysBack ->
                showSyncDurationSheet = false
                val hasSmsPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_SMS
                ) == PackageManager.PERMISSION_GRANTED
                if (hasSmsPermission) {
                    viewModel.syncInbox(daysBack)
                } else {
                    pendingSyncDaysBack = daysBack
                    permissionLauncher.launch(
                        arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
                    )
                }
            }
        )
    }
}

@Composable
private fun SegmentedPillTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun DraftsList(
    drafts: List<LocalExpenseEntity>,
    highConfidenceCount: Int,
    categoryMap: Map<String, LocalCategoryEntity>,
    onConfirmAllHigh: () -> Unit,
    onConfirm: (LocalExpenseEntity) -> Unit,
    onIgnore: (LocalExpenseEntity) -> Unit,
    onEdit: (LocalExpenseEntity) -> Unit,
    onReportLowConfidence: (LocalExpenseEntity) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (highConfidenceCount > 1) {
            item {
                OutlinedButton(
                    onClick = onConfirmAllHigh,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Confirm All High-Confidence ($highConfidenceCount)")
                }
            }
        }
        if (drafts.isEmpty()) {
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
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("All caught up!", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "No pending SMS drafts to review right now.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(drafts, key = { it.id }) { draft ->
                DraftCard(
                    draft = draft,
                    category = categoryMap[draft.categoryId],
                    onConfirm = { onConfirm(draft) },
                    onIgnore = { onIgnore(draft) },
                    onEdit = { onEdit(draft) },
                    onReportLowConfidence = { onReportLowConfidence(draft) }
                )
            }
        }
    }
}

@Composable
private fun DraftCard(
    draft: LocalExpenseEntity,
    category: LocalCategoryEntity?,
    onConfirm: () -> Unit,
    onIgnore: () -> Unit,
    onEdit: () -> Unit,
    onReportLowConfidence: () -> Unit
) {
    var expandedSms by remember(draft.id) { mutableStateOf(false) }
    val catColor = CategoryIconMapper.colorFor(category?.colorHex ?: "#94A3B8")
    val relativeTime = formatRelativeTime(draft.occurredAtEpochMs)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shadowElevation = 1.dp,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Row: Sender badge + Draft pill | Amount + time
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!draft.rawSmsSender.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Text(
                                text = draft.rawSmsSender,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = AppColors.SecondaryFixed.copy(alpha = 0.7f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = AppColors.OnSecondaryFixedVariant,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (draft.parseConfidence == "LOW") "Low Confidence" else "Draft",
                                style = MaterialTheme.typography.labelSmall,
                                color = AppColors.OnSecondaryFixedVariant,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    val normalizedDirection = ExpenseDirection.normalize(draft.direction)
                    val isCredit = normalizedDirection == ExpenseDirection.CREDIT
                    val isTransfer = normalizedDirection == ExpenseDirection.TRANSFER
                    Text(
                        text = when {
                            isCredit -> "+ ${CurrencyFormatter.formatPaise(draft.amountPaise)}"
                            isTransfer -> "⇄ ${CurrencyFormatter.formatPaise(draft.amountPaise)}"
                            else -> CurrencyFormatter.formatPaise(draft.amountPaise)
                        },
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFeatureSettings = "tnum",
                            fontSize = 21.sp
                        ),
                        fontWeight = FontWeight.Bold,
                        color = when {
                            isCredit -> Color(0xFF15803D)
                            isTransfer -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                    )
                    Text(
                        text = when {
                            isCredit -> "Credit · $relativeTime"
                            isTransfer -> "Transfer · $relativeTime"
                            else -> relativeTime
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isCredit) Color(0xFF15803D) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Middle Row: Category Icon + Merchant + Category pill & account
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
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
                        contentDescription = category?.name,
                        tint = catColor,
                        modifier = Modifier.size(21.dp)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = draft.merchant,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Text(
                                text = category?.name ?: "Other",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        val meta = listOfNotNull(
                            draft.paymentInstrument?.takeIf { it.isNotBlank() },
                            draft.accountLast4?.takeIf { it.isNotBlank() }?.let { "XX$it" }
                        ).joinToString(" ")
                        if (meta.isNotEmpty()) {
                            Text(
                                text = "• $meta",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Raw SMS snippet box
            if (!draft.rawSmsBody.isNullOrBlank()) {
                Surface(
                    onClick = { expandedSms = !expandedSms },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sms,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(15.dp)
                        )
                        Text(
                            text = draft.rawSmsBody,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (expandedSms) 10 else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onIgnore,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Dismiss", fontWeight = FontWeight.SemiBold)
                }

                Button(
                    onClick = onConfirm,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.weight(1.6f)
                ) {
                    Icon(Icons.Rounded.CheckCircleOutline, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Confirm Expense", fontWeight = FontWeight.SemiBold)
                }
            }

            if (draft.parseConfidence == "LOW" && !draft.rawSmsSender.isNullOrBlank() && !draft.rawSmsBody.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onReportLowConfidence) {
                        Text("Report SMS Format for Better Rule")
                    }
                }
            }
        }
    }
}

@Composable
private fun DismissedDraftsList(
    items: List<LocalExpenseEntity>,
    categoryMap: Map<String, LocalCategoryEntity>,
    onEdit: (LocalExpenseEntity) -> Unit,
    onRestore: (LocalExpenseEntity) -> Unit,
    onConfirm: (LocalExpenseEntity) -> Unit,
    onDelete: (LocalExpenseEntity) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (items.isEmpty()) {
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
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("No dismissed drafts", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Dismissed SMS drafts will appear here if you need to restore them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(items, key = { it.id }) { item ->
                val cat = categoryMap[item.categoryId]
                val normalizedDirection = ExpenseDirection.normalize(item.direction)
                val isCredit = normalizedDirection == ExpenseDirection.CREDIT
                val isTransfer = normalizedDirection == ExpenseDirection.TRANSFER
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEdit(item) }
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.merchant, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${cat?.name ?: "Other"} · ${formatRelativeTime(item.occurredAtEpochMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = when {
                                    isCredit -> "+ ${CurrencyFormatter.formatPaise(item.amountPaise)}"
                                    isTransfer -> "⇄ ${CurrencyFormatter.formatPaise(item.amountPaise)}"
                                    else -> CurrencyFormatter.formatPaise(item.amountPaise)
                                },
                                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    isCredit -> Color(0xFF15803D)
                                    isTransfer -> MaterialTheme.colorScheme.onSurfaceVariant
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                            )
                            androidx.compose.material3.IconButton(onClick = { onDelete(item) }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete dismissed draft",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onRestore(item) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Move to Pending")
                            }
                            Button(
                                onClick = { onConfirm(item) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Confirm")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UnparsedList(
    items: List<LocalUnparsedSmsEntity>,
    dismissedItems: List<LocalUnparsedSmsEntity>,
    onDismiss: (String) -> Unit,
    onRestoreDismissed: (String) -> Unit,
    onDeleteDismissed: (String) -> Unit,
    onLogManually: (LocalUnparsedSmsEntity) -> Unit,
    onReportFormat: (LocalUnparsedSmsEntity) -> Unit
) {
    var showDismissedSection by remember { mutableStateOf(items.isEmpty() && dismissedItems.isNotEmpty()) }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(items, key = { it.id }) { item ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(item.sender, style = MaterialTheme.typography.titleMedium)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = item.failureReason,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Text(
                        text = item.rawBody,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onLogManually(item) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Log Manually")
                        }
                        if (item.status != UnparsedSmsStatus.REPORTED) {
                            OutlinedButton(
                                onClick = { onReportFormat(item) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Report Format")
                            }
                        }
                        TextButton(onClick = { onDismiss(item.id) }) {
                            Text("Dismiss")
                        }
                    }
                }
            }
        }

        if (dismissedItems.isNotEmpty()) {
            item {
                Surface(
                    onClick = { showDismissedSection = !showDismissedSection },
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
                        Text(
                            text = "Dismissed Unrecognized (${dismissedItems.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            imageVector = if (showDismissedSection) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (showDismissedSection) {
                items(dismissedItems, key = { "dismissed_${it.id}" }) { item ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(item.sender, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = formatRelativeTime(item.receivedAtEpochMs),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = item.rawBody,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onRestoreDismissed(item.id) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Restore")
                                }
                                TextButton(onClick = { onDeleteDismissed(item.id) }) {
                                    Text("Delete", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatRelativeTime(epochMs: Long): String {
    val diffMs = maxOf(0L, System.currentTimeMillis() - epochMs)
    val mins = TimeUnit.MILLISECONDS.toMinutes(diffMs)
    return when {
        mins < 1 -> "Just now"
        mins < 60 -> "$mins mins ago"
        mins < 24 * 60 -> "${TimeUnit.MILLISECONDS.toHours(diffMs)} hrs ago"
        else -> {
            val zone = ZoneId.systemDefault()
            val date = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
            val today = LocalDate.now(zone)
            if (date == today.minusDays(1)) "Yesterday" else REVIEW_DATE_FMT.format(date)
        }
    }
}

private fun formatLastSync(epochMs: Long): String {
    if (epochMs <= 0L) return "Not synced yet"
    val diffMs = maxOf(0L, System.currentTimeMillis() - epochMs)
    val mins = TimeUnit.MILLISECONDS.toMinutes(diffMs)
    return when {
        mins < 1 -> "Last synced just now"
        mins < 60 -> "Last synced ${mins}m ago"
        else -> {
            val hrs = TimeUnit.MILLISECONDS.toHours(diffMs)
            if (hrs < 24) "Last synced ${hrs}h ago" else "Last synced ${TimeUnit.MILLISECONDS.toDays(diffMs)}d ago"
        }
    }
}

private data class SyncDurationOption(
    val daysBack: Int?,
    val title: String,
    val subtitle: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SyncDurationBottomSheet(
    lastInboxSyncEpochMs: Long,
    onDismiss: () -> Unit,
    onSelectDuration: (Int?) -> Unit
) {
    val hasPreviousSync = lastInboxSyncEpochMs > 0L
    val options = remember(lastInboxSyncEpochMs) {
        listOf(
            SyncDurationOption(
                daysBack = null,
                title = "Since last sync",
                subtitle = if (hasPreviousSync) {
                    formatLastSync(lastInboxSyncEpochMs)
                } else {
                    "No previous sync (scans last 30 days)"
                }
            ),
            SyncDurationOption(
                daysBack = 7,
                title = "Last 7 days",
                subtitle = "Extract transactions from the past week"
            ),
            SyncDurationOption(
                daysBack = 30,
                title = "Last 30 days",
                subtitle = "Extract transactions from the past month"
            ),
            SyncDurationOption(
                daysBack = 90,
                title = "Last 90 days",
                subtitle = "Extract transactions from the past 3 months"
            )
        )
    }
    var selectedDaysBack by remember(lastInboxSyncEpochMs) {
        mutableStateOf<Int?>(if (hasPreviousSync) null else 30)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Sync SMS Inbox",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Select how far back to extract transactions from your SMS inbox.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { option ->
                    val isSelected = selectedDaysBack == option.daysBack
                    Surface(
                        onClick = { selectedDaysBack = option.daysBack },
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.dp else 0.5.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { selectedDaysBack = option.daysBack }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = option.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = option.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = { onSelectDuration(selectedDaysBack) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Sync Now")
                }
            }
        }
    }
}
