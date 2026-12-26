package com.dristi.app

import com.dristi.app.core.error.AppError
import com.dristi.app.domain.scheduler.OfflineToolAllowlist
import com.dristi.app.domain.scheduler.ScheduleCalculator
import com.dristi.app.domain.scheduler.ScheduleKind
import com.dristi.app.domain.scheduler.ScheduleSpec
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolOrigin
import com.dristi.app.domain.tools.ToolPermissionGate
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolRegistry
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleCalculatorTest {

    private val utc = ZoneOffset.UTC
    private val baseNowMs = LocalDateTime.of(2026, 12, 26, 10, 0).toInstant(utc).toEpochMilli()

    @Test
    fun `interval rejects less than 15 minutes`() {
        val err = ScheduleCalculator.validate(
            ScheduleSpec(kind = ScheduleKind.INTERVAL, intervalMinutes = 10),
        )
        assertNotNull(err)
        assertNull(
            ScheduleCalculator.validate(
                ScheduleSpec(kind = ScheduleKind.INTERVAL, intervalMinutes = 15),
            ),
        )
    }

    @Test
    fun `daily picks today if time is in future and tomorrow if passed`() {
        val laterToday = ScheduleCalculator.computeNextRunAt(
            ScheduleSpec(kind = ScheduleKind.DAILY, timeOfDayMinutes = 14 * 60 + 30),
            nowMs = baseNowMs,
            zoneId = utc,
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 26, 14, 30).toInstant(utc).toEpochMilli(),
            laterToday,
        )

        val earlierTomorrow = ScheduleCalculator.computeNextRunAt(
            ScheduleSpec(kind = ScheduleKind.DAILY, timeOfDayMinutes = 7 * 60),
            nowMs = baseNowMs,
            zoneId = utc,
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 27, 7, 0).toInstant(utc).toEpochMilli(),
            earlierTomorrow,
        )
    }

    @Test
    fun `weekly advances to next matching weekday`() {
        // 2026-12-26 is Saturday (dayOfWeek = 6). Target Monday (1) at 09:00 -> 2026-12-28 09:00.
        val nextMonday = ScheduleCalculator.computeNextRunAt(
            ScheduleSpec(kind = ScheduleKind.WEEKLY, dayOfWeek = 1, timeOfDayMinutes = 9 * 60),
            nowMs = baseNowMs,
            zoneId = utc,
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 28, 9, 0).toInstant(utc).toEpochMilli(),
            nextMonday,
        )
    }

    @Test
    fun `resolveAfterBoot catches up missed run under 24 hours`() {
        val spec = ScheduleSpec(kind = ScheduleKind.DAILY, timeOfDayMinutes = 7 * 60)
        val missedThreeHoursAgo = baseNowMs - 3L * 60L * 60L * 1_000L
        val decision = ScheduleCalculator.resolveAfterBoot(spec, missedThreeHoursAgo, baseNowMs, utc)
        assertTrue(decision.runImmediately)
        assertEquals(baseNowMs, decision.nextRunAt)
    }

    @Test
    fun `resolveAfterBoot recomputes when missed run is older than 24 hours`() {
        val spec = ScheduleSpec(kind = ScheduleKind.DAILY, timeOfDayMinutes = 7 * 60)
        val missedTwoDaysAgo = baseNowMs - 48L * 60L * 60L * 1_000L
        val decision = ScheduleCalculator.resolveAfterBoot(spec, missedTwoDaysAgo, baseNowMs, utc)
        assertFalse(decision.runImmediately)
        assertEquals(
            LocalDateTime.of(2026, 12, 27, 7, 0).toInstant(utc).toEpochMilli(),
            decision.nextRunAt,
        )
    }

    @Test
    fun `offline allowlist allows device actions and rejects network tools`() {
        assertTrue(OfflineToolAllowlist.isAllowed("set_dnd"))
        assertTrue(OfflineToolAllowlist.isAllowed("set_alarm"))
        assertFalse(OfflineToolAllowlist.isAllowed("create_scheduled_task"))
        assertFalse(OfflineToolAllowlist.isAllowed("extract_document"))
    }

    @Test
    fun `scheduler and document permissions default off and gate AGENT origin`() = runTest {
        assertFalse(ToolPermissions.find(ToolPermissions.SCHEDULER_MANAGE)!!.defaultOn)
        assertFalse(ToolPermissions.find(ToolPermissions.SCHEDULER_OFFLINE)!!.defaultOn)
        assertFalse(ToolPermissions.find(ToolPermissions.DOCUMENTS_READ)!!.defaultOn)

        val stubTool = object : Tool {
            override val name = "stub_sched"
            override val description = "stub"
            override val permissionId = ToolPermissions.SCHEDULER_MANAGE
            override val permission: String? = null
            override val specialAccess: SpecialAccess = SpecialAccess.NONE
            override val stateChanging: Boolean = false
            override val params: JsonObject = JsonSchema.objectSchema(emptyMap())
            override suspend fun execute(args: JsonObject): ToolResult = ToolResult.Success("ok")
        }
        val gate = object : ToolPermissionGate {
            override suspend fun isEnabled(permissionId: String): Boolean = false
        }
        val registry = ToolRegistry(listOf(stubTool), gate)

        val agentRes = registry.execute("stub_sched", JsonObject(emptyMap()), ToolOrigin.AGENT)
        assertTrue(agentRes is ToolResult.Failure)
        assertTrue((agentRes as ToolResult.Failure).error is AppError.PermissionDenied)

        val interactiveRes = registry.execute("stub_sched", JsonObject(emptyMap()), ToolOrigin.INTERACTIVE)
        assertTrue(interactiveRes is ToolResult.Success)
    }
}
