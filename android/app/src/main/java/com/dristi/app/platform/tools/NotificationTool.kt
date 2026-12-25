package com.dristi.app.platform.tools

import com.dristi.app.core.error.DristiError
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import com.dristi.app.platform.notifications.DristiNotificationListenerService
import com.dristi.app.platform.permissions.PermissionChecker
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

class ListNotificationsTool(
    private val permissionChecker: PermissionChecker,
) : Tool {
    override val name = "list_notifications"
    override val description = "Lists currently active notifications on the device."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NOTIFICATION_LISTENER
    override val stateChanging = false

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "limit" to JsonSchema.intProp("Maximum number of notifications to return (1-50).", minimum = 1, maximum = 50),
        ),
    )

    override val paramDefaults: Map<String, String> = mapOf(
        "limit" to "10",
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        if (!permissionChecker.isNotificationListenerEnabled()) {
            return ToolResult.Failure(DristiError.SpecialAccessMissing(SpecialAccess.NOTIFICATION_LISTENER))
        }
        val limit = (args["limit"] as? JsonPrimitive)?.intOrNull ?: 10
        val items = DristiNotificationListenerService.listNotifications(limit)
            ?: return ToolResult.Failure(
                DristiError.ToolFailed(
                    name,
                    "Notification listener service is enabled but not currently connected.",
                ),
            )

        if (items.isEmpty()) {
            return ToolResult.Success("No active notifications.")
        }

        val formatted = items.joinToString("\n\n") { item ->
            buildString {
                append(item.title.ifBlank { "(No title)" })
                append(" [${item.packageName}]")
                if (item.text.isNotBlank()) {
                    append("\n").append(item.text)
                }
                append("\nkey: ").append(item.key)
            }
        }
        return ToolResult.Success(formatted)
    }
}

class DismissNotificationTool(
    private val permissionChecker: PermissionChecker,
) : Tool {
    override val name = "dismiss_notification"
    override val description = "Dismisses an active notification by its notification key."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NOTIFICATION_LISTENER
    override val stateChanging = true

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "key" to JsonSchema.stringProp("Notification key returned by list_notifications."),
        ),
        required = listOf("key"),
    )

    override val paramDefaults: Map<String, String> = mapOf(
        "key" to "",
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        if (!permissionChecker.isNotificationListenerEnabled()) {
            return ToolResult.Failure(DristiError.SpecialAccessMissing(SpecialAccess.NOTIFICATION_LISTENER))
        }
        val key = (args["key"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?: return ToolResult.Failure(DristiError.InvalidArguments(name, "Missing string 'key'"))
        if (key.isEmpty()) {
            return ToolResult.Failure(DristiError.InvalidArguments(name, "Notification 'key' cannot be blank"))
        }

        val dismissed = DristiNotificationListenerService.dismissNotification(key)
        return if (dismissed) {
            ToolResult.Success("Dismiss request sent for notification key: $key")
        } else {
            ToolResult.Failure(
                DristiError.ToolFailed(
                    name,
                    "Notification listener service is enabled but not currently connected.",
                ),
            )
        }
    }
}
