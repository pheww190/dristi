package com.dristi.app.platform.tools

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.dristi.app.R
import com.dristi.app.core.error.AppError
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import com.dristi.app.platform.notifications.DristiNotificationListenerService
import com.dristi.app.platform.permissions.PermissionChecker
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

class SendNotificationTool(
    private val context: Context,
    private val permissionChecker: PermissionChecker,
) : Tool {
    override val name = "send_notification"
    override val permissionId = ToolPermissions.NOTIFICATIONS_SEND
    override val description = "Posts a local notification with the given title and body."
    override val permission: String = Manifest.permission.POST_NOTIFICATIONS
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "title" to JsonSchema.stringProp("Notification title."),
            "body" to JsonSchema.stringProp("Notification message body."),
        ),
        required = listOf("title", "body"),
    )

    override val paramDefaults: Map<String, String> = mapOf(
        "title" to "",
        "body" to "",
    )

    @SuppressLint("MissingPermission")
    override suspend fun execute(args: JsonObject): ToolResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !permissionChecker.isRuntimeGranted(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            return ToolResult.Failure(AppError.PermissionDenied(Manifest.permission.POST_NOTIFICATIONS))
        }

        val title = (args["title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val body = (args["body"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (title.isEmpty()) {
            return ToolResult.Failure(AppError.InvalidArguments(name, "Notification 'title' cannot be blank"))
        }
        if (body.isEmpty()) {
            return ToolResult.Failure(AppError.InvalidArguments(name, "Notification 'body' cannot be blank"))
        }

        ensureChannel()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_rosette_logo)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        val id = nextNotificationId.getAndIncrement()
        return try {
            NotificationManagerCompat.from(context).notify(id, notification)
            ToolResult.Success("Notification posted (id: $id): $title")
        } catch (e: SecurityException) {
            ToolResult.Failure(AppError.PermissionDenied(Manifest.permission.POST_NOTIFICATIONS))
        }
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notification_channel_description)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "dristi_assistant"
        private val nextNotificationId = AtomicInteger(1001)
    }
}

class ListNotificationsTool(
    private val permissionChecker: PermissionChecker,
) : Tool {
    override val name = "list_notifications"
    override val permissionId = ToolPermissions.NOTIFICATIONS_READ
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
            return ToolResult.Failure(AppError.SpecialAccessMissing(SpecialAccess.NOTIFICATION_LISTENER))
        }
        val limit = (args["limit"] as? JsonPrimitive)?.intOrNull ?: 10
        val items = DristiNotificationListenerService.listNotifications(limit)
            ?: return ToolResult.Failure(
                AppError.ToolFailed(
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
    override val permissionId = ToolPermissions.NOTIFICATIONS_READ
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
            return ToolResult.Failure(AppError.SpecialAccessMissing(SpecialAccess.NOTIFICATION_LISTENER))
        }
        val key = (args["key"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing string 'key'"))
        if (key.isEmpty()) {
            return ToolResult.Failure(AppError.InvalidArguments(name, "Notification 'key' cannot be blank"))
        }

        val dismissed = DristiNotificationListenerService.dismissNotification(key)
        return if (dismissed) {
            ToolResult.Success("Dismiss request sent for notification key: $key")
        } else {
            ToolResult.Failure(
                AppError.ToolFailed(
                    name,
                    "Notification listener service is enabled but not currently connected.",
                ),
            )
        }
    }
}
