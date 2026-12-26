package com.dristi.app

import com.dristi.app.data.chat.ToolCallRecord
import com.dristi.app.data.chat.ToolCallStatus
import com.dristi.app.data.chat.ToolTraceJson
import com.dristi.app.data.notes.ReminderRepeat
import com.dristi.app.data.notes.ReminderTimeCalculator
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.platform.permissions.SettingsIntentFactory
import com.dristi.app.platform.tools.IsoTimeParser
import java.time.Instant
import java.time.OffsetDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhaseCTest {

    @Test
    fun isoTimeParser_parsesOffsetInstantLocalDateAndEpoch() {
        val offset = "2026-12-26T18:30:00+05:30"
        val expectedMs = OffsetDateTime.parse(offset).toInstant().toEpochMilli()
        assertEquals(expectedMs, IsoTimeParser.parseToEpochMillis(offset))

        val utc = "2026-12-26T13:00:00Z"
        assertEquals(Instant.parse(utc).toEpochMilli(), IsoTimeParser.parseToEpochMillis(utc))

        assertEquals(1234567890L, IsoTimeParser.parseToEpochMillis("1234567890"))
        assertNotNull(IsoTimeParser.parseToEpochMillis("2026-12-26T18:30:00"))
        assertNotNull(IsoTimeParser.parseToEpochMillis("2026-12-26"))
        assertNull(IsoTimeParser.parseToEpochMillis(""))
        assertNull(IsoTimeParser.parseToEpochMillis("not-a-date"))

        val formatted = IsoTimeParser.formatIso(expectedMs)
        assertEquals(expectedMs, IsoTimeParser.parseToEpochMillis(formatted))
    }

    @Test
    fun reminderTimeCalculator_handlesNoneDailyWeekly() {
        val baseMs = 1_798_000_000_000L
        assertNull(ReminderTimeCalculator.nextOccurrence(baseMs, ReminderRepeat.NONE, baseMs + 1000))

        val dailyNext = ReminderTimeCalculator.nextOccurrence(baseMs, ReminderRepeat.DAILY, baseMs + 60_000L)
        assertNotNull(dailyNext)
        assertTrue(dailyNext!! > baseMs + 60_000L)
        assertEquals(24L * 60L * 60L * 1000L, dailyNext - baseMs)

        val weeklyNext = ReminderTimeCalculator.nextOccurrence(baseMs, ReminderRepeat.WEEKLY, baseMs + 60_000L)
        assertNotNull(weeklyNext)
        assertEquals(7L * 24L * 60L * 60L * 1000L, weeklyNext!! - baseMs)

        // Already in the future -> keeps original time
        assertEquals(baseMs, ReminderTimeCalculator.nextOccurrence(baseMs, ReminderRepeat.DAILY, baseMs - 60_000L))
    }

    @Test
    fun toolTraceJson_roundTripsRecordsIncludingRunning() {
        val records = listOf(
            ToolCallRecord(
                id = "1",
                callId = "c1",
                toolName = "list_events",
                argumentsJson = """{"limit":5}""",
                resultText = """{"count":2}""",
                status = ToolCallStatus.SUCCESS,
                durationMs = 42L,
                orderIndex = 0,
                createdAt = 100L,
            ),
            ToolCallRecord(
                id = "2",
                callId = "c2",
                toolName = "set_brightness",
                argumentsJson = """{"percent":50}""",
                resultText = "",
                status = ToolCallStatus.RUNNING,
                durationMs = 0L,
                orderIndex = 1,
                createdAt = 200L,
            ),
        )
        val encoded = ToolTraceJson.encode(records)
        val decoded = ToolTraceJson.decode(encoded)
        assertEquals(2, decoded.size)
        assertEquals("list_events", decoded[0].toolName)
        assertEquals(ToolCallStatus.SUCCESS, decoded[0].status)
        assertEquals(42L, decoded[0].durationMs)
        assertEquals("set_brightness", decoded[1].toolName)
        assertEquals(ToolCallStatus.RUNNING, decoded[1].status)
        assertTrue(ToolTraceJson.decode(null).isEmpty())
        assertTrue(ToolTraceJson.decode("invalid json").isEmpty())
    }

    @Test
    fun settingsIntentFactory_containsOnlySupportedPanelKeys() {
        assertEquals(
            setOf("internet", "wifi", "nfc", "volume", "bluetooth"),
            SettingsIntentFactory.PANEL_KEYS.toSet(),
        )
        assertFalse(SettingsIntentFactory.PANEL_KEYS.contains("dark_mode"))
    }

    @Test
    fun toolPermissions_phaseCDefaultsAreEnabled() {
        assertTrue(ToolPermissions.phaseCDefaultOnIds.contains(ToolPermissions.SYSTEM_DND))
        assertTrue(ToolPermissions.phaseCDefaultOnIds.contains(ToolPermissions.CALL_LOG_READ))
        assertTrue(ToolPermissions.phaseCDefaultOnIds.contains(ToolPermissions.SMS_READ))
    }
}
