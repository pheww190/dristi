package com.dristi.app.data.scheduler

import com.dristi.app.domain.scheduler.ScheduleCalculator
import com.dristi.app.domain.scheduler.ScheduleSpec
import com.dristi.app.domain.scheduler.TaskCreator
import com.dristi.app.domain.scheduler.TaskStatus
import com.dristi.app.domain.scheduler.TaskType
import java.util.UUID
import kotlinx.coroutines.flow.Flow

class TaskRepository(
    private val dao: TaskDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    // --- AI Scheduled Tasks ---
    fun observeScheduledTasks(): Flow<List<ScheduledTaskEntity>> = dao.observeScheduledTasks()
    fun observeScheduledTasksByConversation(conversationId: String): Flow<List<ScheduledTaskEntity>> =
        dao.observeScheduledTasksByConversation(conversationId)
    suspend fun getScheduledTasksByConversation(conversationId: String): List<ScheduledTaskEntity> =
        dao.getScheduledTasksByConversation(conversationId)
    fun observeScheduledTask(id: String): Flow<ScheduledTaskEntity?> = dao.observeScheduledTask(id)
    suspend fun getScheduledTask(id: String): ScheduledTaskEntity? = dao.getScheduledTask(id)
    suspend fun getAllScheduledTasks(): List<ScheduledTaskEntity> = dao.getAllScheduledTasks()
    suspend fun getEnabledScheduledTasks(): List<ScheduledTaskEntity> = dao.getEnabledScheduledTasks()

    suspend fun saveScheduledTask(
        id: String? = null,
        title: String,
        instruction: String,
        schedule: ScheduleSpec,
        enabled: Boolean = true,
        createdBy: TaskCreator = TaskCreator.USER,
        conversationId: String? = null,
    ): ScheduledTaskEntity {
        val now = clock()
        val existing = id?.let { dao.getScheduledTask(it) }
        val nextRun = if (enabled) {
            ScheduleCalculator.computeNextRunAt(schedule, now) ?: 0L
        } else {
            0L
        }
        val entity = ScheduledTaskEntity(
            id = existing?.id ?: id ?: UUID.randomUUID().toString(),
            title = title.trim(),
            instruction = instruction.trim(),
            scheduleKind = schedule.kind.name,
            triggerAt = schedule.triggerAt,
            timeOfDayMinutes = schedule.timeOfDayMinutes,
            dayOfWeek = schedule.dayOfWeek,
            intervalMinutes = schedule.intervalMinutes,
            enabled = enabled && nextRun > 0L,
            createdBy = existing?.createdBy ?: createdBy.name,
            nextRunAt = nextRun,
            lastRunAt = existing?.lastRunAt,
            lastStatus = existing?.lastStatus ?: TaskStatus.PENDING.name,
            lastResult = existing?.lastResult,
            lastError = existing?.lastError,
            conversationId = existing?.conversationId ?: conversationId?.takeIf { it.isNotBlank() },
            createdAt = existing?.createdAt ?: now,
        )
        dao.upsertScheduledTask(entity)
        return entity
    }

    suspend fun setScheduledTaskEnabled(id: String, enabled: Boolean): ScheduledTaskEntity? {
        val task = dao.getScheduledTask(id) ?: return null
        val now = clock()
        val nextRun = if (enabled) {
            ScheduleCalculator.computeNextRunAt(task.scheduleSpec(), now) ?: 0L
        } else {
            0L
        }
        val updated = task.copy(
            enabled = enabled && nextRun > 0L,
            nextRunAt = nextRun,
        )
        dao.updateScheduledTask(updated)
        return updated
    }

    suspend fun markScheduledTaskRunning(id: String): String {
        val now = clock()
        val runId = UUID.randomUUID().toString()
        val task = dao.getScheduledTask(id)
        if (task != null) {
            dao.updateScheduledTask(task.copy(lastStatus = TaskStatus.RUNNING.name, lastRunAt = now, lastError = null))
        }
        dao.insertRun(
            TaskRunEntity(
                id = runId,
                taskId = id,
                taskType = TaskType.AI.name,
                startedAt = now,
                status = TaskStatus.RUNNING.name,
            ),
        )
        return runId
    }

    suspend fun markScheduledTaskFinished(
        id: String,
        runId: String,
        success: Boolean,
        result: String? = null,
        error: String? = null,
        reasoning: String? = null,
        toolTraceJson: String? = null,
    ): ScheduledTaskEntity? {
        val now = clock()
        val task = dao.getScheduledTask(id) ?: return null
        val spec = task.scheduleSpec()
        val nextRun = if (task.enabled) ScheduleCalculator.computeNextRunAt(spec, now) else null
        val stillEnabled = task.enabled && nextRun != null
        val updated = task.copy(
            enabled = stillEnabled,
            nextRunAt = nextRun ?: 0L,
            lastRunAt = now,
            lastStatus = if (success) TaskStatus.SUCCESS.name else TaskStatus.FAILED.name,
            lastResult = if (success) result else task.lastResult,
            lastError = if (success) null else error,
            lastReasoning = reasoning ?: task.lastReasoning,
            lastToolTraceJson = toolTraceJson ?: task.lastToolTraceJson,
        )
        dao.updateScheduledTask(updated)
        dao.insertRun(
            TaskRunEntity(
                id = runId,
                taskId = id,
                taskType = TaskType.AI.name,
                startedAt = task.lastRunAt ?: now,
                finishedAt = now,
                status = updated.lastStatus,
                output = result,
                error = error,
                reasoning = reasoning,
                toolTraceJson = toolTraceJson,
            ),
        )
        return updated
    }

    suspend fun deleteScheduledTask(id: String) {
        dao.deleteRunsForTask(id)
        dao.deleteScheduledTask(id)
    }

    // --- Offline Device Tasks ---
    fun observeOfflineTasks(): Flow<List<OfflineTaskEntity>> = dao.observeOfflineTasks()
    fun observeOfflineTasksByConversation(conversationId: String): Flow<List<OfflineTaskEntity>> =
        dao.observeOfflineTasksByConversation(conversationId)
    suspend fun getOfflineTasksByConversation(conversationId: String): List<OfflineTaskEntity> =
        dao.getOfflineTasksByConversation(conversationId)
    fun observeOfflineTask(id: String): Flow<OfflineTaskEntity?> = dao.observeOfflineTask(id)
    suspend fun getOfflineTask(id: String): OfflineTaskEntity? = dao.getOfflineTask(id)
    suspend fun getAllOfflineTasks(): List<OfflineTaskEntity> = dao.getAllOfflineTasks()
    suspend fun getEnabledOfflineTasks(): List<OfflineTaskEntity> = dao.getEnabledOfflineTasks()

    suspend fun saveOfflineTask(
        id: String? = null,
        title: String,
        toolName: String,
        argsJson: String,
        schedule: ScheduleSpec,
        enabled: Boolean = true,
        createdBy: TaskCreator = TaskCreator.USER,
        conversationId: String? = null,
    ): OfflineTaskEntity {
        val now = clock()
        val existing = id?.let { dao.getOfflineTask(it) }
        val nextRun = if (enabled) {
            ScheduleCalculator.computeNextRunAt(schedule, now) ?: 0L
        } else {
            0L
        }
        val entity = OfflineTaskEntity(
            id = existing?.id ?: id ?: UUID.randomUUID().toString(),
            title = title.trim(),
            toolName = toolName.trim(),
            argsJson = argsJson.ifBlank { "{}" },
            scheduleKind = schedule.kind.name,
            triggerAt = schedule.triggerAt,
            timeOfDayMinutes = schedule.timeOfDayMinutes,
            dayOfWeek = schedule.dayOfWeek,
            intervalMinutes = schedule.intervalMinutes,
            enabled = enabled && nextRun > 0L,
            createdBy = existing?.createdBy ?: createdBy.name,
            nextRunAt = nextRun,
            lastRunAt = existing?.lastRunAt,
            lastStatus = existing?.lastStatus ?: TaskStatus.PENDING.name,
            lastResult = existing?.lastResult,
            lastError = existing?.lastError,
            conversationId = existing?.conversationId ?: conversationId?.takeIf { it.isNotBlank() },
            createdAt = existing?.createdAt ?: now,
        )
        dao.upsertOfflineTask(entity)
        return entity
    }

    suspend fun setOfflineTaskEnabled(id: String, enabled: Boolean): OfflineTaskEntity? {
        val task = dao.getOfflineTask(id) ?: return null
        val now = clock()
        val nextRun = if (enabled) {
            ScheduleCalculator.computeNextRunAt(task.scheduleSpec(), now) ?: 0L
        } else {
            0L
        }
        val updated = task.copy(
            enabled = enabled && nextRun > 0L,
            nextRunAt = nextRun,
        )
        dao.updateOfflineTask(updated)
        return updated
    }

    suspend fun markOfflineTaskRunning(id: String): String {
        val now = clock()
        val runId = UUID.randomUUID().toString()
        val task = dao.getOfflineTask(id)
        if (task != null) {
            dao.updateOfflineTask(task.copy(lastStatus = TaskStatus.RUNNING.name, lastRunAt = now, lastError = null))
        }
        dao.insertRun(
            TaskRunEntity(
                id = runId,
                taskId = id,
                taskType = TaskType.OFFLINE.name,
                startedAt = now,
                status = TaskStatus.RUNNING.name,
            ),
        )
        return runId
    }

    suspend fun markOfflineTaskFinished(
        id: String,
        runId: String,
        success: Boolean,
        result: String? = null,
        error: String? = null,
    ): OfflineTaskEntity? {
        val now = clock()
        val task = dao.getOfflineTask(id) ?: return null
        val spec = task.scheduleSpec()
        val nextRun = if (task.enabled) ScheduleCalculator.computeNextRunAt(spec, now) else null
        val stillEnabled = task.enabled && nextRun != null
        val updated = task.copy(
            enabled = stillEnabled,
            nextRunAt = nextRun ?: 0L,
            lastRunAt = now,
            lastStatus = if (success) TaskStatus.SUCCESS.name else TaskStatus.FAILED.name,
            lastResult = if (success) result else task.lastResult,
            lastError = if (success) null else error,
        )
        dao.updateOfflineTask(updated)
        dao.insertRun(
            TaskRunEntity(
                id = runId,
                taskId = id,
                taskType = TaskType.OFFLINE.name,
                startedAt = task.lastRunAt ?: now,
                finishedAt = now,
                status = updated.lastStatus,
                output = result,
                error = error,
            ),
        )
        return updated
    }

    suspend fun deleteOfflineTask(id: String) {
        dao.deleteRunsForTask(id)
        dao.deleteOfflineTask(id)
    }

    suspend fun updateScheduledNextRun(id: String, nextRunAt: Long, enabled: Boolean) {
        val task = dao.getScheduledTask(id) ?: return
        dao.updateScheduledTask(task.copy(nextRunAt = nextRunAt, enabled = enabled))
    }

    suspend fun updateOfflineNextRun(id: String, nextRunAt: Long, enabled: Boolean) {
        val task = dao.getOfflineTask(id) ?: return
        dao.updateOfflineTask(task.copy(nextRunAt = nextRunAt, enabled = enabled))
    }

    fun observeRuns(taskId: String, limit: Int = 20): Flow<List<TaskRunEntity>> =
        dao.observeRunsForTask(taskId, limit)

    // --- Device items ("On this device") ---
    fun observeActiveDeviceItems(): Flow<List<DeviceItemEntity>> = dao.observeActiveDeviceItems()
    suspend fun getActiveDeviceItems(): List<DeviceItemEntity> = dao.getActiveDeviceItems()
    fun observeDeviceItemsByConversation(conversationId: String): Flow<List<DeviceItemEntity>> =
        dao.observeDeviceItemsByConversation(conversationId)
    suspend fun getDeviceItemsByConversation(conversationId: String): List<DeviceItemEntity> =
        dao.getDeviceItemsByConversation(conversationId)

    suspend fun recordDeviceItem(
        kind: DeviceItemKind,
        title: String,
        timeMs: Long? = null,
        externalId: String? = null,
        conversationId: String? = null,
    ): DeviceItemEntity {
        val item = DeviceItemEntity(
            id = UUID.randomUUID().toString(),
            kind = kind.name,
            title = title.trim().ifBlank { kind.name.lowercase().replace('_', ' ') },
            timeMs = timeMs,
            externalId = externalId?.takeIf { it.isNotBlank() },
            conversationId = conversationId?.takeIf { it.isNotBlank() },
            status = DeviceItemStatus.ACTIVE.name,
            createdAt = clock(),
        )
        dao.upsertDeviceItem(item)
        return item
    }

    suspend fun markDeviceItemStatus(id: String, status: DeviceItemStatus) {
        dao.updateDeviceItemStatus(id, status.name)
    }

    suspend fun markDeviceItemStatusByExternal(
        kind: DeviceItemKind,
        externalId: String,
        status: DeviceItemStatus,
    ) {
        if (externalId.isBlank()) return
        dao.updateDeviceItemStatusByExternal(kind.name, externalId, status.name)
    }

    suspend fun expirePastDeviceItems(nowMs: Long = clock()) {
        dao.markExpiredDeviceItemsDone(nowMs)
    }
}
