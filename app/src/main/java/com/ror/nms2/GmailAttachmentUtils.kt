package com.ror.nms2

import java.util.Base64

data class GmailAttachmentPart(
    val fileName: String,
    val mimeType: String?,
    val attachmentId: String?,
    val inlineData: String?,
    val contentDisposition: String?
)

object GmailAttachmentUtils {
    fun firstAttachment(parts: Sequence<GmailAttachmentPart>): GmailAttachmentPart? {
        return parts.firstOrNull { it.isDownloadableAttachment() }
    }

    fun firstExcelAttachment(parts: Sequence<GmailAttachmentPart>): GmailAttachmentPart? {
        return parts.firstOrNull { it.isDownloadableAttachment() && it.isExcelFile() }
    }

    private fun GmailAttachmentPart.isExcelFile(): Boolean {
        val name = fileName.lowercase()
        return name.endsWith(".xls") || name.endsWith(".xlsx")
    }

    private fun GmailAttachmentPart.isDownloadableAttachment(): Boolean {
        if (fileName.isBlank()) {
            return false
        }
        if (attachmentId.isNullOrBlank() && inlineData.isNullOrBlank()) {
            return false
        }

        val disposition = contentDisposition.orEmpty().lowercase()
        if (disposition.contains("attachment")) {
            return true
        }
        if (disposition.contains("inline")) {
            return false
        }

        return true
    }

    fun sanitizeFileName(fileName: String): String {
        val sanitized = fileName
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\s+"), "_")
            .trim('_')
        return sanitized.ifBlank { "attachment.bin" }
    }

    fun decodeBase64Url(data: String): ByteArray {
        val padding = (4 - data.length % 4) % 4
        val normalized = data + "=".repeat(padding)
        return Base64.getUrlDecoder().decode(normalized)
    }

    fun encodeBase64Url(data: ByteArray): String {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data)
    }
}
