package com.ror.nms2

import android.content.IntentSender
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.ror.nms2.data.AppDatabase
import com.ror.nms2.data.OrderItemEntity
import com.ror.nms2.data.OrderStatus
import com.ror.nms2.data.SenderEntity
import com.ror.nms2.data.SentOrderEntity
import com.ror.nms2.ui.Nms2App
import com.ror.nms2.ui.SenderViewModel
import com.ror.nms2.ui.theme.Nms2Theme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking

data class OrderItem(
    val overview: SenderOverview,
    val parser: String,
    val sender: SenderEntity?
)

class MainActivity : ComponentActivity() {
    private val authorizationClient by lazy { Identity.getAuthorizationClient(this) }
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()

    private var pendingSenders: List<String> = emptyList()
    private var pendingAuthorizationAction: ((AuthorizationResult) -> Unit)? = null

    private val authorizationLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val sendIntentException = result.data?.getSerializableExtra(
            ActivityResultContracts.StartIntentSenderForResult.EXTRA_SEND_INTENT_EXCEPTION,
            IntentSender.SendIntentException::class.java
        )
        if (sendIntentException != null) {
            pendingAuthorizationAction = null
            setIsLoading(false)
            renderStatus(
                "Google authorization UI could not be launched: ${sendIntentException.localizedMessage.orEmpty()}"
            )
            return@registerForActivityResult
        }

        if (result.data == null) {
            pendingAuthorizationAction = null
            setIsLoading(false)
            renderStatus(
                "Google returned no authorization data. If you dismissed the consent screen, this is a real cancel. Otherwise, check the OAuth consent screen and test-user setup."
            )
            return@registerForActivityResult
        }

