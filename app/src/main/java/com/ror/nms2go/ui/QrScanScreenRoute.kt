package com.ror.nms2go.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun QrScanScreenRoute(
    onBack: () -> Unit,
    viewModel: QrScanViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.uiState.collect { state ->
            if (state is QrScanUiState.Success) {
                onBack()
                viewModel.consumeSuccess()
            }
        }
    }

    QrScanScreen(
        uiState = uiState,
        onRawScanned = viewModel::handleRawScanned,
        onBack = onBack
    )
}
