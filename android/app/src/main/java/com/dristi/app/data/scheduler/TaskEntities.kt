package com.dristi.app.data.scheduler

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.dristi.app.domain.scheduler.ScheduleKind
import com.dristi.app.domain.scheduler.ScheduleSpec
import com.dristi.app.domain.scheduler.TaskCreator
import com.dristi.app.domain.scheduler.TaskStatus

@Entity(
    tableName = "scheduled_tasks",
    indices = [Index("nextRunAt"), Index("conversationId")],
)
data class ScheduledTaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val instruction: String,
    val scheduleKind: String,
    val triggerAt: Long? = null,
    val timeOfDayMinutes: Int? = null,
    val dayOfWeek: Int? = null,
    val intervalMinutes: Int? = null,
    val enabled: Boolean = true,
    val createdBy: String = TaskCreator.USER.name,
    val nextRunAt: Long = 0L,
    val lastRunAt: Long? = null,
    val lastStatus: String = TaskStatus.PENDING.name,
    val lastResult: String? = null,
    val lastError: String? = null,
    val lastReasoning: String? = null,
    val lastToolTraceJson: String? = null,
    val conversationId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    fun scheduleSpec(): ScheduleSpec = ScheduleSpec(
        kind = runCatching { ScheduleKind.valueOf(scheduleKind) }.getOrDefault(ScheduleKind.DAILY),
        triggerAt = triggerAt,
        timeOfDayMinutes = timeOfDayMinutes,
        dayOfWeek = dayOfWeek,
        intervalMinutes = intervalMinutes,
    )

    fun statusEnum(): TaskStatus =
        runCatching { TaskStatus.valueOf(lastStatus) }.getOrDefault(TaskStatus.PENDING)
}

@Entity(
    tableName = "offline_tasks",
    indices = [Index("nextRunAt"), Index("conversationId")],
)
data class OfflineTaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val toolName: String,
    val argsJson: String,
    val scheduleKind: String,
    val triggerAt: Long? = null,
    val timeOfDayMinutes: Int? = null,
    val dayOfWeek: Int? = null,
    val intervalMinutes: Int? = null,
    val enabled: Boolean = true,
    val createdBy: String = TaskCreator.USER.name,
    val nextRunAt: Long = 0L,
    val lastRunAt: Long? = null,
    val lastStatus: String = TaskStatus.PENDING.name,
    val lastResult: String? = null,
    val lastError: String? = null,
    val conversationId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    fun scheduleSpec(): ScheduleSpec = ScheduleSpec(
        kind = runCatching { ScheduleKind.valueOf(scheduleKind) }.getOrDefault(ScheduleKind.DAILY),
        triggerAt = triggerAt,
        timeOfDayMinutes = timeOfDayMinutes,
        dayOfWeek = dayOfWeek,
        intervalMinutes = intervalMinutes,
    )

    fun statusEnum(): TaskStatus =
        runCatching { TaskStatus.valueOf(lastStatus) }.getOrDefault(TaskStatus.PENDING)
}

@Entity(
    tableName = "task_runs",
    indices = [Index(value = ["taskId", "startedAt"])],
)
data class TaskRunEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val taskType: String,
    val startedAt: Long,
    val finishedAt: Long? = null,
    val status: String,
    val output: String? = null,
    val error: String? = null,
    val reasoning: String? = null,
    val toolTraceJson: String? = null,
)

enum class DeviceItemKind {
    ALARM,
    TIMER,
    CALENDAR_EVENT,
    REMINDER,
}

enum class DeviceItemStatus {
    ACTIVE,
    DONE,
    CANCELLED,
}

/**
 * Tracks system-owned entries that Dristi created on the device (Clock alarm/timer, Calendar event,
 * or Dristi reminder note) so Scheduled Tasks can surface them with direct dismiss/delete actions.
 */
@Entity(
    tableName = "device_items",
    indices = [Index(value = ["status", "timeMs"]), Index("conversationId")],
)
data class DeviceItemEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val title: String,
    val timeMs: Long? = null,
    val externalId: String? = null,
    val conversationId: String? = null,
    val status: String = DeviceItemStatus.ACTIVE.name,
    val createdAt: Long = System.currentTimeMillis(),
) {
    fun kindEnum(): DeviceItemKind =
        runCatching { DeviceItemKind.valueOf(kind) }.getOrDefault(DeviceItemKind.REMINDER)

    fun statusEnum(): DeviceItemStatus =
        runCatching { DeviceItemStatus.valueOf(status) }.getOrDefault(DeviceItemStatus.ACTIVE)
}
