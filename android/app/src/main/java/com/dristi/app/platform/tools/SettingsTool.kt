package com.dristi.app.platform.tools

import android.content.Context
import com.dristi.app.core.error.AppError
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import com.dristi.app.platform.permissions.SettingsIntentFactory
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
            "section" to JsonSchema.enumStringProp("Settings section to open.", SettingsIntentFactory.SECTION_KEYS),
        ),
        required = listOf("section"),
    )

    override val paramDefaults: Map<String, String> = mapOf(
        "section" to "wifi",
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val section = (args["section"] as? JsonPrimitive)?.contentOrNull?.lowercase()
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing string 'section'"))

        val intent = SettingsIntentFactory.buildSectionIntent(context, section)
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Unsupported section '$section'"))

        return try {
            context.startActivity(intent)
            ToolResult.Success("Opened $section settings.")
        } catch (e: Exception) {
            ToolResult.Failure(AppError.ToolFailed(name, e.message ?: "Unable to open '$section' settings"))
        }
    }
}
