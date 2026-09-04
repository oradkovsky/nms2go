package com.ror.nms2go

import android.content.IntentSender
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import dagger.hilt.android.AndroidEntryPoint
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.ror.nms2go.data.AppDatabase
import com.ror.nms2go.data.OrderItemEntity
import com.ror.nms2go.data.OrderStatus
import com.ror.nms2go.data.SenderEntity
import com.ror.nms2go.data.SentOrderEntity
import com.ror.nms2go.ui.Nms2GoApp
import com.ror.nms2go.ui.SenderViewModel
import com.ror.nms2go.ui.theme.Nms2GoTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking

data class OrderItem(
    val overview: SenderOverview,
    val parser: String,
    val sender: SenderEntity?
)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val authorizationClient by lazy { Identity.getAuthorizationClient(this) }
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()

    private var pendingSenders: List<String> = emptyList()
    private var pendingAuthorizationAction: ((AuthorizationResult) -> Unit)? = null

    private val authorizationLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val sendIntentException = result.data?.let { data ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                data.getSerializableExtra(
                    ActivityResultContracts.StartIntentSenderForResult.EXTRA_SEND_INTENT_EXCEPTION,
                    IntentSender.SendIntentException::class.java
                )
            } else {
                @Suppress("DEPRECATION")
                data.getSerializableExtra(
                    ActivityResultContracts.StartIntentSenderForResult.EXTRA_SEND_INTENT_EXCEPTION
                ) as? IntentSender.SendIntentException
            }
        }
        if (sendIntentException != null) {
            pendingAuthorizationAction = null
            setIsLoading(false)
            renderStatus(
                getString(R.string.auth_ui_launch_failed, sendIntentException.localizedMessage.orEmpty())
            )
            return@registerForActivityResult
        }

        if (result.data == null) {
            pendingAuthorizationAction = null
            setIsLoading(false)
            renderStatus(getString(R.string.auth_no_data))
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
            FirebaseCrashlytics.getInstance().recordException(e)
            val baseMessage = when (e.statusCode) {
                16 -> getString(R.string.auth_cancelled)
                10 -> getString(R.string.auth_oauth_invalid)
                7 -> getString(R.string.auth_network_error)
                else -> getString(R.string.auth_failed)
            }
            renderStatus(getString(R.string.auth_failed_status, baseMessage, e.statusCode, e.localizedMessage.orEmpty()))
        }
    }

    private var isLoading by mutableStateOf(false)
    private var statusText by mutableStateOf("")
    private var overviewResults by mutableStateOf<List<SenderOverview>>(emptyList())
    private var parsedExcel by mutableStateOf<ParsedExcel?>(null)
    private var orderQuantities by mutableStateOf<Map<Int, Int>>(emptyMap())
    private var orderSentStamp by mutableStateOf(0)
    private var sendingOrders by mutableStateOf(false)
    private var orderSendError by mutableStateOf<String?>(null)
    private var orderLoadingProgress by mutableStateOf<Pair<Int, Int>?>(null)

    private fun failSend(message: String) {
        sendingOrders = false
        orderSendError = message
        setIsLoading(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FirebaseApp.initializeApp(this)
        enableEdgeToEdge()
        statusText = getString(R.string.gmail_status_idle)

        setContent {
            val senderViewModel: SenderViewModel = hiltViewModel()
            val senders by senderViewModel.senders.collectAsState()
            val orders by senderViewModel.orders.collectAsState()
            Nms2GoTheme {
                Nms2GoApp(
                    senders = senders,
                    onAddSender = senderViewModel::addSender,
                    onUpdateSender = senderViewModel::updateSender,
                    onRemoveSender = senderViewModel::removeSender,
                    onApplyScanned = senderViewModel::applyScannedSenders,
                    loading = isLoading,
                    statusText = statusText,
                    overviewResults = overviewResults,
                    onLoad = { loadOverview(senders) },
                    parsedExcel = parsedExcel,
                    onParseItem = { overview, parser ->
                        val sender = senders.firstOrNull { it.email == overview.senderQuery }
                        orderOverview(listOf(OrderItem(overview, parser, sender)))
                    },
                    onOrder = { items -> orderOverview(items) },
                    onSendOrders = {
                    sendOrders(senders) {
                        orderSentStamp = orderSentStamp + 1
                    }
                },
                    onDismissParsed = {
                        parsedExcel = null
                        orderQuantities = emptyMap()
                        orderLoadingProgress = null
                    },
                    orderQuantities = orderQuantities,
                    onQuantityChange = { index, quantity ->
                        orderQuantities = orderQuantities + (index to quantity)
                    },
                    orders = orders,
                    orderSentStamp = orderSentStamp,
                    sendingOrders = sendingOrders,
                    orderSendError = orderSendError,
                    orderLoadingProgress = orderLoadingProgress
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
        renderStatus(getString(R.string.gmail_requesting_readonly))
        authorizeThen { result -> consumeAuthorizationResult(result) }
    }

    private fun failOrStop(message: String) {
        if (sendingOrders) {
            failSend(message)
        } else {
            setIsLoading(false)
        }
        renderStatus(message)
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
                Log.w(TAG, "Authorization request failed", e)
                FirebaseCrashlytics.getInstance().recordException(e)
                failOrStop(
                    getString(R.string.auth_request_failed, e.localizedMessage.orEmpty())
                )
            }
    }

    private fun launchResolution(result: AuthorizationResult) {
        val pendingIntent = result.pendingIntent
        if (pendingIntent == null) {
            failOrStop(getString(R.string.auth_no_resolution))
            return
        }

        try {
            authorizationLauncher.launch(
                IntentSenderRequest.Builder(pendingIntent.intentSender).build()
            )
        } catch (e: IntentSender.SendIntentException) {
            failOrStop(getString(R.string.auth_ui_launch_failed, e.localizedMessage.orEmpty()))
        }
    }

    private fun consumeAuthorizationResult(result: AuthorizationResult) {
        val senders = pendingSenders
        val accessToken = result.accessToken
        if (senders.isEmpty()) {
            setIsLoading(false)
            renderStatus(getString(R.string.gmail_missing_sender))
            return
        }
        if (accessToken.isNullOrBlank()) {
            setIsLoading(false)
            renderStatus(getString(R.string.auth_no_token))
            return
        }

        val label = if (senders.size == 1) senders.first() else "${senders.size} senders"
        renderStatus(getString(R.string.gmail_loading_emails, label))
        worker.execute {
            try {
                val gmailApiClient = GmailApiClient(attachmentDirectory())
                val results = gmailApiClient.loadOverview(senders, accessToken)
                runOnUiThread {
                    setIsLoading(false)
                    overviewResults = results
                    val found = results.count { it.status == SenderOverview.Status.FOUND }
                    renderStatus(getString(R.string.gmail_loaded_emails, found))
                }
            } catch (e: Exception) {
                runOnUiThread {
                    setIsLoading(false)
                    Log.w(TAG, "Gmail lookup failed", e)
                    FirebaseCrashlytics.getInstance().recordException(e)
                    renderStatus(getString(R.string.gmail_lookup_failed, e.localizedMessage.orEmpty()))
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
        orderLoadingProgress = null
        renderStatus(getString(R.string.gmail_requesting_access))
        authorizeThen { result -> consumeOrderAuthorization(result, items) }
    }

    private fun consumeOrderAuthorization(
        result: AuthorizationResult,
        items: List<OrderItem>
    ) {
        val accessToken = result.accessToken
        if (accessToken.isNullOrBlank()) {
            setIsLoading(false)
            renderStatus(getString(R.string.auth_no_token))
            return
        }

        renderStatus(getString(R.string.order_downloading_price_lists, items.size))
        // Init progress only for bulk (items.size > 1) – single vendor doesn't need progressive indicator.
        val isBulk = items.size > 1
        if (isBulk) {
            orderLoadingProgress = 0 to items.size
        }
        worker.execute {
            try {
                val gmailApiClient = GmailApiClient(attachmentDirectory())
                val allRows = mutableListOf<ExcelRow>()
                val suppliers = linkedSetOf<String>()
                val emailDates = linkedSetOf<String>()
                val skipped = mutableListOf<String>()
                for ((idx, item) in items.withIndex()) {
                    val file = gmailApiClient.downloadAttachmentForMessage(
                        item.overview.messageId.orEmpty(),
                        accessToken
                    )
                    if (file == null) {
                        skipped += item.overview.senderQuery
                        // Still update progress even if no file, so user sees loading for this vendor – only for bulk.
                        if (isBulk) {
                            runOnUiThread {
                                orderLoadingProgress = suppliers.size to items.size
                            }
                        }
                        continue
                    }
                    // Use date from email header (price date) instead of present day / file lastModified
                    val emailDate = EmailDateParser.formatEmailDate(item.overview.date)
                        ?: SimpleDateFormat("dd-MM-yyyy", Locale.US).format(Date(file.lastModified()))
                    val parsed = ExcelParser.parseFile(file, item.parser, emailDate)
                    if (parsed == null) {
                        skipped += item.overview.senderQuery
                        if (isBulk) {
                            runOnUiThread {
                                orderLoadingProgress = suppliers.size to items.size
                            }
                        }
                        continue
                    }
                    val receiver = item.sender?.receiverEmail.orEmpty()
                    val company = item.sender?.companyName.orEmpty()
                    allRows += parsed.rows.map { it.copy(receiver = receiver, company = company) }
                    suppliers += parsed.supplier
                    emailDates += emailDate

                    // Incremental publish: as soon as next price is read, publish to user.
                    // Only for bulk; single vendor will be published once at the end, no intermediate progress.
                    // Resort (p1) happens in ParsedScreen via sortedWith on filteredWithIndex;
                    // refilter happens via remember(parsed.rows, query) when new rows arrive.
                    if (allRows.isNotEmpty() && isBulk) {
                        val dateAsStringInc = if (emailDates.isEmpty()) {
                            SimpleDateFormat("dd-MM-yyyy", Locale.US).format(Date())
                        } else if (emailDates.size == 1) {
                            emailDates.first()
                        } else {
                            emailDates.joinToString(", ")
                        }
                        val incremental = ParsedExcel(
                            supplier = suppliers.joinToString(", "),
                            dateAsString = dateAsStringInc,
                            rows = allRows.toList()
                        )
                        val latch = CountDownLatch(1)
                        runOnUiThread {
                            // First publish triggers Nms2GoApp LaunchedEffect navigation to PARSED;
                            // subsequent publishes update the same screen – ParsedScreen will resort/refilter.
                            parsedExcel = incremental
                            orderLoadingProgress = suppliers.size to items.size
                            renderStatus(
                                getString(
                                    R.string.order_downloading_price_lists,
                                    items.size
                                ) + " (${suppliers.size}/${items.size})"
                            )
                            latch.countDown()
                        }
                        latch.await()
                        // Ensure user lands on PARSED with at least one vendor visible before next vendor
                        // starts loading – keeps incremental perceptible when vendors are 2 and fast.
                        if (idx == 0) {
                            Thread.sleep(900)
                        }
                    }
                }
                runOnUiThread {
                    setIsLoading(false)
                    if (isBulk) {
                        orderLoadingProgress = null
                    }
                    if (allRows.isEmpty()) {
                        renderStatus(getString(R.string.order_download_failed))
                        return@runOnUiThread
                    }
                    // Summary date should also be price date(s), not present day. If multiple distinct dates, show them joined.
                    val dateAsString = if (emailDates.isEmpty()) {
                        SimpleDateFormat("dd-MM-yyyy", Locale.US).format(Date())
                    } else if (emailDates.size == 1) {
                        emailDates.first()
                    } else {
                        emailDates.joinToString(", ")
                    }
                    // Ensure final state is consistent (covers case where last iteration already published)
                    parsedExcel = ParsedExcel(
                        supplier = suppliers.joinToString(", "),
                        dateAsString = dateAsString,
                        rows = allRows.toList()
                    )
                    orderQuantities = emptyMap()
                    val skipNote = if (skipped.isEmpty()) {
                        ""
                    } else {
                        getString(R.string.order_skipped, skipped.size, skipped.joinToString(", "))
                    }
                    renderStatus(getString(R.string.order_parsed, allRows.size, suppliers.size, skipNote))
                }
            } catch (e: Exception) {
                runOnUiThread {
                    setIsLoading(false)
                    orderLoadingProgress = null
                    Log.w(TAG, "Order download or parse failed", e)
                    FirebaseCrashlytics.getInstance().recordException(e)
                    renderStatus(getString(R.string.order_parse_failed, e.localizedMessage.orEmpty()))
                }
            }
        }
    }

    private fun sendOrders(senders: List<SenderEntity>, onSent: () -> Unit) {
        val parsed = parsedExcel ?: return
        val chosen = parsed.rows.withIndex()
            .filter { (index, _) -> (orderQuantities[index] ?: 0) > 0 }
        if (chosen.isEmpty()) {
            renderStatus(getString(R.string.review_empty))
            return
        }
        renderStatus(getString(R.string.order_requesting_access))
        sendingOrders = true
        orderSendError = null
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
            failOrStop(getString(R.string.auth_no_token))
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
                    val subject = getString(R.string.order_subject, name, timestamp)
                    if (receiver.isBlank()) {
                        errors += "$name: ${getString(R.string.order_no_receiver)}"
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
                        FirebaseCrashlytics.getInstance().recordException(e)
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
                    val errorNote = if (errors.isEmpty()) {
                        ""
                    } else {
                        getString(R.string.order_errors_prefix, errors.joinToString("; "))
                    }
                    if (sent.isEmpty()) {
                        failSend(errorNote)
                        renderStatus("")
                    } else {
                        onSent()
                        sendingOrders = false
                        orderSendError = null
                        setIsLoading(false)
                        renderStatus("")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Log.w(TAG, "Order sending failed", e)
                    FirebaseCrashlytics.getInstance().recordException(e)
                    failOrStop(getString(R.string.order_send_failed, e.localizedMessage.orEmpty()))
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
                FirebaseCrashlytics.getInstance().recordException(e)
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
                    <tr><th>${getString(R.string.order_email_col_code)}</th><th>${getString(R.string.order_email_col_name)}</th><th>${getString(R.string.order_email_col_price)}</th><th>${getString(R.string.order_email_col_qty)}</th></tr>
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