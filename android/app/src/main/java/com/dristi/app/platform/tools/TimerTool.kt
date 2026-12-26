package com.dristi.app.platform.tools

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import com.dristi.app.core.error.AppError
import com.dristi.app.data.scheduler.DeviceItemKind
import com.dristi.app.data.scheduler.TaskRepository
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.currentConversationId
import com.dristi.app.domain.tools.schema.JsonSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

class TimerTool(
    private val context: Context,
    private val taskRepository: TaskRepository? = null,
) : Tool {
    override val name = "set_timer"
    override val permissionId = ToolPermissions.CLOCK_TIMERS
    override val description = "Starts a countdown timer using the device clock app."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "seconds" to JsonSchema.intProp("Timer duration in seconds.", minimum = 1, maximum = 86_400),
            "label" to JsonSchema.stringProp("Optional timer label."),
        ),
        required = listOf("seconds"),
    )

    override val paramDefaults: Map<String, String> = mapOf(
        "seconds" to "60",
        "label" to "Timer",
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val seconds = (args["seconds"] as? JsonPrimitive)?.intOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing integer 'seconds'"))
        val label = (args["label"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            if (label.isNotEmpty()) {
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
            }
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        if (intent.resolveActivity(context.packageManager) == null) {
            return ToolResult.Failure(AppError.ToolFailed(name, "No clock app available to handle timers"))
        }

        context.startActivity(intent)
        val finishAt = System.currentTimeMillis() + seconds * 1000L
        taskRepository?.recordDeviceItem(
            kind = DeviceItemKind.TIMER,
            title = label.ifEmpty { "Timer (${seconds}s)" },
            timeMs = finishAt,
            conversationId = currentConversationId(),
        )
        val suffix = if (label.isNotEmpty()) " ($label)" else ""
        return ToolResult.Success("Timer requested for ${seconds}s$suffix.")
    }
}
