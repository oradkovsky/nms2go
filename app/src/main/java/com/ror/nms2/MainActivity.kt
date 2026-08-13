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
import com.ror.nms2.data.SenderEntity
import com.ror.nms2.ui.Nms2App
import com.ror.nms2.ui.SenderViewModel
import com.ror.nms2.ui.theme.Nms2Theme
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        statusText = getString(R.string.gmail_status_idle)

        setContent {
            val senderViewModel: SenderViewModel = viewModel()
            val senders by senderViewModel.senders.collectAsState()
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
                    onParseItem = ::parseOverviewItem,
                    onDismissParsed = {
                        parsedExcel = null
                        orderQuantities = emptyMap()
                    },
                    orderQuantities = orderQuantities,
                    onQuantityChange = { index, quantity ->
                        orderQuantities = orderQuantities + (index to quantity)
                    }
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

    private fun parseOverviewItem(sender: SenderOverview, parser: String) {
        if (sender.status != SenderOverview.Status.FOUND || sender.messageId == null) {
            return
        }
        parsedExcel = null
        orderQuantities = emptyMap()
        renderStatus("Requesting Gmail readonly access for the Google account on this device...")
        authorizeThen { result -> consumeParseAuthorization(result, sender, parser) }
    }

    private fun authorizeThen(action: (AuthorizationResult) -> Unit) {
        pendingAuthorizationAction = action
        setIsLoading(true)

        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(GMAIL_READONLY_SCOPE)))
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

    private fun consumeParseAuthorization(result: AuthorizationResult, sender: SenderOverview, parser: String) {
        val accessToken = result.accessToken
        if (accessToken.isNullOrBlank()) {
            setIsLoading(false)
            renderStatus(
                "Google completed authorization without returning an access token. This usually means the Android OAuth client or Gmail scope approval is not fully configured."
            )
            return
        }

        renderStatus("Authorized. Downloading the attachment from ${sender.senderQuery}...")
        worker.execute {
            try {
                val gmailApiClient = GmailApiClient(attachmentDirectory())
                val file = gmailApiClient.downloadAttachmentForMessage(sender.messageId.orEmpty(), accessToken)
                runOnUiThread {
                    setIsLoading(false)
                    if (file == null) {
                        renderStatus("No downloadable attachment found for ${sender.senderQuery}.")
                        return@runOnUiThread
                    }
                    val parsed = ExcelParser.parseFile(file, parser)
                    if (parsed == null) {
                        val prefix = ExcelParser.supplierPrefix(file.name)
                        renderStatus(
                            "Could not parse ${file.name}: no price-list parser for supplier \"${prefix ?: "unknown"}\"."
                        )
                        return@runOnUiThread
                    }
                    parsedExcel = parsed
                    orderQuantities = emptyMap()
                    renderStatus("Parsed ${parsed.rows.size} rows from ${file.name}.")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    setIsLoading(false)
                    Log.w(TAG, "Attachment download or parse failed", e)
                    renderStatus("Could not download or parse the attachment: ${e.localizedMessage.orEmpty()}")
                }
            }
        }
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
    }
}