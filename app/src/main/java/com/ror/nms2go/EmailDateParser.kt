package com.ror.nms2go

import com.ror.nms2go.utils.AppLog
import java.text.SimpleDateFormat
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Date
import java.util.Locale

object EmailDateParser {
    private const val TAG = "EmailDateParser"
    private const val OVERVIEW_OUTPUT_PATTERN = "dd.MM.yyyy HH:mm"

    private val rfc1123 = DateTimeFormatter.RFC_1123_DATE_TIME

    private val fallbackPatterns = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss z",
        "EEE, dd MMM yyyy HH:mm:ss Z (z)",
        "EEE, d MMM yyyy HH:mm:ss Z",
        "EEE, d MMM yyyy HH:mm:ss z",
        "dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss",
        "EEE MMM dd HH:mm:ss yyyy Z",
        "EEE MMM dd HH:mm:ss yyyy"
    )

    fun formatForOverview(dateHeader: String?, internalDateMillis: Long?): String? {
        val overviewOutputFormat = SimpleDateFormat(
            OVERVIEW_OUTPUT_PATTERN,
            Locale.getDefault()
        )
        // Prefer internalDate – it's the exact time Gmail received the price email
        if (internalDateMillis != null) {
            return overviewOutputFormat.format(Date(internalDateMillis))
        }
        return formatEmailDateInternal(dateHeader, overviewOutputFormat)
    }

    private fun formatEmailDateInternal(
        dateHeader: String?,
        targetFormat: SimpleDateFormat
    ): String? {
        if (dateHeader.isNullOrBlank()) return null
        val trimmed = dateHeader.trim()
        // Try java.time RFC1123 first (handles most Gmail dates)
        try {
            val zdt = ZonedDateTime.parse(trimmed, rfc1123)
            return targetFormat.format(Date.from(zdt.toInstant()))
        } catch (error: DateTimeParseException) {
            AppLog.d(TAG, "RFC1123 parse failed for '$trimmed': ${error.message}")
        } catch (error: Exception) {
            AppLog.d(TAG, "RFC1123 parse crashed for '$trimmed': ${error.message}")
        }
        // Remove comments like " (UTC)" -> keep for pattern that includes it
        // Try SimpleDateFormat fallbacks with ENGLISH locale (month names are English)
        for (pattern in fallbackPatterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.ENGLISH)
                sdf.isLenient = true
                val date = sdf.parse(trimmed) ?: continue
                return targetFormat.format(date)
            } catch (error: Exception) {
                AppLog.d(TAG, "Fallback pattern '$pattern' failed for '$trimmed': ${error.message}")
            }
        }
        // Last resort: try to remove day-of-week if mismatched (Gmail sometimes has wrong DoW)
        // e.g., "Tue, 12 Aug 2025" where DoW doesn't match date -> parsing fails strictly.
        // Strip leading "EEE, " and try again.
        val withoutDow = trimmed.substringAfter(", ", trimmed)
        if (withoutDow != trimmed) {
            for (pattern in listOf(
                "dd MMM yyyy HH:mm:ss Z",
                "d MMM yyyy HH:mm:ss Z",
                "dd MMM yyyy HH:mm:ss z"
            )) {
                try {
                    val sdf = SimpleDateFormat(pattern, Locale.ENGLISH)
                    sdf.isLenient = true
                    val date = sdf.parse(withoutDow) ?: continue
                    return targetFormat.format(date)
                } catch (error: Exception) {
                    AppLog.d(
                        TAG,
                        "Fallback pattern '$pattern' failed for '$withoutDow': ${error.message}"
                    )
                }
            }
        }
        return null
    }
}
