package com.ror.nms2go.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ror.nms2go.ExcelRow
import com.ror.nms2go.ParsedExcel
import com.ror.nms2go.R
import java.util.Locale

private const val PAGE_SIZE = 20
private const val MAX_QUANTITY = 9999

@Composable
fun ParsedScreen(
    parsed: ParsedExcel,
    quantities: Map<Int, Int>,
    onQuantityChange: (index: Int, quantity: Int) -> Unit,
    onBack: () -> Unit,
    isLoading: Boolean = false,
    orderLoadingProgress: Pair<Int, Int>? = null
) {
    BackHandler { onBack() }

    var query by rememberSaveable { mutableStateOf("") }
    var page by rememberSaveable { mutableIntStateOf(0) }

    val filteredWithIndex = remember(parsed.rows, query) {
        val tokens = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        parsed.rows.withIndex()
            .filter { (_, row) ->
                tokens.isEmpty() || tokens.all { token ->
                    row.article.contains(token, ignoreCase = true)
                }
            }
            .sortedWith(
                compareBy<IndexedValue<ExcelRow>> { it.value.price ?: Double.MAX_VALUE }
                    .thenBy { it.value.counteragent.lowercase() }
            )
    }
    val totalPages = maxOf((filteredWithIndex.size + PAGE_SIZE - 1) / PAGE_SIZE, 1)
    val safePage = page.coerceIn(0, totalPages - 1)
    val pageItems = filteredWithIndex.drop(safePage * PAGE_SIZE).take(PAGE_SIZE)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        val summaryText = if (parsed.dateAsString.isBlank()) {
            // New format: supplier already contains "Vendor (date)" – collapse empty date part
            stringResource(
                R.string.parsed_summary,
                parsed.supplier,
                "",
                parsed.rows.size
            ).replace(" ·  · ", " · ").trim()
        } else {
            stringResource(
                R.string.parsed_summary,
                parsed.supplier,
                parsed.dateAsString,
                parsed.rows.size
            )
        }
        Text(
            text = summaryText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        if (isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            orderLoadingProgress?.let { (loaded, total) ->
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (total > 0) "Завантажено $loaded/$total постачальників, завантаження..." else "Завантаження...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        OutlinedTextField(
            value = query,
            onValueChange = { newValue ->
                query = newValue
                page = 0
            },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.parsed_filter_hint)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = {
                        query = ""
                        page = 0
                    }) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.parsed_filter_clear)
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().debugTestTag("parsedFilter")
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.parsed_qty_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        if (filteredWithIndex.isEmpty()) {
            Text(
                text = stringResource(R.string.parsed_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Text(
                text = stringResource(R.string.parsed_page_info, filteredWithIndex.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                itemsIndexed(pageItems) { _, indexedRow ->
                    val index = indexedRow.index
                    ParsedRowView(
                        row = indexedRow.value,
                        quantity = quantities[index] ?: 0,
                        onQuantityChange = { newQuantity ->
                            onQuantityChange(index, newQuantity.coerceIn(0, MAX_QUANTITY))
                        }
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val compact = maxWidth < 360.dp
                val buttonPadding = if (compact) 8.dp else 12.dp
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { page = safePage - 1 },
                        enabled = safePage > 0,
                        contentPadding = PaddingValues(horizontal = buttonPadding)
                    ) {
                        Text(
                            text = stringResource(R.string.parsed_prev),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = stringResource(R.string.parsed_page_of, safePage + 1, totalPages),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                    )
                    TextButton(
                        onClick = { page = safePage + 1 },
                        enabled = safePage < totalPages - 1,
                        contentPadding = PaddingValues(horizontal = buttonPadding)
                    ) {
                        Text(
                            text = stringResource(R.string.parsed_next),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ParsedRowView(
    row: ExcelRow,
    quantity: Int,
    onQuantityChange: (Int) -> Unit
) {
    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            if (row.counteragent.isNotBlank()) {
                Text(
                    text = row.counteragent,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(
                text = row.article,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (row.vendor.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = row.vendor,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = row.price?.let { String.format(Locale.US, "%.2f", it) }.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                QuantityStepper(
                    quantity = quantity,
                    onQuantityChange = onQuantityChange
                )
            }
        }
    }
}

@Composable
internal fun QuantityStepper(
    quantity: Int,
    onQuantityChange: (Int) -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }
    var dialogText by remember { mutableStateOf(TextFieldValue("")) }
    var dialogError by remember { mutableStateOf<String?>(null) }
    val errorInvalid = stringResource(R.string.quantity_dialog_error_invalid)
    val errorRange = stringResource(R.string.quantity_dialog_error_range)
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(showDialog) {
        if (showDialog) {
            // Ensure dialog is composed before requesting focus
            kotlinx.coroutines.delay(100)
            try {
                focusRequester.requestFocus()
            } catch (_: Exception) {
            }
        }
    }

    Row(
        modifier = Modifier
            .width(128.dp)
            .height(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StepperButton(
            enabled = quantity > 0,
            onClick = { onQuantityChange(quantity - 1) }
        ) {
            Text(
                text = "−",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        VerticalDivider(
            modifier = Modifier.height(26.dp),
            color = MaterialTheme.colorScheme.outlineVariant
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(40.dp)
                .clickable {
                    val text = quantity.toString()
                    dialogText = TextFieldValue(
                        text = text,
                        selection = TextRange(0, text.length)
                    )
                    dialogError = null
                    showDialog = true
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = quantity.toString(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        VerticalDivider(
            modifier = Modifier.height(26.dp),
            color = MaterialTheme.colorScheme.outlineVariant
        )
        StepperButton(
            enabled = quantity < MAX_QUANTITY,
            onClick = { onQuantityChange(quantity + 1) }
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = stringResource(R.string.parsed_qty_add)
            )
        }
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(stringResource(R.string.quantity_dialog_title)) },
            text = {
                OutlinedTextField(
                    value = dialogText,
                    onValueChange = { newValue ->
                        // Allow only digits, empty is allowed for editing
                        val filtered = newValue.text.filter { it.isDigit() }
                        // Limit to 4 digits to avoid overflow, but validate 0..1000 later
                        if (filtered.length <= 4) {
                            val parsed = filtered.toIntOrNull()
                            dialogError = when {
                                filtered.isEmpty() -> null
                                parsed == null -> errorInvalid
                                parsed > 1000 -> errorRange
                                else -> null
                            }
                            dialogText = newValue.copy(
                                text = filtered,
                                selection = TextRange(filtered.length)
                            )
                        }
                    },
                    singleLine = true,
                    isError = dialogError != null,
                    supportingText = {
                        if (dialogError != null) {
                            Text(dialogError!!)
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    placeholder = { Text("0") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = dialogText.text.toIntOrNull()
                        if (parsed != null && parsed in 0..1000) {
                            onQuantityChange(parsed.coerceIn(0, MAX_QUANTITY))
                            showDialog = false
                        } else if (dialogText.text.isEmpty()) {
                            onQuantityChange(0)
                            showDialog = false
                        }
                    },
                    enabled = dialogError == null && dialogText.text.toIntOrNull() != null && dialogText.text.toIntOrNull() in 0..1000
                ) {
                    Text(stringResource(R.string.quantity_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text(stringResource(R.string.quantity_dialog_cancel))
                }
            }
        )
    }
}

@Composable
private fun StepperButton(
    enabled: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .width(40.dp)
            .height(40.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}