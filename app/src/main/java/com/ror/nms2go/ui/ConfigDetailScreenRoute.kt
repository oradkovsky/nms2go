package com.ror.nms2go.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun ConfigDetailScreenRoute(
    onBack: () -> Unit,
    viewModel: ConfigDetailViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(uiState) {
        if ((uiState as? ConfigDetailUiState.Content)?.saveState == ConfigSaveState.Saved) onBack()
    }

    ConfigDetailScreen(
        uiState = uiState,
        canSave = viewModel::canSave,
        onSave = viewModel::save,
        onClearValidationErrors = viewModel::clearValidationErrors,
        onDelete = viewModel::delete,
        onBack = onBack
    )
}
