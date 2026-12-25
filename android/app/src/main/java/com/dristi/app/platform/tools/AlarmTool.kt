package com.dristi.app.platform.tools

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import com.dristi.app.core.error.AppError
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

class AlarmTool(private val context: Context) : Tool {
    override val name = "set_alarm"
    override val permissionId = ToolPermissions.CLOCK_ALARMS
    override val description = "Sets an alarm using the device clock app."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "hour" to JsonSchema.intProp("Hour of day in 24-hour format (0-23).", minimum = 0, maximum = 23),
            "minute" to JsonSchema.intProp("Minute of hour (0-59).", minimum = 0, maximum = 59),
            "label" to JsonSchema.stringProp("Optional alarm label."),
        ),
        required = listOf("hour", "minute"),
    )

    override val paramDefaults: Map<String, String> = mapOf(
        "hour" to "7",
        "minute" to "0",
        "label" to "Alarm",
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val hour = (args["hour"] as? JsonPrimitive)?.intOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing integer 'hour'"))
        val minute = (args["minute"] as? JsonPrimitive)?.intOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing integer 'minute'"))
        val label = (args["label"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            if (label.isNotEmpty()) {
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
            }
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        if (intent.resolveActivity(context.packageManager) == null) {
            return ToolResult.Failure(AppError.ToolFailed(name, "No clock app available to handle alarms"))
        }

        context.startActivity(intent)
        val formattedTime = String.format("%02d:%02d", hour, minute)
        val suffix = if (label.isNotEmpty()) " ($label)" else ""
        return ToolResult.Success("Alarm requested for $formattedTime$suffix.")
    }
}
