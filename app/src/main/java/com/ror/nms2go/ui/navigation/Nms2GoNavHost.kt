package com.ror.nms2go.ui.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.ror.nms2go.ParsedExcel
import com.ror.nms2go.data.SenderOverview
import com.ror.nms2go.ui.ConfigDetailScreenRoute
import com.ror.nms2go.ui.ConfigScreenRoute
import com.ror.nms2go.ui.OrderDetailScreen
import com.ror.nms2go.ui.OrdersHistoryScreen
import com.ror.nms2go.ui.OverviewScreenRoute
import com.ror.nms2go.ui.ParsedScreenRoute
import com.ror.nms2go.ui.QrScanScreenRoute
import com.ror.nms2go.ui.ReviewScreen
import com.ror.nms2go.ui.ReviewViewModel

@Composable
fun Nms2GoNavHost(
    navController: NavHostController,
    loading: Boolean,
    statusText: String,
    overviewResults: List<SenderOverview>,
    onLoad: () -> Unit,
    onParseItem: (SenderOverview) -> Unit,
    parsedExcel: ParsedExcel?,
    orderQuantities: Map<Int, Int>,
    onQuantityChange: (index: Int, quantity: Int) -> Unit,
    orderLoadingProgress: Pair<Int, Int>?,
    onOrderSent: () -> Unit,
    onBackToOverview: () -> Unit,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = Destinations.OVERVIEW,
        modifier = modifier,
        enterTransition = { slideInForward() },
        exitTransition = { slideOutForward() },
        popEnterTransition = { slideInBack() },
        popExitTransition = { slideOutBack() }
    ) {
        composable(Destinations.OVERVIEW) {
            OverviewScreenRoute(
                loading = loading,
                statusText = statusText,
                overviewResults = overviewResults,
                onLoad = onLoad,
                onParseItem = onParseItem,
                onNavigateToConfig = {
                    navController.navigate(Destinations.CONFIG) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            )
        }
        composable(Destinations.CONFIG) {
            ConfigScreenRoute(
                onAdd = {
                    navController.navigate("config_detail")
                },
                onEdit = { senderEmail ->
                    navController.navigate(
                        "config_detail?${DestinationArgs.SENDER_EMAIL}=${Uri.encode(senderEmail)}"
                    )
                },
                onScanQr = {
                    navController.navigate(Destinations.QR_SCAN)
                }
            )
        }
        composable(Destinations.QR_SCAN) {
            QrScanScreenRoute(
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = Destinations.CONFIG_DETAIL,
            arguments = listOf(
                navArgument(DestinationArgs.SENDER_EMAIL) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) {
            ConfigDetailScreenRoute(
                onBack = { navController.popBackStack() }
            )
        }
        composable(Destinations.PARSED) {
            ParsedScreenRoute(
                parsedExcel = parsedExcel,
                orderQuantities = orderQuantities,
                isLoading = loading,
                orderLoadingProgress = orderLoadingProgress,
                onQuantityChange = onQuantityChange,
                onBack = onBackToOverview
            )
        }
        composable(Destinations.REVIEW) {
            val reviewViewModel =
                hiltViewModel<ReviewViewModel, ReviewViewModel.Factory>(
                    creationCallback = { factory ->
                        factory.create(parsedExcel, orderQuantities)
                    }
                )
            val reviewUiState by reviewViewModel.uiState.collectAsState()
            LaunchedEffect(reviewViewModel) {
                reviewViewModel.quantityChangeEvent.collect { (index, qty) ->
                    onQuantityChange(index, qty)
                }
            }
            LaunchedEffect(reviewViewModel) {
                reviewViewModel.orderSent.collect {
                    onOrderSent()
                }
            }
            ReviewScreen(
                uiState = reviewUiState,
                onQuantityChange = reviewViewModel::onQuantityChange,
                onOrderRequested = reviewViewModel::onOrderRequested,
                onConfirmOrder = reviewViewModel::onConfirmOrder,
                onDismissConfirm = reviewViewModel::onDismissConfirm,
                onBack = { navController.popBackStack() }
            )
        }
        composable(Destinations.ORDERS) {
            OrdersHistoryScreen(
                onOrderClick = { orderId ->
                    navController.navigate(OrderDetailRoute(orderId))
                }
            )
        }
        composable<OrderDetailRoute> {
            OrderDetailScreen(
                onBack = { navController.popBackStack() }
            )
        }
    }
}
