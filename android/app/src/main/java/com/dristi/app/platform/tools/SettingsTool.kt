package com.dristi.app.platform.tools

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.dristi.app.core.error.AppError
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

class SettingsTool(private val context: Context) : Tool {
    override val name = "open_settings"
    override val permissionId = ToolPermissions.SYSTEM_SETTINGS
    override val description = "Opens a system settings screen on the device."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "section" to JsonSchema.enumStringProp("Settings section to open.", SECTIONS.keys.toList()),
        ),
        required = listOf("section"),
    )

    override val paramDefaults: Map<String, String> = mapOf(
        "section" to "wifi",
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val section = (args["section"] as? JsonPrimitive)?.contentOrNull?.lowercase()
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing string 'section'"))

        val action = SECTIONS[section]
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Unsupported section '$section'"))

        val intent = Intent(action).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) == null) {
            return ToolResult.Failure(AppError.ToolFailed(name, "No settings activity available for '$section'"))
        }

        context.startActivity(intent)
        return ToolResult.Success("Opened $section settings.")
    }

    companion object {
        val SECTIONS: Map<String, String> = linkedMapOf(
            "general" to Settings.ACTION_SETTINGS,
            "wifi" to Settings.ACTION_WIFI_SETTINGS,
            "bluetooth" to Settings.ACTION_BLUETOOTH_SETTINGS,
            "display" to Settings.ACTION_DISPLAY_SETTINGS,
            "sound" to Settings.ACTION_SOUND_SETTINGS,
            "dnd" to Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS,
            "notifications" to Settings.ACTION_APP_NOTIFICATION_SETTINGS,
            "notification_listener" to Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
            "apps" to Settings.ACTION_APPLICATION_SETTINGS,
            "battery" to Settings.ACTION_BATTERY_SAVER_SETTINGS,
        )
    }
}
