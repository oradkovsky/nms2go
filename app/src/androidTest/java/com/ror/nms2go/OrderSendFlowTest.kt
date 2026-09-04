package com.ror.nms2go

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import com.ror.nms2go.ui.Nms2GoApp
import com.ror.nms2go.ui.ORDER_BUTTON_TAG
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OrderSendFlowTest {

    @get:Rule
    val rule = createComposeRule()

    private val appContext: Context
        get() = ApplicationProvider.getApplicationContext()

    private class SendFlowHarness(
        val stamp: MutableState<Int>,
        val sending: MutableState<Boolean>,
        val error: MutableState<String?>
    )

    private fun sendFlowContent(onSendOrders: () -> Unit): SendFlowHarness {
        val stamp = mutableStateOf(0)
        val sending = mutableStateOf(false)
        val error = mutableStateOf<String?>(null)
        val parsed = mutableStateOf<ParsedExcel?>(
            ParsedExcel(
                supplier = "Test Supplier",
                dateAsString = "01-01-2024",
                rows = listOf(
                    ExcelRow(
                        counteragent = "Test Co",
                        article = "Item A",
                        vendor = "",
                        price = 100.0,
                        vat = "Так",
                        code = "Item A | Test Co",
                        receiver = "receiver@example.com",
                        company = "Test Supplier"
                    )
                )
            )
        )
        rule.setContent {
            Nms2GoApp(
                senders = emptyList(),
                onAddSender = { _, _, _, _ -> },
                onUpdateSender = { _, _, _, _, _ -> },
                onRemoveSender = { _ -> },
                onApplyScanned = { _ -> },
                loading = false,
                statusText = "",
                overviewResults = emptyList(),
                onLoad = {},
                onParseItem = { _, _ -> },
                onOrder = { _ -> },
                onSendOrders = onSendOrders,
                parsedExcel = parsed.value,
                onDismissParsed = { parsed.value = null },
                orderQuantities = mapOf(0 to 2),
                onQuantityChange = { _, _ -> },
                orders = emptyList(),
                orderSentStamp = stamp.value,
                sendingOrders = sending.value,
                orderSendError = error.value
            )
        }
        return SendFlowHarness(stamp, sending, error)
    }

    @Test
    fun orderSend_success_showsSendingThenLandsOnOrders() {
        var sendCalls = 0
        val harness = sendFlowContent { sendCalls++ }

        rule.onNodeWithText(appContext.getString(R.string.parsed_title)).assertIsDisplayed()

        rule.onNodeWithContentDescription(appContext.getString(R.string.review_title)).performClick()
        rule.onNodeWithText(appContext.getString(R.string.review_title)).assertIsDisplayed()

        rule.onNodeWithTag(ORDER_BUTTON_TAG).assertIsEnabled()
        rule.onNodeWithTag(ORDER_BUTTON_TAG).performClick()
        rule.onNodeWithText(appContext.getString(R.string.review_order_dialog_confirm)).performClick()
        assertEquals(1, sendCalls)

        harness.sending.value = true
        rule.onNodeWithText(appContext.getString(R.string.review_sending)).assertIsDisplayed()
        rule.onNodeWithTag(ORDER_BUTTON_TAG).assertIsNotEnabled()

        harness.sending.value = false
        harness.error.value = null
        harness.stamp.value = harness.stamp.value + 1
        rule.waitForIdle()

        rule.onAllNodesWithTag(ORDER_BUTTON_TAG).assertCountEquals(0)
        // Drawer + TopBar both show orders_title after rename, so 2 nodes in tree (one hidden in drawer)
        rule.onAllNodesWithText(appContext.getString(R.string.orders_title)).assertCountEquals(2)
        rule.onNodeWithText(appContext.getString(R.string.orders_empty)).assertIsDisplayed()
    }

    @Test
    fun orderSend_failure_showsErrorAndAllowsRetry() {
        var sendCalls = 0
        val harness = sendFlowContent { sendCalls++ }

        rule.onNodeWithContentDescription(appContext.getString(R.string.review_title)).performClick()
        rule.onNodeWithText(appContext.getString(R.string.review_title)).assertIsDisplayed()

        rule.onNodeWithTag(ORDER_BUTTON_TAG).performClick()
        rule.onNodeWithText(appContext.getString(R.string.review_order_dialog_confirm)).performClick()
        assertEquals(1, sendCalls)

        harness.sending.value = true
        rule.onNodeWithText(appContext.getString(R.string.review_sending)).assertIsDisplayed()
        rule.onNodeWithTag(ORDER_BUTTON_TAG).assertIsNotEnabled()

        val failure = "Could not send orders: simulated failure"
        harness.sending.value = false
        harness.error.value = failure
        rule.waitForIdle()

        rule.onNodeWithText(failure).assertIsDisplayed()
        rule.onNodeWithTag(ORDER_BUTTON_TAG).assertIsEnabled()
        rule.onNodeWithTag(ORDER_BUTTON_TAG).performClick()
        rule.onNodeWithText(appContext.getString(R.string.review_order_dialog_confirm)).performClick()
        assertEquals(2, sendCalls)

        harness.sending.value = true
        rule.onNodeWithText(appContext.getString(R.string.review_sending)).assertIsDisplayed()
    }

    @Test
    fun overview_autoReloadsWhenReturnedToAfterSend() {
        var loadCalls = 0
        val stamp = mutableStateOf(0)
        val parsed = mutableStateOf<ParsedExcel?>(null)
        val sender = com.ror.nms2go.data.SenderEntity(
            id = 1,
            companyName = "Test Co",
            email = "sender@example.com"
        )
        val parsedExcel = ParsedExcel(
            supplier = "Test Supplier",
            dateAsString = "01-01-2024",
            rows = listOf(
                ExcelRow(
                    counteragent = "Test Co",
                    article = "Item A",
                    vendor = "",
                    price = 100.0,
                    vat = "Так",
                    code = "Item A | Test Co",
                    receiver = "receiver@example.com",
                    company = "Test Supplier"
                )
            )
        )
        rule.setContent {
            Nms2GoApp(
                senders = listOf(sender),
                onAddSender = { _, _, _, _ -> },
                onUpdateSender = { _, _, _, _, _ -> },
                onRemoveSender = { _ -> },
                onApplyScanned = { _ -> },
                loading = false,
                statusText = "",
                overviewResults = emptyList(),
                onLoad = { loadCalls++ },
                onParseItem = { _, _ -> },
                onOrder = { _ -> },
                onSendOrders = { stamp.value = stamp.value + 1 },
                parsedExcel = parsed.value,
                onDismissParsed = { parsed.value = null },
                orderQuantities = mapOf(0 to 2),
                onQuantityChange = { _, _ -> },
                orders = emptyList(),
                orderSentStamp = stamp.value,
                sendingOrders = false,
                orderSendError = null
            )
        }

        rule.waitForIdle()
        val callsAfterStart = loadCalls

        parsed.value = parsedExcel
        rule.waitForIdle()
        rule.onNodeWithContentDescription(appContext.getString(R.string.review_title)).performClick()
        rule.onNodeWithTag(ORDER_BUTTON_TAG).performClick()
        rule.onNodeWithText(appContext.getString(R.string.review_order_dialog_confirm)).performClick()
        rule.onAllNodesWithText(appContext.getString(R.string.orders_title)).assertCountEquals(2)

        rule.onNodeWithContentDescription(appContext.getString(R.string.menu_open)).performClick()
        rule.onNodeWithText(appContext.getString(R.string.menu_overview)).performClick()
        rule.waitForIdle()

        // After returning to OVERVIEW, only drawer (hidden) contains orders_title, so 1 node in tree, none displayed in TopBar
        rule.onAllNodesWithText(appContext.getString(R.string.orders_title))
            .assertCountEquals(1)
        rule.onNodeWithText(appContext.getString(R.string.overview_intro)).assertIsDisplayed()
        assertEquals(callsAfterStart + 1, loadCalls)
    }
}
