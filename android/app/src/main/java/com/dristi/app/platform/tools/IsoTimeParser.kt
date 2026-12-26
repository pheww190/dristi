package com.dristi.app.platform.tools

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Parses ISO-8601 timestamps (with offset, Z, local date-time, or date-only) and formats epoch millis.
 * Keeps `minSdk = 29` compatibility via `java.time`.
 */
object IsoTimeParser {
    fun parseToEpochMillis(raw: String?): Long? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        text.toLongOrNull()?.let { return it }
        try {
            return OffsetDateTime.parse(text).toInstant().toEpochMilli()
        } catch (_: Exception) {
        }
        try {
            return Instant.parse(text).toEpochMilli()
        } catch (_: Exception) {
        }
        try {
            return LocalDateTime.parse(text)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        } catch (_: Exception) {
        }
        try {
            return LocalDate.parse(text)
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        } catch (_: Exception) {
        }
        return null
    }

    fun formatIso(epochMs: Long): String =
        Instant.ofEpochMilli(epochMs)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
}
