package com.dristi.app.platform.scheduler

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.dristi.app.core.log.Log
import com.dristi.app.data.scheduler.OfflineTaskEntity
import com.dristi.app.data.scheduler.ScheduledTaskEntity
import com.dristi.app.data.scheduler.TaskRepository
import com.dristi.app.domain.scheduler.ScheduleCalculator
import com.dristi.app.domain.scheduler.TaskType
import java.util.concurrent.TimeUnit

class TaskScheduler(
    private val context: Context,
    private val taskRepository: TaskRepository,
) {
    private val workManager: WorkManager
        get() = WorkManager.getInstance(context.applicationContext)

    fun scheduleAiTask(task: ScheduledTaskEntity, delayOverrideMs: Long? = null) {
        if (!task.enabled || task.nextRunAt <= 0L) {
            cancelAiTask(task.id)
            return
        }
        val delayMs = (delayOverrideMs ?: (task.nextRunAt - System.currentTimeMillis())).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<TaskExecutionWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(
                workDataOf(
                    TaskExecutionWorker.KEY_TASK_ID to task.id,
                    TaskExecutionWorker.KEY_TASK_TYPE to TaskType.AI.name,
                ),
            )
            .addTag(aiWorkName(task.id))
            .build()

        workManager.enqueueUniqueWork(
            aiWorkName(task.id),
            ExistingWorkPolicy.REPLACE,
            request,
        )
        Log.d(TAG, "Scheduled AI task ${task.id} in ${delayMs / 1000}s")
    }

    fun runAiTaskNow(taskId: String) {
        val request = OneTimeWorkRequestBuilder<TaskExecutionWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setInputData(
                workDataOf(
                    TaskExecutionWorker.KEY_TASK_ID to taskId,
                    TaskExecutionWorker.KEY_TASK_TYPE to TaskType.AI.name,
                    TaskExecutionWorker.KEY_MANUAL_RUN to true,
                ),
            )
            .addTag(aiWorkName(taskId))
            .build()

        workManager.enqueueUniqueWork(
            aiWorkName(taskId),
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    fun cancelAiTask(taskId: String) {
        workManager.cancelUniqueWork(aiWorkName(taskId))
    }

    fun scheduleOfflineTask(task: OfflineTaskEntity, delayOverrideMs: Long? = null) {
        if (!task.enabled || task.nextRunAt <= 0L) {
            cancelOfflineTask(task.id)
            return
        }
        val delayMs = (delayOverrideMs ?: (task.nextRunAt - System.currentTimeMillis())).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<TaskExecutionWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            // Offline tasks require NO network constraint!
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(
                workDataOf(
                    TaskExecutionWorker.KEY_TASK_ID to task.id,
                    TaskExecutionWorker.KEY_TASK_TYPE to TaskType.OFFLINE.name,
                ),
            )
            .addTag(offlineWorkName(task.id))
            .build()

        workManager.enqueueUniqueWork(
            offlineWorkName(task.id),
            ExistingWorkPolicy.REPLACE,
            request,
        )
        Log.d(TAG, "Scheduled OFFLINE task ${task.id} in ${delayMs / 1000}s")
    }

    fun runOfflineTaskNow(taskId: String) {
        val request = OneTimeWorkRequestBuilder<TaskExecutionWorker>()
            .setInputData(
                workDataOf(
                    TaskExecutionWorker.KEY_TASK_ID to taskId,
                    TaskExecutionWorker.KEY_TASK_TYPE to TaskType.OFFLINE.name,
                    TaskExecutionWorker.KEY_MANUAL_RUN to true,
                ),
            )
            .addTag(offlineWorkName(taskId))
            .build()

        workManager.enqueueUniqueWork(
            offlineWorkName(taskId),
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    fun cancelOfflineTask(taskId: String) {
        workManager.cancelUniqueWork(offlineWorkName(taskId))
    }

    /**
     * Called on app startup and after `BOOT_COMPLETED`.
     * Missed runs overdue by < 24 hours are caught up once immediately.
     */
    suspend fun rescheduleAllEnabled(nowMs: Long = System.currentTimeMillis()) {
        val aiTasks = taskRepository.getEnabledScheduledTasks()
        for (task in aiTasks) {
            val decision = ScheduleCalculator.resolveAfterBoot(
                spec = task.scheduleSpec(),
                storedNextRunAt = task.nextRunAt,
                nowMs = nowMs,
            )
            if (decision.nextRunAt == null) {
                taskRepository.updateScheduledNextRun(task.id, nextRunAt = 0L, enabled = false)
                cancelAiTask(task.id)
            } else {
                taskRepository.updateScheduledNextRun(task.id, nextRunAt = decision.nextRunAt, enabled = true)
                val updated = task.copy(nextRunAt = decision.nextRunAt, enabled = true)
                scheduleAiTask(updated, delayOverrideMs = if (decision.runImmediately) 0L else null)
            }
        }

        val offlineTasks = taskRepository.getEnabledOfflineTasks()
        for (task in offlineTasks) {
            val decision = ScheduleCalculator.resolveAfterBoot(
                spec = task.scheduleSpec(),
                storedNextRunAt = task.nextRunAt,
                nowMs = nowMs,
            )
            if (decision.nextRunAt == null) {
                taskRepository.updateOfflineNextRun(task.id, nextRunAt = 0L, enabled = false)
                cancelOfflineTask(task.id)
            } else {
                taskRepository.updateOfflineNextRun(task.id, nextRunAt = decision.nextRunAt, enabled = true)
                val updated = task.copy(nextRunAt = decision.nextRunAt, enabled = true)
                scheduleOfflineTask(updated, delayOverrideMs = if (decision.runImmediately) 0L else null)
            }
        }
    }

    companion object {
        private const val TAG = "TaskScheduler"

        fun aiWorkName(taskId: String): String = "task-$taskId"
        fun offlineWorkName(taskId: String): String = "offline-$taskId"
    }
}
