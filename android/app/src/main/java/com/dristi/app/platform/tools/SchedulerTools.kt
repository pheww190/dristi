package com.dristi.app.platform.tools

import com.dristi.app.core.error.AppError
import com.dristi.app.data.scheduler.TaskRepository
import com.dristi.app.domain.scheduler.OfflineToolAllowlist
import com.dristi.app.domain.scheduler.ScheduleCalculator
import com.dristi.app.domain.scheduler.ScheduleKind
import com.dristi.app.domain.scheduler.ScheduleSpec
import com.dristi.app.domain.scheduler.TaskCreator
import com.dristi.app.domain.tools.ConfirmationCoordinator
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolRegistry
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.currentConversationId
import com.dristi.app.domain.tools.schema.JsonSchema
import com.dristi.app.platform.scheduler.TaskScheduler
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

private fun parseScheduleFromArgs(args: JsonObject): Result<ScheduleSpec> {
    val kindRaw = (args["schedule_kind"] as? JsonPrimitive)?.contentOrNull?.uppercase()
        ?: return Result.failure(IllegalArgumentException("Missing required 'schedule_kind'"))
    val kind = runCatching { ScheduleKind.valueOf(kindRaw) }.getOrNull()
        ?: return Result.failure(IllegalArgumentException("schedule_kind must be ONCE, DAILY, WEEKLY, or INTERVAL"))
    val triggerAtStr = (args["trigger_at_iso"] as? JsonPrimitive)?.contentOrNull
    val triggerAt = (args["trigger_at_ms"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
        ?: triggerAtStr?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
    val timeOfDay = (args["time_of_day_minutes"] as? JsonPrimitive)?.intOrNull
        ?: (args["time_of_day"] as? JsonPrimitive)?.contentOrNull?.let { parseTimeHhMm(it) }
    val dayOfWeek = (args["day_of_week"] as? JsonPrimitive)?.intOrNull
    val interval = (args["interval_minutes"] as? JsonPrimitive)?.intOrNull

    val spec = ScheduleSpec(
        kind = kind,
        triggerAt = triggerAt,
        timeOfDayMinutes = timeOfDay,
        dayOfWeek = dayOfWeek,
        intervalMinutes = interval,
    )
    val error = ScheduleCalculator.validate(spec)
    if (error != null) return Result.failure(IllegalArgumentException(error))
    return Result.success(spec)
}

private fun parseTimeHhMm(value: String): Int? {
    val parts = value.trim().split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    return h * 60 + m
}

private fun scheduleSchemaProperties(): Map<String, JsonObject> = mapOf(
    "schedule_kind" to JsonSchema.enumStringProp("Schedule frequency", listOf("ONCE", "DAILY", "WEEKLY", "INTERVAL")),
    "time_of_day" to JsonSchema.stringProp("Local time HH:mm (24-hour) for DAILY or WEEKLY"),
    "day_of_week" to JsonSchema.intProp("Day of week 1 (Mon) .. 7 (Sun) for WEEKLY", minimum = 1, maximum = 7),
    "interval_minutes" to JsonSchema.intProp("Repeat interval in minutes (min 15) for INTERVAL", minimum = 15),
    "trigger_at_iso" to JsonSchema.stringProp("ISO-8601 UTC timestamp for ONCE, e.g. 2026-12-27T07:00:00Z"),
)

class CreateScheduledTaskTool(
    private val taskRepository: TaskRepository,
    private val taskScheduler: TaskScheduler,
    private val confirmationCoordinator: ConfirmationCoordinator,
) : Tool {
    override val name = "create_scheduled_task"
    override val description = "Create an AI scheduled task that runs automatically with Dristi's LLM and tools."
    override val permissionId = ToolPermissions.SCHEDULER_MANAGE
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "title" to JsonSchema.stringProp("Short title for the task"),
            "instruction" to JsonSchema.stringProp("Prompt instruction to run when the task fires"),
        ) + scheduleSchemaProperties(),
        required = listOf("title", "instruction", "schedule_kind"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val title = (args["title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val instruction = (args["instruction"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (title.isEmpty() || instruction.isEmpty()) {
            return ToolResult.Failure(AppError.InvalidArguments(name, "title and instruction are required"))
        }
        val spec = parseScheduleFromArgs(args).getOrElse {
            return ToolResult.Failure(AppError.InvalidArguments(name, it.message ?: "Invalid schedule"))
        }
        val summary = ScheduleCalculator.formatSummary(spec)
        val approved = confirmationCoordinator.requestConfirmation(
            title = "Create scheduled task?",
            message = "\"$title\"\nSchedule: $summary\n\nInstruction: $instruction",
            confirmLabel = "Create task",
        )
        if (!approved) {
            return ToolResult.Failure(AppError.Cancelled)
        }
        val saved = taskRepository.saveScheduledTask(
            title = title,
            instruction = instruction,
            schedule = spec,
            enabled = true,
            createdBy = TaskCreator.AI,
            conversationId = currentConversationId(),
        )
        taskScheduler.scheduleAiTask(saved)
        return ToolResult.Success("Scheduled AI task '${saved.title}' (${saved.id}) — $summary")
    }
}

class ListScheduledTasksTool(
    private val taskRepository: TaskRepository,
) : Tool {
    override val name = "list_scheduled_tasks"
    override val description = "List all AI scheduled tasks with their IDs, schedules, status, and enabled state."
    override val permissionId = ToolPermissions.SCHEDULER_MANAGE
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = false
    override val params: JsonObject = JsonSchema.objectSchema(emptyMap())

    override suspend fun execute(args: JsonObject): ToolResult {
        val tasks = taskRepository.getAllScheduledTasks()
        if (tasks.isEmpty()) return ToolResult.Success("No scheduled AI tasks.")
        val text = tasks.joinToString("\n") { t ->
            val summary = ScheduleCalculator.formatSummary(t.scheduleSpec())
            "- ${t.title} (id=${t.id}, enabled=${t.enabled}, $summary, status=${t.lastStatus})"
        }
        return ToolResult.Success(text)
    }
}

class DeleteScheduledTaskTool(
    private val taskRepository: TaskRepository,
    private val taskScheduler: TaskScheduler,
) : Tool {
    override val name = "delete_scheduled_task"
    override val description = "Delete an AI scheduled task by its ID."
    override val permissionId = ToolPermissions.SCHEDULER_MANAGE
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf("id" to JsonSchema.stringProp("Task ID to delete")),
        required = listOf("id"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val id = (args["id"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (id.isEmpty()) return ToolResult.Failure(AppError.InvalidArguments(name, "id is required"))
        taskScheduler.cancelAiTask(id)
        taskRepository.deleteScheduledTask(id)
        return ToolResult.Success("Deleted scheduled task $id")
    }
}

class RunScheduledTaskNowTool(
    private val taskRepository: TaskRepository,
    private val taskScheduler: TaskScheduler,
) : Tool {
    override val name = "run_scheduled_task_now"
    override val description = "Trigger an existing AI scheduled task immediately."
    override val permissionId = ToolPermissions.SCHEDULER_MANAGE
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf("id" to JsonSchema.stringProp("Task ID to run now")),
        required = listOf("id"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val id = (args["id"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val task = taskRepository.getScheduledTask(id)
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Task '$id' not found"))
        taskScheduler.runAiTaskNow(task.id)
        return ToolResult.Success("Triggered '${task.title}' to run now.")
    }
}

class CreateOfflineTaskTool(
    private val taskRepository: TaskRepository,
    private val taskScheduler: TaskScheduler,
    private val toolRegistryProvider: () -> ToolRegistry,
    private val confirmationCoordinator: ConfirmationCoordinator,
) : Tool {
    override val name = "create_offline_task"
    override val description = "Create an offline scheduled device action (runs a local tool with no network or LLM)."
    override val permissionId = ToolPermissions.SCHEDULER_OFFLINE
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "title" to JsonSchema.stringProp("Short title for the offline task"),
            "tool_name" to JsonSchema.stringProp("Offline-capable device tool name (e.g. set_dnd, set_volume, set_alarm)"),
            "args_json" to JsonSchema.stringProp("JSON object string of arguments for the tool"),
        ) + scheduleSchemaProperties(),
        required = listOf("title", "tool_name", "args_json", "schedule_kind"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val title = (args["title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val toolName = (args["tool_name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val argsJsonStr = (args["args_json"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty().ifEmpty { "{}" }
        if (title.isEmpty() || toolName.isEmpty()) {
            return ToolResult.Failure(AppError.InvalidArguments(name, "title and tool_name are required"))
        }
        if (!OfflineToolAllowlist.isAllowed(toolName)) {
            return ToolResult.Failure(
                AppError.InvalidArguments(name, "Tool '$toolName' is not in the offline-capable allowlist"),
            )
        }
        val registry = toolRegistryProvider()
        val targetTool = registry.find(toolName)
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Unknown tool '$toolName'"))
        val parsedArgs = runCatching { Json.parseToJsonElement(argsJsonStr).jsonObject }.getOrElse {
            return ToolResult.Failure(AppError.InvalidArguments(name, "args_json must be a valid JSON object"))
        }
        val validationError = registry.validateArguments(targetTool, parsedArgs)
        if (validationError != null) {
            return ToolResult.Failure(validationError)
        }
        val spec = parseScheduleFromArgs(args).getOrElse {
            return ToolResult.Failure(AppError.InvalidArguments(name, it.message ?: "Invalid schedule"))
        }
        val summary = ScheduleCalculator.formatSummary(spec)
        val approved = confirmationCoordinator.requestConfirmation(
            title = "Create offline task?",
            message = "\"$title\"\nAction: $toolName($argsJsonStr)\nSchedule: $summary",
            confirmLabel = "Create task",
        )
        if (!approved) {
            return ToolResult.Failure(AppError.Cancelled)
        }
        val saved = taskRepository.saveOfflineTask(
            title = title,
            toolName = toolName,
            argsJson = parsedArgs.toString(),
            schedule = spec,
            enabled = true,
            createdBy = TaskCreator.AI,
            conversationId = currentConversationId(),
        )
        taskScheduler.scheduleOfflineTask(saved)
        return ToolResult.Success("Scheduled offline task '${saved.title}' (${saved.id}) — $toolName, $summary")
    }
}

class ListOfflineTasksTool(
    private val taskRepository: TaskRepository,
) : Tool {
    override val name = "list_offline_tasks"
    override val description = "List all offline scheduled device tasks."
    override val permissionId = ToolPermissions.SCHEDULER_OFFLINE
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = false
    override val params: JsonObject = JsonSchema.objectSchema(emptyMap())

    override suspend fun execute(args: JsonObject): ToolResult {
        val tasks = taskRepository.getAllOfflineTasks()
        if (tasks.isEmpty()) return ToolResult.Success("No offline scheduled tasks.")
        val text = tasks.joinToString("\n") { t ->
            val summary = ScheduleCalculator.formatSummary(t.scheduleSpec())
            "- ${t.title} [OFFLINE] (id=${t.id}, tool=${t.toolName}, enabled=${t.enabled}, $summary, status=${t.lastStatus})"
        }
        return ToolResult.Success(text)
    }
}

class DeleteOfflineTaskTool(
    private val taskRepository: TaskRepository,
    private val taskScheduler: TaskScheduler,
) : Tool {
    override val name = "delete_offline_task"
    override val description = "Delete an offline scheduled task by its ID."
    override val permissionId = ToolPermissions.SCHEDULER_OFFLINE
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf("id" to JsonSchema.stringProp("Offline task ID to delete")),
        required = listOf("id"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val id = (args["id"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (id.isEmpty()) return ToolResult.Failure(AppError.InvalidArguments(name, "id is required"))
        taskScheduler.cancelOfflineTask(id)
        taskRepository.deleteOfflineTask(id)
        return ToolResult.Success("Deleted offline task $id")
    }
}

class RunOfflineTaskNowTool(
    private val taskRepository: TaskRepository,
    private val taskScheduler: TaskScheduler,
) : Tool {
    override val name = "run_offline_task_now"
    override val description = "Trigger an existing offline scheduled task immediately."
    override val permissionId = ToolPermissions.SCHEDULER_OFFLINE
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf("id" to JsonSchema.stringProp("Offline task ID to run now")),
        required = listOf("id"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val id = (args["id"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val task = taskRepository.getOfflineTask(id)
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Offline task '$id' not found"))
        taskScheduler.runOfflineTaskNow(task.id)
        return ToolResult.Success("Triggered offline task '${task.title}' to run now.")
    }
}
