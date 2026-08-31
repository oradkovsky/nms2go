package com.ror.nms2go

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64

data class GmailLookupResult(
    val senderQuery: String,
    val messageId: String?,
    val subject: String?,
    val from: String?,
    val date: String?,
    val snippet: String?,
    val attachmentFile: File?,
    val attachmentMimeType: String?,
    val attachmentName: String?,
    val attachmentBytes: Int?,
    val outcome: Outcome
) {
    enum class Outcome {
        NO_MESSAGES,
        NO_ATTACHMENTS,
        ATTACHMENT_DOWNLOADED,
        ERROR
    }
}

data class SenderOverview(
    val senderQuery: String,
    val messageId: String?,
    val subject: String?,
    val from: String?,
    val date: String?,
    val hasAttachment: Boolean,
    val status: Status
) {
    enum class Status {
        FOUND,
        NO_MESSAGES,
        NO_ATTACHMENTS
    }
}

class GmailApiClient(private val outputDirectory: File) {
    fun loadOverview(
        senders: List<String>,
        accessToken: String
    ): List<SenderOverview> {
        return senders.map { sender ->
            val listResponse = getJson(
                path = "/gmail/v1/users/me/messages?q=${
                    urlEncode("from:$sender")
                }&maxResults=50",
                accessToken = accessToken
            )
            val messages = listResponse.optJSONArray("messages")
            if (messages == null || messages.length() == 0) {
                return@map SenderOverview(
                    senderQuery = sender,
                    messageId = null,
                    subject = null,
                    from = null,
                    date = null,
                    hasAttachment = false,
                    status = SenderOverview.Status.NO_MESSAGES
                )
            }

            var newestWithAttachment: SenderOverview? = null
            for (index in 0 until messages.length()) {
                val messageId = messages.getJSONObject(index).getString("id")
                val message = getJson(
                    path = "/gmail/v1/users/me/messages/$messageId?format=full",
                    accessToken = accessToken
                )
                val payload = message.optJSONObject("payload") ?: JSONObject()
                val part = GmailAttachmentUtils.firstAttachment(flattenAttachments(payload))
                val rawDateHeader = headerValue(payload, "Date")
                val internalDateMillis = message.optString("internalDate").toLongOrNull()
                // Overview must show actual price date/time, not current date. Use Gmail's internalDate
                // (when the price email arrived) formatted as dd.MM.yyyy HH:mm.
                val overviewDate = EmailDateParser.formatForOverview(rawDateHeader, internalDateMillis)
                val overview = SenderOverview(
                    senderQuery = sender,
                    messageId = messageId,
                    subject = headerValue(payload, "Subject"),
                    from = headerValue(payload, "From"),
                    date = overviewDate,
                    hasAttachment = part != null,
                    status = if (part != null) {
                        SenderOverview.Status.FOUND
                    } else {
                        SenderOverview.Status.NO_ATTACHMENTS
                    }
                )
                if (part != null) {
                    newestWithAttachment = overview
                    break
                }
            }

            newestWithAttachment ?: SenderOverview(
                senderQuery = sender,
                messageId = null,
                subject = null,
                from = null,
                date = null,
                hasAttachment = false,
                status = SenderOverview.Status.NO_ATTACHMENTS
            )
        }
    }

    fun downloadAttachmentForMessage(messageId: String, accessToken: String): File? {
        val message = getJson(
            path = "/gmail/v1/users/me/messages/$messageId?format=full",
            accessToken = accessToken
        )
        val payload = message.optJSONObject("payload") ?: JSONObject()
        val parts = flattenAttachments(payload)
        val part = GmailAttachmentUtils.firstExcelAttachment(parts)
            ?: GmailAttachmentUtils.firstAttachment(parts)
            ?: return null

        val bytes = when {
            !part.inlineData.isNullOrBlank() -> GmailAttachmentUtils.decodeBase64Url(part.inlineData)
            !part.attachmentId.isNullOrBlank() -> {
                val attachmentBody = getJson(
                    path = "/gmail/v1/users/me/messages/$messageId/attachments/${part.attachmentId}",
                    accessToken = accessToken
                )
                GmailAttachmentUtils.decodeBase64Url(attachmentBody.getString("data"))
            }

            else -> throw IOException("Attachment metadata exists but Gmail did not return attachment data.")
        }

        return writeAttachment(part, bytes)
    }

    fun findLatestMessageAndDownloadAttachment(sender: String, accessToken: String): GmailLookupResult {
        val listResponse = getJson(
            path = "/gmail/v1/users/me/messages?q=${
                urlEncode("from:$sender")
            }&maxResults=50",
            accessToken = accessToken
        )
        val messages = listResponse.optJSONArray("messages")
        if (messages == null || messages.length() == 0) {
            return GmailLookupResult(
                senderQuery = sender,
                messageId = null,
                subject = null,
                from = null,
                date = null,
                snippet = null,
                attachmentFile = null,
                attachmentMimeType = null,
                attachmentName = null,
                attachmentBytes = null,
                outcome = GmailLookupResult.Outcome.NO_MESSAGES
            )
        }

        for (index in 0 until messages.length()) {
            val messageId = messages.getJSONObject(index).getString("id")
            val message = getJson(
                path = "/gmail/v1/users/me/messages/$messageId?format=full",
                accessToken = accessToken
            )
            val payload = message.optJSONObject("payload") ?: JSONObject()

            val parts = flattenAttachments(payload)
            val part = GmailAttachmentUtils.firstExcelAttachment(parts)
                ?: GmailAttachmentUtils.firstAttachment(parts)
            if (part != null) {
                val bytes = when {
                    !part.inlineData.isNullOrBlank() -> GmailAttachmentUtils.decodeBase64Url(part.inlineData)
                    !part.attachmentId.isNullOrBlank() -> {
                        val attachmentBody = getJson(
                            path = "/gmail/v1/users/me/messages/$messageId/attachments/${part.attachmentId}",
                            accessToken = accessToken
                        )
                        GmailAttachmentUtils.decodeBase64Url(attachmentBody.getString("data"))
                    }

                    else -> throw IOException("Attachment metadata exists but Gmail did not return attachment data.")
                }

                val outputFile = writeAttachment(part, bytes)

                return GmailLookupResult(
                    senderQuery = sender,
                    messageId = messageId,
                    subject = headerValue(payload, "Subject"),
                    from = headerValue(payload, "From"),
                    date = headerValue(payload, "Date"),
                    snippet = message.optString("snippet"),
                    attachmentFile = outputFile,
                    attachmentMimeType = part.mimeType,
                    attachmentName = part.fileName,
                    attachmentBytes = bytes.size,
                    outcome = GmailLookupResult.Outcome.ATTACHMENT_DOWNLOADED
                )
            }
        }

        return GmailLookupResult(
            senderQuery = sender,
            messageId = null,
            subject = null,
            from = null,
            date = null,
            snippet = null,
            attachmentFile = null,
            attachmentMimeType = null,
            attachmentName = null,
            attachmentBytes = null,
            outcome = GmailLookupResult.Outcome.NO_ATTACHMENTS
        )
    }

    fun findLatestMessagesAndDownloadAttachments(
        senders: List<String>,
        accessToken: String
    ): List<GmailLookupResult> {
        return senders.map { sender ->
            try {
                findLatestMessageAndDownloadAttachment(sender, accessToken)
            } catch (e: IOException) {
                GmailLookupResult(
                    senderQuery = sender,
                    messageId = null,
                    subject = null,
                    from = null,
                    date = null,
                    snippet = null,
                    attachmentFile = null,
                    attachmentMimeType = null,
                    attachmentName = null,
                    attachmentBytes = null,
                    outcome = GmailLookupResult.Outcome.ERROR
                )
            }
        }
    }

    fun sendMessage(to: String, subject: String, htmlBody: String, accessToken: String) {
        val raw = buildRawMessage(to, subject, htmlBody)
        val payload = JSONObject()
            .put("raw", GmailAttachmentUtils.encodeBase64Url(raw.toByteArray(StandardCharsets.UTF_8)))
        postJson("/gmail/v1/users/me/messages/send", payload, accessToken)
    }

    internal fun writeAttachment(part: GmailAttachmentPart, bytes: ByteArray): File {
        if (!outputDirectory.exists()) {
            outputDirectory.mkdirs()
        }
        if (GmailAttachmentUtils.isZipArchive(part.fileName, part.mimeType)) {
            return GmailAttachmentUtils.extractExcelFromZip(bytes, outputDirectory)
                ?: throw IOException("No Excel file found inside archive '${part.fileName}'")
        }
        return File(outputDirectory, GmailAttachmentUtils.sanitizeFileName(part.fileName))
            .apply { writeBytes(bytes) }
    }

    internal fun buildRawMessage(to: String, subject: String, htmlBody: String): String {
        return buildString {
            append("To: ").append(to).append("\r\n")
            append("Subject: ").append(encodeRfc2047(subject)).append("\r\n")
            append("MIME-Version: 1.0\r\n")
            append("Content-Type: text/html; charset=UTF-8\r\n")
            append("\r\n")
            append(htmlBody)
        }
    }

    private fun encodeRfc2047(value: String): String {
        if (value.all { it.code < 0x80 }) return value
        return "=?UTF-8?B?" +
            Base64.getEncoder().encodeToString(value.toByteArray(StandardCharsets.UTF_8)) +
            "?="
    }

    private fun getJson(path: String, accessToken: String): JSONObject {
        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Accept", "application/json")
            connectTimeout = 15_000
            readTimeout = 15_000
        }

        return connection.useJsonResponse()
    }

    private fun postJson(path: String, payload: JSONObject, accessToken: String) {
        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
            connectTimeout = 15_000
            readTimeout = 15_000
        }
        try {
            connection.outputStream.use { stream ->
                stream.write(payload.toString().toByteArray(StandardCharsets.UTF_8))
            }
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()
                ?.use { it.readText() }
                .orEmpty()
            if (status !in 200..299) {
                throw IOException("Gmail API request failed with HTTP $status: $body")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun flattenAttachments(part: JSONObject): Sequence<GmailAttachmentPart> = sequence {
        val fileName = part.optString("filename")
        if (fileName.isNotBlank()) {
            val body = part.optJSONObject("body")
            yield(
                GmailAttachmentPart(
                    fileName = fileName,
                    mimeType = part.optString("mimeType"),
                    attachmentId = body?.optString("attachmentId"),
                    inlineData = body?.optString("data"),
                    contentDisposition = headerValue(part, "Content-Disposition")
                )
            )
        }

        val parts = part.optJSONArray("parts") ?: JSONArray()
        for (index in 0 until parts.length()) {
            yieldAll(flattenAttachments(parts.getJSONObject(index)))
        }
    }

    private fun headerValue(payload: JSONObject, headerName: String): String? {
        val headers = payload.optJSONArray("headers") ?: return null
        for (index in 0 until headers.length()) {
            val header = headers.getJSONObject(index)
            if (headerName.equals(header.optString("name"), ignoreCase = true)) {
                return header.optString("value")
            }
        }
        return null
    }

    private fun HttpURLConnection.useJsonResponse(): JSONObject {
        return try {
            val body = (if (responseCode in 200..299) inputStream else errorStream)
                ?.bufferedReader()
                ?.use { it.readText() }
                .orEmpty()
            if (responseCode !in 200..299) {
                throw IOException("Gmail API request failed with HTTP $responseCode: $body")
            }
            JSONObject(body)
        } finally {
            disconnect()
        }
    }

    private fun urlEncode(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.toString())
    }

    private companion object {
        const val BASE_URL = "https://gmail.googleapis.com"
    }
}