        try {
            val authorizationResult =
                authorizationClient.getAuthorizationResultFromIntent(result.data)
            val action = pendingAuthorizationAction
            pendingAuthorizationAction = null
            action?.invoke(authorizationResult)
        } catch (e: ApiException) {
            pendingAuthorizationAction = null
            setIsLoading(false)
            Log.w(TAG, "Authorization result parsing failed", e)
            val baseMessage = when (e.statusCode) {
                16 -> "Authorization was cancelled or no Google account was selected."
                10 -> "OAuth client configuration is invalid for this app signing key or package name."
                7 -> "Network error while finishing Google authorization."
                else -> "Authorization failed."
            }
            renderStatus("$baseMessage Status ${e.statusCode}. ${e.localizedMessage.orEmpty()}")
        }
    }

    private var isLoading by mutableStateOf(false)
    private var statusText by mutableStateOf("")
    private var overviewResults by mutableStateOf<List<SenderOverview>>(emptyList())
    private var parsedExcel by mutableStateOf<ParsedExcel?>(null)
    private var orderQuantities by mutableStateOf<Map<Int, Int>>(emptyMap())
    private var orderSentStamp by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        statusText = getString(R.string.gmail_status_idle)

        setContent {
            val senderViewModel: SenderViewModel = viewModel()
            val senders by senderViewModel.senders.collectAsState()
            val orders by senderViewModel.orders.collectAsState()
            Nms2Theme {
                Nms2App(
                    senders = senders,
                    onAddSender = senderViewModel::addSender,
                    onUpdateSender = senderViewModel::updateSender,
                    onRemoveSender = senderViewModel::removeSender,
                    loading = isLoading,
                    statusText = statusText,
                    overviewResults = overviewResults,
                    onLoad = { loadOverview(senders) },
                    parsedExcel = parsedExcel,
                    onParseItem = { _, _ -> orderOverview(orderItemsFor(senders)) },
                    onOrder = { items -> orderOverview(items) },
                    onSendOrders = {
                    sendOrders(senders) {
                        orderSentStamp = orderSentStamp + 1
                    }
                },
                    onDismissParsed = {
                        parsedExcel = null
                        orderQuantities = emptyMap()
                    },
                    orderQuantities = orderQuantities,
                    onQuantityChange = { index, quantity ->
                        orderQuantities = orderQuantities + (index to quantity)
                    },
                    orders = orders,
                    orderSentStamp = orderSentStamp
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdown()
    }

    private fun loadOverview(configuredSenders: List<SenderEntity>) {
        val senders = configuredSenders.map { it.email }
        if (senders.isEmpty()) {
            overviewResults = emptyList()
            renderStatus(getString(R.string.overview_empty))
            return
        }

        pendingSenders = senders
        renderStatus("Requesting Gmail readonly access for the Google account on this device...")
        authorizeThen { result -> consumeAuthorizationResult(result) }
    }

    private fun authorizeThen(action: (AuthorizationResult) -> Unit) {
        pendingAuthorizationAction = action
        setIsLoading(true)

        val request = AuthorizationRequest.builder()
            .setRequestedScopes(
                listOf(
                    Scope(GMAIL_READONLY_SCOPE),
                    Scope(GMAIL_SEND_SCOPE)
                )
            )
            .build()

        authorizationClient.authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    launchResolution(result)
                } else {
                    val pending = pendingAuthorizationAction
                    pendingAuthorizationAction = null
                    pending?.invoke(result)
                }
            }
            .addOnFailureListener { e ->
                pendingAuthorizationAction = null
                setIsLoading(false)
                Log.w(TAG, "Authorization request failed", e)
                renderStatus(
                    "Authorization request failed. Check that Google Play services, the OAuth consent screen, and the Android OAuth client are configured. ${e.localizedMessage.orEmpty()}"
                )
            }
    }

    private fun launchResolution(result: AuthorizationResult) {
        val pendingIntent = result.pendingIntent
        if (pendingIntent == null) {
            setIsLoading(false)
            renderStatus("Authorization requires user action, but Google did not provide a resolution intent.")
            return
        }

        try {
            authorizationLauncher.launch(
                IntentSenderRequest.Builder(pendingIntent.intentSender).build()
            )
        } catch (e: IntentSender.SendIntentException) {
            setIsLoading(false)
            renderStatus("Unable to launch the Google authorization UI: ${e.localizedMessage.orEmpty()}")
        }
    }

    private fun consumeAuthorizationResult(result: AuthorizationResult) {
        val senders = pendingSenders
        val accessToken = result.accessToken
        if (senders.isEmpty()) {
            setIsLoading(false)
            renderStatus("Missing sender query. Choose a sender and retry.")
            return
        }
        if (accessToken.isNullOrBlank()) {
            setIsLoading(false)
            renderStatus(
                "Google completed authorization without returning an access token. This usually means the Android OAuth client or Gmail scope approval is not fully configured."
            )
            return
        }

        val label = if (senders.size == 1) senders.first() else "${senders.size} senders"
        renderStatus("Authorized. Loading latest emails for $label...")
        worker.execute {
            try {
                val gmailApiClient = GmailApiClient(attachmentDirectory())
                val results = gmailApiClient.loadOverview(senders, accessToken)
                runOnUiThread {
                    setIsLoading(false)
                    overviewResults = results
                    renderStatus(
                        results.count { it.status == SenderOverview.Status.FOUND }
                            .let { found -> "Loaded $found email${if (found == 1) "" else "s"} with attachments." }
                    )
                }
            } catch (e: Exception) {
                runOnUiThread {
                    setIsLoading(false)
                    Log.w(TAG, "Gmail lookup failed", e)
                    renderStatus("Gmail request failed: ${e.localizedMessage.orEmpty()}")
                }
            }
        }
    }

    private fun orderItemsFor(senders: List<SenderEntity>): List<OrderItem> {
        return overviewResults
            .filter {
                it.status == SenderOverview.Status.FOUND && it.messageId != null
            }
            .map { overview ->
                val sender = senders.firstOrNull { it.email == overview.senderQuery }
                OrderItem(overview, sender?.parser.orEmpty(), sender)
            }
    }

    private fun orderOverview(items: List<OrderItem>) {
        if (items.isEmpty()) {
            renderStatus(getString(R.string.order_empty))
            return
        }
        parsedExcel = null
        orderQuantities = emptyMap()
        renderStatus("Requesting Gmail access...")
        authorizeThen { result -> consumeOrderAuthorization(result, items) }
    }

    private fun consumeOrderAuthorization(
        result: AuthorizationResult,
        items: List<OrderItem>
    ) {
        val accessToken = result.accessToken
        if (accessToken.isNullOrBlank()) {
            setIsLoading(false)
            renderStatus(
                "Google completed authorization without returning an access token. This usually means the Android OAuth client or Gmail scope approval is not fully configured."
            )
            return
        }

        renderStatus("Authorized. Downloading and parsing ${items.size} price list(s)...")
        worker.execute {
            try {
                val gmailApiClient = GmailApiClient(attachmentDirectory())
                val allRows = mutableListOf<ExcelRow>()
                val suppliers = linkedSetOf<String>()
                val skipped = mutableListOf<String>()
                for (item in items) {
                    val file = gmailApiClient.downloadAttachmentForMessage(
                        item.overview.messageId.orEmpty(),
                        accessToken
                    )
                    if (file == null) {
                        skipped += item.overview.senderQuery
                        continue
                    }
                    val parsed = ExcelParser.parseFile(file, item.parser)
                    if (parsed == null) {
                        skipped += item.overview.senderQuery
                        continue
                    }
                    val receiver = item.sender?.receiverEmail.orEmpty()
                    val company = item.sender?.companyName.orEmpty()
                    allRows += parsed.rows.map { it.copy(receiver = receiver, company = company) }
                    suppliers += parsed.supplier
                }
                runOnUiThread {
                    setIsLoading(false)
                    if (allRows.isEmpty()) {
                        renderStatus(
                            "Could not download or parse any price list from the configured senders."
                        )
                        return@runOnUiThread
                    }
                    val dateAsString = SimpleDateFormat("dd-MM-yyyy", Locale.US).format(Date())
                    parsedExcel = ParsedExcel(
                        supplier = suppliers.joinToString(", "),
                        dateAsString = dateAsString,
                        rows = allRows
                    )
                    orderQuantities = emptyMap()
                    val skipNote = if (skipped.isEmpty()) {
                        ""
                    } else {
                        " Skipped ${skipped.size} (${skipped.joinToString(", ")}): no parsable price list."
                    }
                    renderStatus("Parsed ${allRows.size} rows across ${suppliers.size} supplier(s).$skipNote")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    setIsLoading(false)
                    Log.w(TAG, "Order download or parse failed", e)
                    renderStatus("Could not download or parse attachments: ${e.localizedMessage.orEmpty()}")
                }
            }
        }
    }

    private fun sendOrders(senders: List<SenderEntity>, onSent: () -> Unit) {
        val parsed = parsedExcel ?: return
        val chosen = parsed.rows.withIndex()
            .filter { (index, _) -> (orderQuantities[index] ?: 0) > 0 }
        if (chosen.isEmpty()) {
            renderStatus("No items chosen yet. Use the +/− buttons in the price list to pick items.")
            return
        }
        renderStatus("Requesting Gmail access to send order emails...")
        authorizeThen { result -> consumeSendAuthorization(result, chosen, senders, onSent) }
    }

    private fun consumeSendAuthorization(
        result: AuthorizationResult,
        chosen: List<IndexedValue<ExcelRow>>,
        senders: List<SenderEntity>,
        onSent: () -> Unit
    ) {
        val accessToken = result.accessToken
        if (accessToken.isNullOrBlank()) {
            setIsLoading(false)
            renderStatus(
                "Google completed authorization without returning an access token. This usually means the Android OAuth client or Gmail scope approval is not fully configured."
            )
            return
        }

        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val groups = chosen.groupBy { entry ->
            entry.value.receiver to entry.value.company
        }
        worker.execute {
            try {
                val gmailApiClient = GmailApiClient(attachmentDirectory())
                val sent = mutableListOf<String>()
                val errors = mutableListOf<String>()
                for ((key, items) in groups) {
                    val receiver = key.first
                    val company = key.second
                    val name = company.ifBlank { items.first().value.counteragent }
                    val senderEmail = senders
                        .firstOrNull { it.receiverEmail == receiver }
                        ?.email.orEmpty()
                    val subject = "Order $name $timestamp"
                    if (receiver.isBlank()) {
                        errors += "$name: no receiver configured"
                        recordOrder(
                            company = name,
                            senderEmail = senderEmail,
                            receiver = receiver,
                            subject = subject,
                            status = OrderStatus.FAILED,
                            error = "no receiver configured",
                            items = items
                        )
                        continue
                    }
                    try {
                        gmailApiClient.sendMessage(receiver, subject, buildOrderTableHtml(items), accessToken)
                        sent += name
                        recordOrder(
                            company = name,
                            senderEmail = senderEmail,
                            receiver = receiver,
                            subject = subject,
                            status = OrderStatus.SENT,
                            error = null,
                            items = items
                        )
                    } catch (e: Exception) {
                        Log.w(TAG, "Order email to $receiver failed", e)
                        errors += "$name: ${e.localizedMessage.orEmpty()}"
                        recordOrder(
                            company = name,
                            senderEmail = senderEmail,
                            receiver = receiver,
                            subject = subject,
                            status = OrderStatus.FAILED,
                            error = e.localizedMessage.orEmpty(),
                            items = items
                        )
                    }
                }
                runOnUiThread {
                    setIsLoading(false)
                    val sentNote = if (sent.isEmpty()) {
                        ""
                    } else {
                        " Sent ${sent.size} order email(s) (${sent.joinToString(", ")})."
                    }
                    val errorNote = if (errors.isEmpty()) {
                        ""
                    } else {
                        " Failed: ${errors.joinToString("; ")}."
                    }
                    renderStatus(sentNote + errorNote)
                    if (sent.isNotEmpty()) {
                        onSent()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    setIsLoading(false)
                    Log.w(TAG, "Order sending failed", e)
                    renderStatus("Could not send orders: ${e.localizedMessage.orEmpty()}")
                }
            }
        }
    }

    private fun recordOrder(
        company: String,
        senderEmail: String,
        receiver: String,
        subject: String,
        status: String,
        error: String?,
        items: List<IndexedValue<ExcelRow>>
    ) {
        runBlocking {
            try {
                val orderDao = AppDatabase.getInstance(this@MainActivity).orderDao()
                val orderId = orderDao.insertOrder(
                    SentOrderEntity(
                        sentAt = System.currentTimeMillis(),
                        company = company,
                        senderEmail = senderEmail,
                        receiverEmail = receiver,
                        subject = subject,
                        status = status,
                        error = error
                    )
                )
                orderDao.insertOrderItems(
                    items.map { (index, row) ->
                        OrderItemEntity(
                            orderId = orderId,
                            code = row.code,
                            name = row.article,
                            price = row.price,
                            quantity = orderQuantities[index] ?: 0
                        )
                    }
                )
            } catch (e: Exception) {
                Log.w(TAG, "Could not record order history", e)
            }
        }
    }

    private fun buildOrderTableHtml(items: List<IndexedValue<ExcelRow>>): String {
        val rowsHtml = items.joinToString("\n") { (index, row) ->
            val code = htmlEscape(row.code)
            val name = htmlEscape(row.article)
            val price = row.price?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
            val qty = (orderQuantities[index] ?: 0).toString()
            "            <tr><td>$code</td><td>$name</td><td>$price</td><td>$qty</td></tr>"
        }
        return """
            <html>
            <body>
                <table border="1" cellspacing="0" cellpadding="6">
                    <tr><th>Code</th><th>Name</th><th>Price</th><th>Qty</th></tr>
        $rowsHtml
                </table>
            </body>
            </html>
        """.trimIndent()
    }

    private fun htmlEscape(value: String): String {
        return value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }

    private fun renderStatus(message: String) {
        statusText = message
    }

    private fun setIsLoading(newValue: Boolean) {
        isLoading = newValue
    }

    private fun attachmentDirectory(): File {
        return File(filesDir, "gmail-attachments")
    }

    private companion object {
        const val TAG = "MainActivity"
        const val GMAIL_READONLY_SCOPE = "https://www.googleapis.com/auth/gmail.readonly"
        const val GMAIL_SEND_SCOPE = "https://www.googleapis.com/auth/gmail.send"
    }
}