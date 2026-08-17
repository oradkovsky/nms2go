package com.ror.nms2

import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GmailApiClientTest {

    private val client = GmailApiClient(File("unused"))
    private fun subjectLine(raw: String): String =
        raw.lineSequence().first { it.startsWith("Subject:") }

    @Test
    fun buildRawMessage_keepsAsciiSubjectAsIs() {
        val subject = "Order Acme 2026-08-17 10:00"
        val raw = client.buildRawMessage("receiver@example.com", subject, "<p>hi</p>")

        assertEquals("Subject: $subject", subjectLine(raw))
        assertTrue(raw.startsWith("To: receiver@example.com\r\n"))
        assertTrue(raw.contains("Content-Type: text/html; charset=UTF-8\r\n"))
    }

    @Test
    fun buildRawMessage_rfc2047EncodesUnicodeSubject() {
        val subject = "Замовлення Acme 2026-08-17 10:00"
        val raw = client.buildRawMessage("receiver@example.com", subject, "<p>hi</p>")

        val line = subjectLine(raw)
        assertTrue(line.startsWith("Subject: =?UTF-8?B?"))
        assertTrue(line.endsWith("?="))

        val encoded = line.removePrefix("Subject: =?UTF-8?B?").removeSuffix("?=")
        val decoded = String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8)
        assertEquals(subject, decoded)
    }
}