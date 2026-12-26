package com.dristi.app.platform.scheduler

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dristi.app.DristiApp
import com.dristi.app.MainActivity
import com.dristi.app.R
import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.toUserMessage
import com.dristi.app.core.log.Log
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.chat.MessageStatus
import com.dristi.app.data.chat.Role
import com.dristi.app.data.chat.ToolCallRecord
import com.dristi.app.data.chat.ToolTraceJson
import com.dristi.app.domain.chat.ChatEvent
import com.dristi.app.domain.scheduler.OfflineToolAllowlist
import com.dristi.app.domain.scheduler.TaskType
import com.dristi.app.domain.tools.ActiveConversationElement
import com.dristi.app.domain.tools.ToolOrigin
import com.dristi.app.domain.tools.ToolResult
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Unified WorkManager worker for both AI scheduled tasks and Offline device tasks.
 *
 * All tool invocations inside this worker run with [ToolOrigin.AGENT], so user-controlled
 * tool-permission gates are strictly enforced.
 */
class TaskExecutionWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val taskId = inputData.getString(KEY_TASK_ID) ?: return Result.failure()
        val taskType = inputData.getString(KEY_TASK_TYPE)
            ?.let { raw -> runCatching { TaskType.valueOf(raw) }.getOrNull() }
            ?: return Result.failure()
        val manualRun = inputData.getBoolean(KEY_MANUAL_RUN, false)

        val container = (applicationContext as DristiApp).container
        return when (taskType) {
            TaskType.AI -> runAiTask(container, taskId, manualRun)
            TaskType.OFFLINE -> runOfflineTask(container, taskId, manualRun)
        }
    }

    private suspend fun runAiTask(
        container: com.dristi.app.di.AppContainer,
        taskId: String,
        manualRun: Boolean,
    ): Result {
        val task = container.taskRepository.getScheduledTask(taskId) ?: return Result.success()
        if (!task.enabled && !manualRun) return Result.success()

        val runId = container.taskRepository.markScheduledTaskRunning(taskId)
        val prompt = listOf(
            ChatMessage(
                id = UUID.randomUUID().toString(),
                role = Role.USER,
                text = task.instruction,
                timestamp = System.currentTimeMillis(),
                status = MessageStatus.COMPLETE,
            ),
        )

        var replyText: String? = null
        var replyReasoning: String? = null
        var replyToolCalls: List<ToolCallRecord> = emptyList()
        var failureError: AppError? = null

        val completedInTime = withTimeoutOrNull(MAX_AI_RUNTIME_MS) {
            withContext(ActiveConversationElement(task.conversationId)) {
                container.agentChatService.send(prompt).collect { event ->
                when (event) {
                    is ChatEvent.Thinking -> {
                        replyReasoning = (replyReasoning.orEmpty() + event.text).takeIf { it.isNotBlank() }
                    }
                    is ChatEvent.ToolCallCompleted -> {
                        replyToolCalls = replyToolCalls + event.record
                    }
                    is ChatEvent.Completed -> {
                        replyText = event.text
                        if (!event.reasoning.isNullOrBlank()) replyReasoning = event.reasoning
                        if (event.toolCalls.isNotEmpty()) replyToolCalls = event.toolCalls
                    }
                    is ChatEvent.Failed -> {
                        failureError = event.error
                        if (!event.reasoning.isNullOrBlank()) replyReasoning = event.reasoning
                        if (event.toolCalls.isNotEmpty()) replyToolCalls = event.toolCalls
                    }
                    else -> Unit
                    }
                }
            }
            true
        } ?: false

        val traceJson = ToolTraceJson.encode(replyToolCalls).takeIf { replyToolCalls.isNotEmpty() }

        if (!completedInTime) {
            val errMsg = "Task timed out after 2 minutes"
            val updated = container.taskRepository.markScheduledTaskFinished(
                id = taskId,
                runId = runId,
                success = false,
                error = errMsg,
                reasoning = replyReasoning,
                toolTraceJson = traceJson,
            )
            if (updated != null && updated.enabled && !manualRun) {
                container.taskScheduler.scheduleAiTask(updated)
            }
            return Result.failure()
        }

        val err = failureError
        if (err != null) {
            val errMsg = err.toUserMessage(applicationContext)
            val updated = container.taskRepository.markScheduledTaskFinished(
                id = taskId,
                runId = runId,
                success = false,
                error = errMsg,
                reasoning = replyReasoning,
                toolTraceJson = traceJson,
            )
            if (err is AppError.NetworkUnavailable && runAttemptCount < MAX_RETRIES) {
                return Result.retry()
            }
            if (updated != null && updated.enabled && !manualRun) {
                container.taskScheduler.scheduleAiTask(updated)
            }
            postTaskNotification(task.id, TaskType.AI, task.title, "Failed: $errMsg")
            return Result.failure()
        }

        val finalOutput = replyText?.trim().orEmpty().ifEmpty { "(Empty reply)" }
        val updated = container.taskRepository.markScheduledTaskFinished(
            id = taskId,
            runId = runId,
            success = true,
            result = finalOutput,
            reasoning = replyReasoning,
            toolTraceJson = traceJson,
        )
        if (updated != null && updated.enabled && !manualRun) {
            container.taskScheduler.scheduleAiTask(updated)
        }
        postTaskNotification(task.id, TaskType.AI, task.title, finalOutput.take(180))
        return Result.success()
    }

    private suspend fun runOfflineTask(
        container: com.dristi.app.di.AppContainer,
        taskId: String,
        manualRun: Boolean,
    ): Result {
        val task = container.taskRepository.getOfflineTask(taskId) ?: return Result.success()
        if (!task.enabled && !manualRun) return Result.success()

        val runId = container.taskRepository.markOfflineTaskRunning(taskId)

        if (!OfflineToolAllowlist.isAllowed(task.toolName)) {
            val errMsg = "Tool '${task.toolName}' is not offline-capable"
            val updated = container.taskRepository.markOfflineTaskFinished(
                id = taskId,
                runId = runId,
                success = false,
                error = errMsg,
            )
            if (updated != null && updated.enabled && !manualRun) {
                container.taskScheduler.scheduleOfflineTask(updated)
            }
            return Result.failure()
        }

        val args = runCatching {
            Json.parseToJsonElement(task.argsJson.ifBlank { "{}" }).jsonObject
        }.getOrElse { JsonObject(emptyMap()) }

        // Always enforce AGENT permission gate for offline scheduled actions.
        val result = withContext(ActiveConversationElement(task.conversationId)) {
            container.toolRegistry.execute(
                name = task.toolName,
                args = args,
                origin = ToolOrigin.AGENT,
            )
        }

        return when (result) {
            is ToolResult.Success -> {
                val updated = container.taskRepository.markOfflineTaskFinished(
                    id = taskId,
                    runId = runId,
                    success = true,
                    result = result.text,
                )
                if (updated != null && updated.enabled && !manualRun) {
                    container.taskScheduler.scheduleOfflineTask(updated)
                }
                postTaskNotification(task.id, TaskType.OFFLINE, task.title, result.text.take(180))
                Result.success()
            }
            is ToolResult.Failure -> {
                val errMsg = result.error.toUserMessage(applicationContext)
                val updated = container.taskRepository.markOfflineTaskFinished(
                    id = taskId,
                    runId = runId,
                    success = false,
                    error = errMsg,
                )
                if (updated != null && updated.enabled && !manualRun) {
                    container.taskScheduler.scheduleOfflineTask(updated)
                }
                postTaskNotification(task.id, TaskType.OFFLINE, task.title, "Failed: $errMsg")
                Result.failure()
            }
        }
    }

    private fun postTaskNotification(
        taskId: String,
        taskType: TaskType,
        title: String,
        summary: String,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                Log.d(TAG, "Skipping task notification (POST_NOTIFICATIONS not granted)")
                return
            }
        }

        val manager = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            applicationContext.getString(R.string.scheduled_notification_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = applicationContext.getString(R.string.scheduled_notification_channel_desc)
        }
        manager.createNotificationChannel(channel)

        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_TASK_ID, taskId)
            putExtra(EXTRA_TASK_TYPE, taskType.name)
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            taskId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_schedule)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching { manager.notify(taskId.hashCode(), notification) }
    }

    companion object {
        private const val TAG = "TaskExecutionWorker"
        const val KEY_TASK_ID = "task_id"
        const val KEY_TASK_TYPE = "task_type"
        const val KEY_MANUAL_RUN = "manual_run"
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_TASK_TYPE = "extra_task_type"
        const val CHANNEL_ID = "dristi_scheduled_tasks"
        private const val MAX_AI_RUNTIME_MS = 120_000L
        private const val MAX_RETRIES = 3
    }
}
