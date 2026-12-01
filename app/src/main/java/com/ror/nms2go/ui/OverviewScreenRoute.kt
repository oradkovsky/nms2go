package com.ror.nms2go.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ror.nms2go.data.SenderOverview

@Composable
fun OverviewScreenRoute(
    loading: Boolean,
    statusText: String,
    overviewResults: List<SenderOverview>,
    onLoad: () -> Unit,
    onParseItem: (SenderOverview) -> Unit,
    onNavigateToConfig: () -> Unit,
    viewModel: OverviewViewModel = hiltViewModel()
) {
    val uiModel by viewModel.uiModel.collectAsStateWithLifecycle()

    LaunchedEffect(loading, statusText, overviewResults) {
        viewModel.updateData(loading, statusText, overviewResults)
    }
    LaunchedEffect(viewModel) {
        viewModel.loadRequests.collect { onLoad() }
    }
    LaunchedEffect(viewModel) {
        viewModel.parseItemRequests.collect(onParseItem)
    }

    OverviewScreen(
        uiModel = uiModel,
        onItemClicked = viewModel::onItemClicked,
        onNavigateToConfig = onNavigateToConfig
    )
}
