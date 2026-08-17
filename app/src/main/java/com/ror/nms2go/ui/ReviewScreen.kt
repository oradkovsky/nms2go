package com.ror.nms2go.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ror.nms2go.ExcelRow
import com.ror.nms2go.ParsedExcel
import com.ror.nms2go.R

private const val MAX_QUANTITY = 9999

internal const val ORDER_BUTTON_TAG = "orderButton"

@Composable
fun ReviewScreen(
    parsed: ParsedExcel,
    quantities: Map<Int, Int>,
    onQuantityChange: (index: Int, quantity: Int) -> Unit,
    onOrder: () -> Unit,
    onBack: () -> Unit,
    sending: Boolean = false,
    error: String? = null
) {
    BackHandler { onBack() }

    var showConfirm by remember { mutableStateOf(false) }

    val chosen = parsed.rows.withIndex()
        .filter { (index, _) -> (quantities[index] ?: 0) > 0 }
        .sortedWith(
            compareBy<IndexedValue<ExcelRow>> { it.value.price ?: Double.MAX_VALUE }
                .thenBy { it.value.counteragent.lowercase() }
        )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp)
    ) {
        if (chosen.isEmpty()) {
            Text(
                text = stringResource(R.string.review_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = onBack) {
                Text(text = stringResource(R.string.back))
            }
        } else {
            val totalUnits = chosen.sumOf { quantities[it.index] ?: 0 }
            Text(
                text = stringResource(R.string.review_summary, chosen.size, totalUnits),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(chosen, key = { it.index }) { indexedRow ->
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
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { showConfirm = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ORDER_BUTTON_TAG),
                enabled = !sending
            ) {
                if (sending) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = stringResource(
                        if (sending) R.string.review_sending else R.string.review_order_button
                    )
                )
            }
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = {
                Text(text = stringResource(R.string.review_order_dialog_title))
            },
            text = {
                Text(text = stringResource(R.string.review_order_dialog_message))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirm = false
                        onOrder()
                    }
                ) {
                    Text(text = stringResource(R.string.review_order_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) {
                    Text(text = stringResource(R.string.review_order_dialog_cancel))
                }
            }
        )
    }
}
