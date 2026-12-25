package com.dristi.app.platform.tools

import android.app.NotificationManager
import android.content.Context
import com.dristi.app.core.error.AppError
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

class DndTool(private val context: Context) : Tool {
    override val name = "set_dnd"
    override val permissionId = ToolPermissions.SYSTEM_DND
    override val description = "Enables or disables Do Not Disturb mode."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.DND
    override val stateChanging = true

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "enabled" to JsonSchema.boolProp("True to enable priority-only Do Not Disturb, false to restore all interruptions."),
        ),
        required = listOf("enabled"),
    )

    override val paramDefaults: Map<String, String> = mapOf(
        "enabled" to "false",
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val enabled = (args["enabled"] as? JsonPrimitive)?.booleanOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing boolean 'enabled'"))

        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return ToolResult.Failure(AppError.ToolFailed(name, "NotificationManager unavailable"))

        if (!manager.isNotificationPolicyAccessGranted) {
            return ToolResult.Failure(AppError.SpecialAccessMissing(SpecialAccess.DND))
        }

        val filter = if (enabled) {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY
        } else {
            NotificationManager.INTERRUPTION_FILTER_ALL
        }
        manager.setInterruptionFilter(filter)
        return ToolResult.Success(if (enabled) "Do Not Disturb enabled." else "Do Not Disturb disabled.")
    }
}
