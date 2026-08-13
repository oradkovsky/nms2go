package com.ror.nms2

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GmailAttachmentUtilsTest {
    @Test
    fun firstAttachment_skipsBlankFilenames() {
        val result = GmailAttachmentUtils.firstAttachment(
            sequenceOf(
                GmailAttachmentPart("", "text/plain", "1", null, null),
                GmailAttachmentPart("report.pdf", "application/pdf", "2", null, "attachment; filename=report.pdf")
            )
        )

        assertEquals("report.pdf", result?.fileName)
    }

    @Test
    fun firstAttachment_returnsNullWhenNoAttachmentExists() {
        val result = GmailAttachmentUtils.firstAttachment(
            sequenceOf(
                GmailAttachmentPart("", null, null, null, null),
                GmailAttachmentPart("   ", null, null, null, null)
            )
        )

        assertNull(result)
    }

    @Test
    fun firstAttachment_skipsInlineParts() {
        val result = GmailAttachmentUtils.firstAttachment(
            sequenceOf(
                GmailAttachmentPart("logo.png", "image/png", "1", null, "inline; filename=logo.png"),
                GmailAttachmentPart("invoice.pdf", "application/pdf", "2", null, "attachment; filename=invoice.pdf")
            )
        )

        assertEquals("invoice.pdf", result?.fileName)
    }

    @Test
    fun firstExcelAttachment_prefersXlsWhenMultipleAttachments() {
        val result = GmailAttachmentUtils.firstExcelAttachment(
            sequenceOf(
                GmailAttachmentPart("price.dbf", "application/x-dbf", "1", null, "attachment; filename=price.dbf"),
                GmailAttachmentPart("price.xls", "application/vnd.ms-excel", "2", null, "attachment; filename=price.xls")
            )
        )

        assertEquals("price.xls", result?.fileName)
    }

    @Test
    fun firstExcelAttachment_matchesXlsx() {
        val result = GmailAttachmentUtils.firstExcelAttachment(
            sequenceOf(
                GmailAttachmentPart("report.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "3", null, "attachment; filename=report.xlsx")
            )
        )

        assertEquals("report.xlsx", result?.fileName)
    }

    @Test
    fun firstExcelAttachment_returnsNullWhenNoExcelAttachment() {
        val result = GmailAttachmentUtils.firstExcelAttachment(
            sequenceOf(
                GmailAttachmentPart("price.dbf", "application/x-dbf", "1", null, "attachment; filename=price.dbf"),
                GmailAttachmentPart("invoice.pdf", "application/pdf", "2", null, "attachment; filename=invoice.pdf")
            )
        )

        assertNull(result)
    }

    @Test
    fun sanitizeFileName_replacesUnsupportedCharacters() {
        val sanitized = GmailAttachmentUtils.sanitizeFileName("quarterly report:Q3/2026?.pdf")

        assertEquals("quarterly_report_Q3_2026_.pdf", sanitized)
    }

    @Test
    fun decodeBase64Url_decodesUnpaddedContent() {
        val decoded = GmailAttachmentUtils.decodeBase64Url("SGVsbG8")

        assertArrayEquals("Hello".toByteArray(), decoded)
    }
}
