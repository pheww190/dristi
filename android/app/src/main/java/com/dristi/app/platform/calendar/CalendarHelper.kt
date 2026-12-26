package com.dristi.app.platform.calendar

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone

data class CalendarEventItem(
    val id: Long,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val location: String,
    val description: String,
    val allDay: Boolean,
)

class CalendarHelper(private val context: Context) {

    fun listEvents(startMs: Long, endMs: Long, limit: Int = 25): List<CalendarEventItem> {
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, startMs)
        ContentUris.appendId(builder, endMs)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.ALL_DAY,
        )
        val items = mutableListOf<CalendarEventItem>()
        context.contentResolver.query(
            builder.build(),
            projection,
            null,
            null,
            "${CalendarContract.Instances.BEGIN} ASC",
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
            val titleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
            val beginIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
            val endIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.END)
            val locIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_LOCATION)
            val descIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.DESCRIPTION)
            val allDayIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
            while (cursor.moveToNext() && items.size < limit) {
                items.add(
                    CalendarEventItem(
                        id = cursor.getLong(idIdx),
                        title = cursor.getString(titleIdx).orEmpty(),
                        startMs = cursor.getLong(beginIdx),
                        endMs = cursor.getLong(endIdx),
                        location = cursor.getString(locIdx).orEmpty(),
                        description = cursor.getString(descIdx).orEmpty(),
                        allDay = cursor.getInt(allDayIdx) == 1,
                    ),
                )
            }
        }
        return items
    }

    fun searchEvents(query: String, limit: Int = 25): List<CalendarEventItem> {
        val now = System.currentTimeMillis()
        val startMs = now - 30L * DAY_MS
        val endMs = now + 365L * DAY_MS
        val needle = query.trim()
        return listEvents(startMs, endMs, limit = 200)
            .filter {
                needle.isEmpty() ||
                    it.title.contains(needle, ignoreCase = true) ||
                    it.description.contains(needle, ignoreCase = true) ||
                    it.location.contains(needle, ignoreCase = true)
            }
            .take(limit)
    }

    fun findDefaultWritableCalendarId(): Long? {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
        )
        val selection = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
        val args = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())

        var fallbackId: Long? = null
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection,
            selection,
            args,
            null,
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
            val primaryIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.IS_PRIMARY)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                if (cursor.getInt(primaryIdx) == 1) return id
                if (fallbackId == null) fallbackId = id
            }
        }
        return fallbackId
    }

    fun createEvent(
        title: String,
        startMs: Long,
        endMs: Long,
        location: String? = null,
        description: String? = null,
        reminderMinutes: Int? = null,
        allDay: Boolean = false,
    ): Long {
        val calendarId = findDefaultWritableCalendarId()
            ?: throw IllegalStateException("no calendar")
        val (effectiveStart, effectiveEnd) = if (allDay) {
            normalizeAllDayRange(startMs, endMs)
        } else {
            startMs to endMs.coerceAtLeast(startMs + 60_000L)
        }
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, title.trim())
            put(CalendarContract.Events.DTSTART, effectiveStart)
            put(CalendarContract.Events.DTEND, effectiveEnd)
            put(
                CalendarContract.Events.EVENT_TIMEZONE,
                if (allDay) "UTC" else TimeZone.getDefault().id,
            )
            put(CalendarContract.Events.ALL_DAY, if (allDay) 1 else 0)
            if (!location.isNullOrBlank()) put(CalendarContract.Events.EVENT_LOCATION, location.trim())
            if (!description.isNullOrBlank()) put(CalendarContract.Events.DESCRIPTION, description.trim())
        }
        val uri: Uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            ?: throw IllegalStateException("Failed to insert calendar event")
        val eventId = ContentUris.parseId(uri)

        if (reminderMinutes != null && reminderMinutes >= 0) {
            val reminderValues = ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, eventId)
                put(CalendarContract.Reminders.MINUTES, reminderMinutes)
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            }
            context.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, reminderValues)
        }
        return eventId
    }

    fun updateEvent(
        eventId: Long,
        title: String? = null,
        startMs: Long? = null,
        endMs: Long? = null,
        location: String? = null,
        description: String? = null,
    ): Boolean {
        val values = ContentValues().apply {
            if (title != null) put(CalendarContract.Events.TITLE, title.trim())
            if (startMs != null) put(CalendarContract.Events.DTSTART, startMs)
            if (endMs != null) put(CalendarContract.Events.DTEND, endMs)
            if (location != null) put(CalendarContract.Events.EVENT_LOCATION, location.trim())
            if (description != null) put(CalendarContract.Events.DESCRIPTION, description.trim())
        }
        if (values.size() == 0) return false
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        return context.contentResolver.update(uri, values, null, null) > 0
    }

    fun deleteEvent(eventId: Long): Boolean {
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        return context.contentResolver.delete(uri, null, null) > 0
    }

    fun buildOpenEventIntent(eventId: Long, startMs: Long, endMs: Long): Intent =
        Intent(Intent.ACTION_VIEW).apply {
            data = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    companion object {
        const val DAY_MS = 24L * 60L * 60L * 1000L

        /**
         * Android's CalendarContract requires all-day events to use UTC midnight boundaries
         * for `DTSTART` and `DTEND`, spanning at least one full day.
         */
        fun normalizeAllDayRange(
            startMs: Long,
            endMs: Long,
            zoneId: ZoneId = ZoneId.systemDefault(),
        ): Pair<Long, Long> {
            val startDate = Instant.ofEpochMilli(startMs).atZone(zoneId).toLocalDate()
            val endDateRaw = Instant.ofEpochMilli(endMs).atZone(zoneId).toLocalDate()
            val dtStart = startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            val minEnd = startDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            val endCandidate = endDateRaw.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            return dtStart to maxOf(minEnd, endCandidate)
        }
    }
}
