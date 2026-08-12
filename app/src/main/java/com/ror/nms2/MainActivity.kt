package com.ror.nms2

import android.app.Activity
import android.content.IntentSender
import android.os.Bundle
import android.util.Log
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.material.button.MaterialButton
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private val authorizationClient by lazy { Identity.getAuthorizationClient(this) }
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()

    private lateinit var senderInput: EditText
    private lateinit var fetchButton: MaterialButton
    private lateinit var statusText: TextView

    private var pendingSender: String? = null

    private val authorizationLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val sendIntentException = result.data?.getSerializableExtra(
            ActivityResultContracts.StartIntentSenderForResult.EXTRA_SEND_INTENT_EXCEPTION,
            IntentSender.SendIntentException::class.java
        )
        if (sendIntentException != null) {
            setLoading(false)
            renderStatus(
                "Google authorization UI could not be launched: ${sendIntentException.localizedMessage.orEmpty()}"
            )
            return@registerForActivityResult
        }

        if (result.data == null) {
            setLoading(false)
            renderStatus(
                "Google returned no authorization data. If you dismissed the consent screen, this is a real cancel. Otherwise, check the OAuth consent screen and test-user setup."
            )
            return@registerForActivityResult
        }

        try {
            val authorizationResult =
                authorizationClient.getAuthorizationResultFromIntent(result.data)
            consumeAuthorizationResult(authorizationResult)
        } catch (e: ApiException) {
            setLoading(false)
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        senderInput = findViewById(R.id.senderInput)
        senderInput.setText(DEFAULT_SENDER)
        fetchButton = findViewById(R.id.fetchButton)
        statusText = findViewById(R.id.statusText)

        fetchButton.setOnClickListener { authorizeAndFetch() }
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdown()
    }

    private fun authorizeAndFetch() {
        val sender = senderInput.text?.toString()?.trim().orEmpty()
        if (sender.isBlank()) {
            Toast.makeText(this, "Enter a sender email first.", Toast.LENGTH_SHORT).show()
            return
        }

        pendingSender = sender
        setLoading(true)
        renderStatus("Requesting Gmail readonly access for the Google account on this device...")

        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(GMAIL_READONLY_SCOPE)))
            .build()

        authorizationClient.authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    launchResolution(result)
                } else {
                    consumeAuthorizationResult(result)
                }
            }
            .addOnFailureListener { e ->
                setLoading(false)
                Log.w(TAG, "Authorization request failed", e)
                renderStatus(
                    "Authorization request failed. Check that Google Play services, the OAuth consent screen, and the Android OAuth client are configured. ${e.localizedMessage.orEmpty()}"
                )
            }
    }

    private fun launchResolution(result: AuthorizationResult) {
        val pendingIntent = result.pendingIntent
        if (pendingIntent == null) {
            setLoading(false)
            renderStatus("Authorization requires user action, but Google did not provide a resolution intent.")
            return
        }

        try {
            authorizationLauncher.launch(
                IntentSenderRequest.Builder(pendingIntent.intentSender).build()
            )
        } catch (e: IntentSender.SendIntentException) {
            setLoading(false)
            renderStatus("Unable to launch the Google authorization UI: ${e.localizedMessage.orEmpty()}")
        }
    }

    private fun consumeAuthorizationResult(result: AuthorizationResult) {
        val sender = pendingSender
        val accessToken = result.accessToken
        if (sender.isNullOrBlank()) {
            setLoading(false)
            renderStatus("Missing sender query. Enter the sender again and retry.")
            return
        }
        if (accessToken.isNullOrBlank()) {
            setLoading(false)
            renderStatus(
                "Google completed authorization without returning an access token. This usually means the Android OAuth client or Gmail scope approval is not fully configured."
            )
            return
        }

        renderStatus("Authorized. Searching Gmail for the newest message from $sender that has an attachment...")
        worker.execute {
            try {
                val gmailApiClient = GmailApiClient(attachmentDirectory())
                val resultData = gmailApiClient.findLatestMessageAndDownloadAttachment(sender, accessToken)
                runOnUiThread {
                    setLoading(false)
                    renderLookupResult(resultData)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    setLoading(false)
                    Log.w(TAG, "Gmail lookup failed", e)
                    renderStatus("Gmail request failed: ${e.localizedMessage.orEmpty()}")
                }
            }
        }
    }

    private fun renderLookupResult(result: GmailLookupResult) {
        val summary = buildString {
            appendLine("Sender query: ${result.senderQuery}")
            appendLine("Message id: ${result.messageId ?: "none"}")
            appendLine("From: ${result.from ?: "unknown"}")
            appendLine("Subject: ${result.subject ?: "unknown"}")
            appendLine("Date: ${result.date ?: "unknown"}")
            if (!result.snippet.isNullOrBlank()) {
                appendLine("Snippet: ${result.snippet}")
            }
            appendLine()
            when (result.outcome) {
                GmailLookupResult.Outcome.NO_MESSAGES -> {
                    append("No Gmail messages matched that sender.")
                }

                GmailLookupResult.Outcome.NO_ATTACHMENTS -> {
                    append("A matching message was found, but it had no downloadable attachment parts.")
                }

                GmailLookupResult.Outcome.ATTACHMENT_DOWNLOADED -> {
                    appendLine("Attachment downloaded.")
                    appendLine("File name: ${result.attachmentName}")
                    appendLine("Mime type: ${result.attachmentMimeType ?: "unknown"}")
                    appendLine("Bytes: ${result.attachmentBytes ?: 0}")
                    append("Saved to: ${result.attachmentFile?.absolutePath}")
                }
            }
        }

        renderStatus(summary)
    }

    private fun renderStatus(message: String) {
        statusText.text = message
    }

    private fun setLoading(loading: Boolean) {
        fetchButton.isEnabled = !loading
        fetchButton.text = if (loading) "Working..." else getString(R.string.gmail_fetch_button)
    }

    private fun attachmentDirectory(): File {
        return File(filesDir, "gmail-attachments")
    }

    private companion object {
        const val TAG = "MainActivity"
        const val GMAIL_READONLY_SCOPE = "https://www.googleapis.com/auth/gmail.readonly"
        const val DEFAULT_SENDER = "ostap.radkovskyy@gmail.com"
    }
}
