package com.ror.nms2go.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ror.nms2go.ParsedExcel

@Composable
fun ParsedScreenRoute(
    parsedExcel: ParsedExcel?,
    orderQuantities: Map<Int, Int>,
    isLoading: Boolean,
    orderLoadingProgress: Pair<Int, Int>?,
    onQuantityChange: (index: Int, quantity: Int) -> Unit,
    onBack: () -> Unit,
    viewModel: ParsedViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(parsedExcel, orderQuantities, isLoading, orderLoadingProgress) {
        viewModel.updateData(
            parsedExcel,
            orderQuantities,
            isLoading && orderLoadingProgress != null,
            orderLoadingProgress
        )
    }
    LaunchedEffect(viewModel) {
        viewModel.quantityChangeEvent.collect { (index, quantity) ->
            onQuantityChange(index, quantity)
        }
    }

    ParsedScreen(
        uiState = uiState,
        onQueryChange = viewModel::onQueryChange,
        onClearQuery = viewModel::onClearQuery,
        onPageChange = viewModel::onPageChange,
        onQuantityChange = viewModel::onQuantityChange,
        onBack = onBack
    )
}
