package com.dristi.app.domain.tools

import com.dristi.app.core.error.AppError
import com.dristi.app.domain.routing.DeviceDomain
import com.dristi.app.domain.routing.RouteDecision
import com.dristi.app.domain.routing.RouteIntent
import com.dristi.app.domain.routing.TurnPlan
import com.dristi.app.domain.tools.schema.JsonSchema
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Origin of a tool call used to decide whether the user-managed tool permission gate applies.
 * - [INTERACTIVE]: the user is actively present in Chat or Lively; tool-permission toggles are bypassed
 *   (Android OS runtime/special-access checks still apply inside each tool).
 * - [AGENT]: scheduled, background, triggered, or external/MCP calls; gated by [ToolPermissionGate].
 */
enum class ToolOrigin {
    INTERACTIVE,
    AGENT,
}

class ToolRegistry(
    private val tools: List<Tool>,
    private val permissionGate: ToolPermissionGate,
) {
    private val byName: Map<String, Tool> = tools.associateBy { it.name }

    fun all(): List<Tool> = tools

    fun find(name: String): Tool? = byName[name]

    fun schemas(): List<JsonObject> = tools.map { tool ->
        JsonSchema.functionToolSchema(
            name = tool.name,
            description = tool.description,
            parameters = tool.params,
        )
    }

    /**
     * Filters tool schemas using a Prism [RouteDecision].
     * - When [RouteDecision.usedFallback] is `true`, returns all schemas (safe default).
     * - When [alwaysIncludeVoiceTools] is `true` (Lively), Phase E voice control tools are always attached.
     */
    fun schemasForDecision(
        decision: RouteDecision,
        alwaysIncludeVoiceTools: Boolean = false,
        extraToolNames: Set<String> = emptySet(),
    ): List<JsonObject> {
        if (decision.usedFallback) return schemas()

        val allowed = buildSet<String> {
            when (decision.intent) {
                RouteIntent.CHAT -> addAll(CORE_TOOL_NAMES)
                RouteIntent.DEVICE_ACTION -> when (decision.deviceDomain) {
                    DeviceDomain.CLOCK -> addAll(CLOCK_TOOL_NAMES)
                    DeviceDomain.NOTES -> addAll(NOTES_TOOL_NAMES)
                    DeviceDomain.CALENDAR -> addAll(CALENDAR_TOOL_NAMES)
                    DeviceDomain.SYSTEM -> addAll(SYSTEM_TOOL_NAMES)
                    DeviceDomain.NOTIFICATIONS -> addAll(NOTIFICATION_TOOL_NAMES)
                    DeviceDomain.COMMS -> addAll(COMMS_TOOL_NAMES)
                    DeviceDomain.ALL -> {
                        addAll(CLOCK_TOOL_NAMES)
                        addAll(NOTES_TOOL_NAMES)
                        addAll(CALENDAR_TOOL_NAMES)
                        addAll(SYSTEM_TOOL_NAMES)
                        addAll(NOTIFICATION_TOOL_NAMES)
                        addAll(COMMS_TOOL_NAMES)
                    }
                }
                RouteIntent.SCHEDULE -> {
                    addAll(SCHEDULER_TOOL_NAMES)
                    addAll(CLOCK_TOOL_NAMES)
                    addAll(CALENDAR_TOOL_NAMES)
                    add("chat_internals")
                }
                RouteIntent.DOCUMENT -> {
                    addAll(DOCUMENT_TOOL_NAMES)
                    add("chat_internals")
                }
                RouteIntent.TRANSLATE -> {
                    addAll(TRANSLATE_TOOL_NAMES)
                    add("list_documents")
                    add("get_document")
                }
                RouteIntent.RESEARCH -> {
                    addAll(RESEARCH_TOOL_NAMES)
                    addAll(NOTES_TOOL_NAMES)
                    add("list_documents")
                    add("get_document")
                }
                RouteIntent.CALL -> {
                    addAll(CALL_TOOL_NAMES)
                    add("search_contacts")
                    add("read_call_log")
                    add("list_reminders")
                    add("create_scheduled_task")
                    add("get_device_time")
                }
                RouteIntent.LANGUAGE_SWITCH -> {
                    addAll(VOICE_TOOL_NAMES)
                    addAll(CORE_TOOL_NAMES)
                }
                RouteIntent.VISION -> {
                    addAll(VISION_TOOL_NAMES)
                    addAll(TRANSLATE_TOOL_NAMES)
                    addAll(CORE_TOOL_NAMES)
                }
                RouteIntent.AUDIO -> {
                    addAll(AUDIO_TOOL_NAMES)
                    addAll(CORE_TOOL_NAMES)
                }
            }
            if (alwaysIncludeVoiceTools) {
                addAll(VOICE_TOOL_NAMES)
                addAll(AUDIO_TOOL_NAMES)
            }
            addAll(extraToolNames)
        }

        if (allowed.isEmpty()) return emptyList()
        return tools
            .filter { it.name in allowed }
            .map { tool ->
                JsonSchema.functionToolSchema(
                    name = tool.name,
                    description = tool.description,
                    parameters = tool.params,
                )
            }
    }

    fun schemasForPlan(
        plan: TurnPlan,
        alwaysIncludeVoiceTools: Boolean = true,
        visualSourceAvailable: Boolean = true,
    ): List<JsonObject> {
        val allowedNames = allowedToolNamesForPlan(
            plan = plan,
            alwaysIncludeVoiceTools = alwaysIncludeVoiceTools,
            visualSourceAvailable = visualSourceAvailable,
        )
        if (allowedNames.isEmpty()) return emptyList()
        return tools
            .filter { it.name in allowedNames }
            .map { tool ->
                JsonSchema.functionToolSchema(
                    name = tool.name,
                    description = tool.description,
                    parameters = tool.params,
                )
            }
    }

    /**
     * Single source of truth for the exact tool names attached for a [TurnPlan].
     * Used for both tool schemas and the dynamic voice system prompt so the model is
     * never told about tools that aren't actually attached this turn.
     */
    fun allowedToolNamesForPlan(
        plan: TurnPlan,
        alwaysIncludeVoiceTools: Boolean = true,
        visualSourceAvailable: Boolean = true,
    ): Set<String> {
        val base = if (plan.decision.usedFallback) {
            byName.keys
        } else {
            schemasForDecision(
                decision = plan.decision,
                alwaysIncludeVoiceTools = alwaysIncludeVoiceTools,
                extraToolNames = plan.extraToolNames,
            ).mapNotNull { schema ->
                (schema["function"] as? JsonObject)?.get("name")
                    ?.let { (it as? JsonPrimitive)?.contentOrNull }
            }.toSet()
        }
        return if (visualSourceAvailable) base else (base - VISION_TOOL_NAMES)
    }

    companion object {
        val CORE_TOOL_NAMES: Set<String> = setOf(
            "get_device_time",
            "chat_internals",
        )

        val VISION_TOOL_NAMES: Set<String> = setOf(
            "see",
            "read_text",
        )

        val AUDIO_TOOL_NAMES: Set<String> = setOf(
            "speak",
            "transcribe",
        )

        val VOICE_TOOL_NAMES: Set<String> = setOf(
            "set_voice_language",
            "get_voice_state",
            "list_voice_models",
            "set_voice_model",
            "set_voice_speaker",
        )

        val CLOCK_TOOL_NAMES: Set<String> = setOf(
            "get_device_time",
            "set_alarm",
            "show_alarms",
            "dismiss_alarm",
            "snooze_alarm",
            "set_timer",
            "show_timers",
            "dismiss_timer",
            "get_next_alarm",
            "create_reminder",
            "list_reminders",
            "snooze_reminder",
            "complete_reminder",
            "delete_reminder",
        )

        val NOTES_TOOL_NAMES: Set<String> = setOf(
            "create_note",
            "list_notes",
            "get_note",
            "update_note",
            "delete_note",
            "set_note_reminder",
            "clear_note_reminder",
        )

        val CALENDAR_TOOL_NAMES: Set<String> = setOf(
            "list_events",
            "search_events",
            "create_event",
            "update_event",
            "delete_event",
            "get_device_time",
        )

        val SYSTEM_TOOL_NAMES: Set<String> = setOf(
            "set_dnd",
            "set_volume",
            "set_flashlight",
            "set_ringer_mode",
            "set_brightness",
            "set_screen_timeout",
            "set_auto_rotate",
            "open_settings",
            "open_settings_panel",
            "get_device_status",
        )

        val NOTIFICATION_TOOL_NAMES: Set<String> = setOf(
            "send_notification",
            "list_notifications",
            "dismiss_notification",
        )

        val COMMS_TOOL_NAMES: Set<String> = setOf(
            "search_contacts",
            "read_call_log",
            "read_sms",
            "send_sms",
        )

        val SCHEDULER_TOOL_NAMES: Set<String> = setOf(
            "create_scheduled_task",
            "list_scheduled_tasks",
            "delete_scheduled_task",
            "run_scheduled_task_now",
            "create_offline_task",
            "list_offline_tasks",
            "delete_offline_task",
            "run_offline_task_now",
        )

        val DOCUMENT_TOOL_NAMES: Set<String> = setOf(
            "list_documents",
            "get_document",
            "extract_document",
            "translate_document",
            "dub_media",
        )

        val TRANSLATE_TOOL_NAMES: Set<String> = setOf(
            "translate_text",
            "translate_document",
        )

        val RESEARCH_TOOL_NAMES: Set<String> = setOf(
            "deep_research",
        )

        val CALL_TOOL_NAMES: Set<String> = setOf(
            "call_me",
        )
    }

    suspend fun execute(
        name: String,
        args: JsonObject,
        origin: ToolOrigin = ToolOrigin.AGENT,
    ): ToolResult {
        val tool = byName[name]
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Unknown tool"))

        if (
            origin == ToolOrigin.AGENT &&
            tool.permissionId != ToolPermissions.NONE &&
            !permissionGate.isEnabled(tool.permissionId)
        ) {
            return ToolResult.Failure(AppError.PermissionDenied(tool.permissionId))
        }

        val validationError = validateArguments(tool, args)
        if (validationError != null) {
            return ToolResult.Failure(validationError)
        }

        return try {
            tool.execute(args)
        } catch (e: SecurityException) {
            val permission = tool.permission
            if (permission != null) {
                ToolResult.Failure(AppError.PermissionDenied(permission))
            } else if (tool.specialAccess != SpecialAccess.NONE) {
                ToolResult.Failure(AppError.SpecialAccessMissing(tool.specialAccess))
            } else {
                ToolResult.Failure(AppError.ToolFailed(tool.name, e.message ?: "Security error"))
            }
        } catch (e: Exception) {
            ToolResult.Failure(
                AppError.ToolFailed(tool.name, e.message ?: e.javaClass.simpleName),
            )
        }
    }

    internal fun validateArguments(tool: Tool, args: JsonObject): AppError.InvalidArguments? {
        val required = (tool.params["required"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .orEmpty()
        val properties = tool.params["properties"] as? JsonObject ?: JsonObject(emptyMap())

        for (key in required) {
            val value = args[key]
            if (value == null || value is JsonPrimitive && value.isString && value.content.isBlank()) {
                return AppError.InvalidArguments(tool.name, "Missing required argument '$key'")
            }
        }

        for ((key, value) in args) {
            val propSchema = properties[key] as? JsonObject ?: continue
            val expectedType = (propSchema["type"] as? JsonPrimitive)?.contentOrNull ?: continue
            val primitive = value as? JsonPrimitive
                ?: return AppError.InvalidArguments(tool.name, "Argument '$key' must be $expectedType")

            when (expectedType) {
                "string" -> {
                    if (!primitive.isString) {
                        return AppError.InvalidArguments(tool.name, "Argument '$key' must be a string")
                    }
                    val allowed = (propSchema["enum"] as? JsonArray)
                        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    if (!allowed.isNullOrEmpty() && primitive.content !in allowed) {
                        return AppError.InvalidArguments(
                            tool.name,
                            "Argument '$key' must be one of ${allowed.joinToString(", ")}",
                        )
                    }
                }
                "integer" -> {
                    val intValue = primitive.intOrNull
                        ?: return AppError.InvalidArguments(tool.name, "Argument '$key' must be an integer")
                    val min = (propSchema["minimum"] as? JsonPrimitive)?.intOrNull
                    val max = (propSchema["maximum"] as? JsonPrimitive)?.intOrNull
                    if (min != null && intValue < min) {
                        return AppError.InvalidArguments(tool.name, "Argument '$key' must be >= $min")
                    }
                    if (max != null && intValue > max) {
                        return AppError.InvalidArguments(tool.name, "Argument '$key' must be <= $max")
                    }
                }
                "boolean" -> {
                    if (primitive.booleanOrNull == null) {
                        return AppError.InvalidArguments(tool.name, "Argument '$key' must be a boolean")
                    }
                }
            }
        }
        return null
    }
}
