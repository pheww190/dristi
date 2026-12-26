package com.dristi.app.domain.tools

import com.dristi.app.core.error.AppError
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
