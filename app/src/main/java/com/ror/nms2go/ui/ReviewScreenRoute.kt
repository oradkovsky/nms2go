package com.ror.nms2go.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ror.nms2go.ParsedExcel

@Composable
fun ReviewScreenRoute(
    parsedExcel: ParsedExcel?,
    orderQuantities: Map<Int, Int>,
    onQuantityChange: (index: Int, quantity: Int) -> Unit,
    onOrderSent: () -> Unit,
    onBack: () -> Unit
) {
    val viewModel = hiltViewModel<ReviewViewModel, ReviewViewModel.Factory>(
        creationCallback = { factory ->
            factory.create(parsedExcel, orderQuantities)
        }
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.quantityChangeEvent.collect { (index, quantity) ->
            onQuantityChange(index, quantity)
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.orderSent.collect { onOrderSent() }
    }

    ReviewScreen(
        uiState = uiState,
        onQuantityChange = viewModel::onQuantityChange,
        onOrderRequested = viewModel::onOrderRequested,
        onConfirmOrder = viewModel::onConfirmOrder,
        onDismissConfirm = viewModel::onDismissConfirm,
        onBack = onBack
    )
}
