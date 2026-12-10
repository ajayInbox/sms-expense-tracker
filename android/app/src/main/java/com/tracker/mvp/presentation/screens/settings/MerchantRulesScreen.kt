package com.tracker.mvp.presentation.screens.settings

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tracker.mvp.data.local.entity.LocalCategoryEntity
import com.tracker.mvp.data.local.entity.LocalMerchantRuleEntity
import com.tracker.mvp.presentation.components.CategoryIconMapper
import com.tracker.mvp.presentation.theme.AppColors

private data class MerchantRuleEditorTarget(
    val initialKeyword: String = "",
    val initialCategoryId: String = "cat_other",
    val lockKeyword: Boolean = false,
    val title: String = "New Merchant Rule"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MerchantRulesScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val categoryMap = remember(uiState.categories) { uiState.categories.associateBy { it.id } }

    var editorTarget by remember { mutableStateOf<MerchantRuleEditorTarget?>(null) }
    var rulePendingDelete by remember { mutableStateOf<LocalMerchantRuleEntity?>(null) }

    val userOverrides = remember(uiState.merchantRules) {
        uiState.merchantRules.filter { it.isUserOverride }
    }
    val defaultRules = remember(uiState.merchantRules) {
        uiState.merchantRules.filter { !it.isUserOverride }
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Merchant Rules", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editorTarget = MerchantRuleEditorTarget(
                        initialCategoryId = uiState.categories.firstOrNull()?.id ?: "cat_other",
                        title = "Add Merchant Rule"
                    )
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add merchant rule")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Text(
                    text = "CUSTOM RULES (${userOverrides.size})",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (userOverrides.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "No custom merchant rules yet",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Tap + to add a merchant mapping, or check \"Always categorize\" while editing an expense.",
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
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            userOverrides.forEachIndexed { idx, rule ->
                                MerchantRuleRow(
                                    rule = rule,
                                    category = categoryMap[rule.categoryId],
                                    onEdit = {
                                        editorTarget = MerchantRuleEditorTarget(
                                            initialKeyword = rule.keyword,
                                            initialCategoryId = rule.categoryId,
                                            lockKeyword = true,
                                            title = "Edit Merchant Rule"
                                        )
                                    },
                                    onDelete = { rulePendingDelete = rule }
                                )
                                if (idx < userOverrides.lastIndex) {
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

            if (defaultRules.isNotEmpty()) {
                item {
                    Text(
                        text = "DEFAULT KEYWORD RULES (${defaultRules.size})",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                items(defaultRules, key = { it.id }) { rule ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        MerchantRuleRow(
                            rule = rule,
                            category = categoryMap[rule.categoryId],
                            onEdit = {
                                editorTarget = MerchantRuleEditorTarget(
                                    initialKeyword = rule.keyword,
                                    initialCategoryId = rule.categoryId,
                                    lockKeyword = true,
                                    title = "Override Default Rule"
                                )
                            },
                            onDelete = null
                        )
                    }
                }
            }
        }
    }

    editorTarget?.let { target ->
        var keywordText by remember(target) { mutableStateOf(target.initialKeyword) }
        var selectedCatId by remember(target) { mutableStateOf(target.initialCategoryId) }

        AlertDialog(
            onDismissRequest = { if (!uiState.isSavingMerchantRule) editorTarget = null },
            title = { Text(target.title) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = keywordText,
                        onValueChange = { keywordText = it },
                        label = { Text("Merchant Keyword") },
                        enabled = !target.lockKeyword,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Category", style = MaterialTheme.typography.labelMedium)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        uiState.categories.forEach { cat ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedCatId = cat.id }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedCatId == cat.id,
                                    onClick = { selectedCatId = cat.id }
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(cat.name, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveMerchantRule(keywordText, selectedCatId)
                        editorTarget = null
                    },
                    enabled = keywordText.trim().isNotEmpty() && !uiState.isSavingMerchantRule
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { editorTarget = null },
                    enabled = !uiState.isSavingMerchantRule
                ) { Text("Cancel") }
            }
        )
    }

    rulePendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!uiState.isSavingMerchantRule) rulePendingDelete = null },
            title = { Text("Delete Merchant Rule?") },
            text = {
                Text("Remove custom categorization rule for \"${target.keyword}\"?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        rulePendingDelete = null
                        viewModel.deleteMerchantRule(target)
                    },
                    enabled = !uiState.isSavingMerchantRule,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { rulePendingDelete = null },
                    enabled = !uiState.isSavingMerchantRule
                ) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun MerchantRuleRow(
    rule: LocalMerchantRuleEntity,
    category: LocalCategoryEntity?,
    onEdit: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val catColor = CategoryIconMapper.colorFor(category?.colorHex ?: "#94A3B8")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(catColor.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = CategoryIconMapper.iconFor(category?.iconKey ?: "category"),
                contentDescription = category?.name,
                tint = catColor,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = rule.keyword,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = category?.name ?: rule.categoryId,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (rule.isUserOverride) {
                        AppColors.SecondaryFixed.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }
                ) {
                    Text(
                        text = if (rule.isUserOverride) "Custom" else "Default",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (rule.isUserOverride) {
                            AppColors.OnSecondaryFixedVariant
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }
        IconButton(onClick = onEdit) {
            Icon(
                imageVector = Icons.Rounded.Edit,
                contentDescription = "Edit rule",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete rule",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
