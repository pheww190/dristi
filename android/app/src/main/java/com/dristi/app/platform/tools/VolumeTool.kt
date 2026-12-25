package com.dristi.app.platform.tools

import android.content.Context
import android.media.AudioManager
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
import kotlin.math.roundToInt

class VolumeTool(private val context: Context) : Tool {
    override val name = "set_volume"
    override val permissionId = ToolPermissions.SYSTEM_VOLUME
    override val description = "Sets the device volume level (0-100%) for a specific audio stream."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "stream" to JsonSchema.enumStringProp("Audio stream to adjust.", STREAMS.keys.toList()),
            "level" to JsonSchema.intProp("Target volume percentage (0-100).", minimum = 0, maximum = 100),
        ),
        required = listOf("stream", "level"),
    )

    override val paramDefaults: Map<String, String> = mapOf(
        "stream" to "media",
        "level" to "50",
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val streamName = (args["stream"] as? JsonPrimitive)?.contentOrNull?.lowercase()
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing string 'stream'"))
        val levelPercent = (args["level"] as? JsonPrimitive)?.intOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing integer 'level'"))

        val streamType = STREAMS[streamName]
            ?: return ToolResult.Failure(
                AppError.InvalidArguments(name, "Unsupported stream '$streamName'"),
            )

        val audioManager = context.getSystemService(AudioManager::class.java)
            ?: return ToolResult.Failure(AppError.ToolFailed(name, "AudioManager unavailable"))

        val max = audioManager.getStreamMaxVolume(streamType)
        val clampedPercent = levelPercent.coerceIn(0, 100)
        val targetIndex = ((clampedPercent / 100.0) * max).roundToInt().coerceIn(0, max)
        audioManager.setStreamVolume(streamType, targetIndex, 0)
        return ToolResult.Success("Set $streamName volume to $clampedPercent% ($targetIndex/$max).")
    }

    companion object {
        val STREAMS: Map<String, Int> = linkedMapOf(
            "media" to AudioManager.STREAM_MUSIC,
            "ring" to AudioManager.STREAM_RING,
            "alarm" to AudioManager.STREAM_ALARM,
            "notification" to AudioManager.STREAM_NOTIFICATION,
            "call" to AudioManager.STREAM_VOICE_CALL,
        )
    }
}
