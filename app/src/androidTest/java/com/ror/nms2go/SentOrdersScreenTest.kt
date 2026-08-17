package com.ror.nms2go

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import com.ror.nms2go.data.OrderItemEntity
import com.ror.nms2go.data.OrderStatus
import com.ror.nms2go.data.SentOrderEntity
import com.ror.nms2go.data.SentOrderWithItems
import com.ror.nms2go.ui.Nms2GoApp
import com.ror.nms2go.ui.OrderDetailScreen
import com.ror.nms2go.ui.OrdersHistoryScreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SentOrdersScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val appContext: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun formatTs(epochMillis: Long): String =
        SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US).format(Date(epochMillis))

    private fun order(
        id: Long = 1,
        company: String = "Альба",
        senderEmail: String = "alba@example.com",
        receiverEmail: String = "pharmacy@example.com",
        subject: String = "Order Альба 2024-11-14 10:00",
        status: String = OrderStatus.SENT,
        error: String? = null,
        items: List<OrderItemEntity> = listOf(
            OrderItemEntity(id = 10, orderId = id, code = "C1", name = "Парацетамол", price = 12.5, quantity = 3),
            OrderItemEntity(id = 11, orderId = id, code = "C2", name = "Ібупрофен", price = 95.0, quantity = 1)
        )
    ): SentOrderWithItems = SentOrderWithItems(
        order = SentOrderEntity(
            id = id,
            sentAt = 1_700_000_000_000L,
            company = company,
            senderEmail = senderEmail,
            receiverEmail = receiverEmail,
            subject = subject,
            status = status,
            error = error
        ),
        items = items
    )

    @Test
    fun emptyOrdersHistory_showsEmptyState() {
        rule.setContent {
            OrdersHistoryScreen(orders = emptyList(), onOrderClick = {})
        }

        rule.onNodeWithText(appContext.getString(R.string.orders_empty)).assertIsDisplayed()
        rule.onNodeWithText(appContext.getString(R.string.orders_empty_hint)).assertIsDisplayed()
    }

    @Test
    fun ordersHistory_showsOrderSummaryAndStatus() {
        val orders = listOf(
            order(id = 1, company = "Альба", receiverEmail = "pharmacy@example.com"),
            order(id = 2, company = "Фрам", senderEmail = "fram@example.com",
                receiverEmail = "depot@example.com", subject = "Order Фрам 2024-11-14 10:00")
        )

        rule.setContent {
            OrdersHistoryScreen(orders = orders, onOrderClick = {})
        }

        rule.onNodeWithText(appContext.getString(R.string.orders_count, 2)).assertIsDisplayed()
        rule.onNodeWithText("Альба").assertIsDisplayed()
        rule.onNodeWithText("Фрам").assertIsDisplayed()
        rule.onNodeWithText("pharmacy@example.com", substring = true).assertIsDisplayed()
        rule.onNodeWithText("depot@example.com", substring = true).assertIsDisplayed()
        rule.onAllNodesWithText(
            appContext.getString(R.string.orders_row_items, 2, 4)
        ).assertCountEquals(2)
        rule.onAllNodesWithText(appContext.getString(R.string.orders_status_sent))
            .assertCountEquals(2)
        rule.onAllNodesWithText(formatTs(1_700_000_000_000L))
            .assertCountEquals(2)
    }

    @Test
    fun ordersHistory_showsFailedStatusForFailedOrder() {
        rule.setContent {
            OrdersHistoryScreen(
                orders = listOf(
                    order(
                        id = 3,
                        company = "Вента",
                        status = OrderStatus.FAILED,
                        error = "no receiver configured"
                    )
                ),
                onOrderClick = {}
            )
        }

        rule.onNodeWithText("Вента").assertIsDisplayed()
        rule.onNodeWithText(appContext.getString(R.string.orders_status_failed))
            .assertIsDisplayed()
    }

    @Test
    fun clickingOrderRow_invokesClickWithOrderId() {
        var clickedId = -1L
        rule.setContent {
            OrdersHistoryScreen(
                orders = listOf(order(id = 42, company = "Альба")),
                onOrderClick = { clickedId = it }
            )
        }

        rule.onNodeWithText("Альба").performClick()

        assertEquals(42L, clickedId)
    }

    @Test
    fun orderDetail_showsSenderReceiverSubjectAndItems() {
        val sent = order()

        rule.setContent {
            OrderDetailScreen(orders = listOf(sent), orderId = 1, onBack = {})
        }

        rule.onNodeWithText("Альба").assertIsDisplayed()
        rule.onNodeWithText(sent.order.senderEmail).assertIsDisplayed()
        rule.onNodeWithText(sent.order.receiverEmail).assertIsDisplayed()
        rule.onNodeWithText(sent.order.subject).assertIsDisplayed()
        rule.onNodeWithText(appContext.getString(R.string.order_detail_summary, 2, 4))
            .assertIsDisplayed()

        rule.onNodeWithText("Парацетамол").assertIsDisplayed()
        rule.onNodeWithText("×3").assertIsDisplayed()
        rule.onNodeWithText("Ібупрофен").assertIsDisplayed()
        rule.onNodeWithText("×1").assertIsDisplayed()
    }

    @Test
    fun orderDetail_showsErrorForFailedOrder() {
        val sent = order(
            id = 4,
            status = OrderStatus.FAILED,
            error = "no receiver configured"
        )

        rule.setContent {
            OrderDetailScreen(orders = listOf(sent), orderId = 4, onBack = {})
        }

        rule.onNodeWithText(appContext.getString(R.string.order_detail_error))
            .assertIsDisplayed()
        rule.onNodeWithText(sent.order.error.orEmpty()).assertIsDisplayed()
        rule.onNodeWithText(appContext.getString(R.string.orders_status_failed))
            .assertIsDisplayed()
    }

    @Test
    fun orderDetail_missingOrder_showsNotFoundMessage() {
        rule.setContent {
            OrderDetailScreen(orders = emptyList(), orderId = 99, onBack = {})
        }

        rule.onNodeWithText(appContext.getString(R.string.order_detail_missing))
            .assertIsDisplayed()
    }

    @Test
    fun fullNavigation_openingOrdersFromMenuThenRequestingDetails() {
        rule.setContent {
            Nms2GoApp(
                senders = emptyList(),
                onAddSender = { _, _, _, _ -> },
                onUpdateSender = { _, _, _, _, _ -> },
                onRemoveSender = {},
                loading = false,
                statusText = "",
                overviewResults = emptyList(),
                onLoad = {},
                onParseItem = { _, _ -> },
                onOrder = {},
                onSendOrders = {},
                parsedExcel = null,
                onDismissParsed = {},
                orderQuantities = emptyMap(),
                onQuantityChange = { _, _ -> },
                orders = listOf(order(id = 1, company = "Альба", receiverEmail = "pharmacy@example.com")),
                orderSentStamp = 0,
                sendingOrders = false,
                orderSendError = null
            )
        }

        rule.onNodeWithContentDescription(appContext.getString(R.string.menu_open))
            .performClick()
        rule.onNodeWithText(appContext.getString(R.string.menu_orders)).performClick()

        rule.onNodeWithText("Альба").assertIsDisplayed()
        rule.onNodeWithText(appContext.getString(R.string.orders_count, 1)).assertIsDisplayed()

        rule.onNodeWithText("Альба").performClick()

        rule.onNodeWithText(appContext.getString(R.string.order_detail_receiver))
            .assertIsDisplayed()
        rule.onNodeWithText("pharmacy@example.com").assertIsDisplayed()
    }

    @Test
    fun coldStartEmptyState_configLinkNavigatesToConfiguration() {
        rule.setContent {
            Nms2GoApp(
                senders = emptyList(),
                onAddSender = { _, _, _, _ -> },
                onUpdateSender = { _, _, _, _, _ -> },
                onRemoveSender = {},
                loading = false,
                statusText = "",
                overviewResults = emptyList(),
                onLoad = {},
                onParseItem = { _, _ -> },
                onOrder = {},
                onSendOrders = {},
                parsedExcel = null,
                onDismissParsed = {},
                orderQuantities = emptyMap(),
                onQuantityChange = { _, _ -> },
                orders = emptyList(),
                orderSentStamp = 0,
                sendingOrders = false,
                orderSendError = null
            )
        }

        rule.onNodeWithText(appContext.getString(R.string.overview_empty_prefix), substring = true)
            .assertIsDisplayed()
        rule.onNode(
            hasText(appContext.getString(R.string.menu_configuration)) and
                hasAnySibling(hasText(appContext.getString(R.string.overview_empty_prefix), substring = true))
        ).performClick()

        rule.onNodeWithText(appContext.getString(R.string.config_add_button))
            .assertIsDisplayed()
    }
}