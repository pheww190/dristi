package com.dristi.app.domain.scheduler

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

enum class ScheduleKind {
    ONCE,
    DAILY,
    WEEKLY,
    INTERVAL,
}

enum class TaskStatus {
    PENDING,
    RUNNING,
    SUCCESS,
    FAILED,
}

enum class TaskCreator {
    USER,
    AI,
}

enum class TaskType {
    AI,
    OFFLINE,
}

data class ScheduleSpec(
    val kind: ScheduleKind,
    val triggerAt: Long? = null,
    val timeOfDayMinutes: Int? = null,
    /** 1 = Monday .. 7 = Sunday (ISO-8601 `DayOfWeek.value`). */
    val dayOfWeek: Int? = null,
    val intervalMinutes: Int? = null,
)

/**
 * Pure schedule calculator (zero Android dependencies) supporting:
 * - `ONCE`: fires once at [ScheduleSpec.triggerAt]
 * - `DAILY`: fires every day at [ScheduleSpec.timeOfDayMinutes] (local time)
 * - `WEEKLY`: fires every week on [ScheduleSpec.dayOfWeek] (1=Mon..7=Sun) at [ScheduleSpec.timeOfDayMinutes]
 * - `INTERVAL`: fires every [ScheduleSpec.intervalMinutes] (minimum 15 min for Android WorkManager reliability)
 */
object ScheduleCalculator {
    const val MIN_INTERVAL_MINUTES = 15
    const val MISSED_RUN_WINDOW_MS = 24L * 60L * 60L * 1_000L // 24 hours

    private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private val DATE_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d · HH:mm", Locale.US)

    fun validate(spec: ScheduleSpec): String? = when (spec.kind) {
        ScheduleKind.ONCE -> {
            if (spec.triggerAt == null || spec.triggerAt <= 0L) "Choose a valid date and time" else null
        }
        ScheduleKind.DAILY -> {
            val min = spec.timeOfDayMinutes
            if (min == null || min !in 0 until 24 * 60) "Time of day must be between 00:00 and 23:59" else null
        }
        ScheduleKind.WEEKLY -> {
            val min = spec.timeOfDayMinutes
            val dow = spec.dayOfWeek
            when {
                dow == null || dow !in 1..7 -> "Day of week must be 1 (Mon) to 7 (Sun)"
                min == null || min !in 0 until 24 * 60 -> "Time of day must be between 00:00 and 23:59"
                else -> null
            }
        }
        ScheduleKind.INTERVAL -> {
            val interval = spec.intervalMinutes
            if (interval == null || interval < MIN_INTERVAL_MINUTES) {
                "Interval must be at least $MIN_INTERVAL_MINUTES minutes"
            } else {
                null
            }
        }
    }

    /**
     * Computes the next epoch-ms fire time strictly after [nowMs], or `null` when a `ONCE` task
     * is already in the past / has completed.
     */
    fun computeNextRunAt(
        spec: ScheduleSpec,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long? = when (spec.kind) {
        ScheduleKind.ONCE -> {
            val at = spec.triggerAt ?: return null
            if (at > nowMs) at else null
        }
        ScheduleKind.DAILY -> {
            val minutes = (spec.timeOfDayMinutes ?: 0).coerceIn(0, 24 * 60 - 1)
            val nowDt = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zoneId)
            val targetTime = LocalTime.of(minutes / 60, minutes % 60)
            var candidate = nowDt.toLocalDate().atTime(targetTime)
            if (!candidate.isAfter(nowDt)) {
                candidate = candidate.plusDays(1)
            }
            candidate.atZone(zoneId).toInstant().toEpochMilli()
        }
        ScheduleKind.WEEKLY -> {
            val minutes = (spec.timeOfDayMinutes ?: 0).coerceIn(0, 24 * 60 - 1)
            val targetDow = DayOfWeek.of((spec.dayOfWeek ?: 1).coerceIn(1, 7))
            val nowDt = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zoneId)
            val targetTime = LocalTime.of(minutes / 60, minutes % 60)
            val deltaDays = (targetDow.value - nowDt.dayOfWeek.value + 7) % 7
            var candidate = nowDt.toLocalDate().plusDays(deltaDays.toLong()).atTime(targetTime)
            if (!candidate.isAfter(nowDt)) {
                candidate = candidate.plusWeeks(1)
            }
            candidate.atZone(zoneId).toInstant().toEpochMilli()
        }
        ScheduleKind.INTERVAL -> {
            val interval = (spec.intervalMinutes ?: MIN_INTERVAL_MINUTES).coerceAtLeast(MIN_INTERVAL_MINUTES)
            nowMs + interval * 60_000L
        }
    }

    /**
     * On boot / reschedule: if a task's `nextRunAt` is in the past by less than 24 hours,
     * catch it up once immediately (`delay = 0`). Otherwise recompute the next future run.
     */
    fun resolveAfterBoot(
        spec: ScheduleSpec,
        storedNextRunAt: Long,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): BootScheduleDecision {
        if (storedNextRunAt > nowMs) {
            return BootScheduleDecision(nextRunAt = storedNextRunAt, runImmediately = false)
        }
        val overdueMs = nowMs - storedNextRunAt
        if (overdueMs in 1..MISSED_RUN_WINDOW_MS) {
            return BootScheduleDecision(nextRunAt = nowMs, runImmediately = true)
        }
        val recomputed = computeNextRunAt(spec, nowMs, zoneId)
        return BootScheduleDecision(nextRunAt = recomputed, runImmediately = false)
    }

    data class BootScheduleDecision(
        val nextRunAt: Long?,
        val runImmediately: Boolean,
    )

    fun formatSummary(
        spec: ScheduleSpec,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String = when (spec.kind) {
        ScheduleKind.ONCE -> {
            val at = spec.triggerAt
            if (at != null && at > 0L) {
                val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(at), zoneId)
                "Once · ${dt.format(DATE_TIME_FMT)}"
            } else {
                "Once"
            }
        }
        ScheduleKind.DAILY -> {
            val min = (spec.timeOfDayMinutes ?: 0).coerceIn(0, 24 * 60 - 1)
            "Daily · ${LocalTime.of(min / 60, min % 60).format(TIME_FMT)}"
        }
        ScheduleKind.WEEKLY -> {
            val min = (spec.timeOfDayMinutes ?: 0).coerceIn(0, 24 * 60 - 1)
            val dow = DayOfWeek.of((spec.dayOfWeek ?: 1).coerceIn(1, 7))
                .getDisplayName(TextStyle.SHORT, Locale.getDefault())
            "Weekly · $dow ${LocalTime.of(min / 60, min % 60).format(TIME_FMT)}"
        }
        ScheduleKind.INTERVAL -> {
            val mins = (spec.intervalMinutes ?: MIN_INTERVAL_MINUTES).coerceAtLeast(MIN_INTERVAL_MINUTES)
            if (mins % 60 == 0) {
                val hrs = mins / 60
                if (hrs == 1) "Every hour" else "Every $hrs hours"
            } else {
                "Every $mins min"
            }
        }
    }

    fun formatNextRun(
        nextRunAt: Long?,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (nextRunAt == null || nextRunAt <= 0L) return "Not scheduled"
        val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(nextRunAt), zoneId)
        return dt.format(DATE_TIME_FMT)
    }
}
