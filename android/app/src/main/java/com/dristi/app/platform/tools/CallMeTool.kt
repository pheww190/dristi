package com.dristi.app.platform.tools

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.data.settings.VoiceAgentsConfig
import com.dristi.app.domain.agents.CallAgentClient
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Online tool that triggers an outbound phone call through Sarvam Voice Agents.
 * Permission: [ToolPermissions.VOICE_AGENTS_CALL] (`SERVICES`, default OFF).
 * NOT added to `OfflineToolAllowlist`.
 */
class CallMeTool(
    private val callAgentClient: CallAgentClient,
    private val configProvider: suspend () -> VoiceAgentsConfig,
    private val apiKeyProvider: suspend () -> String,
    private val defaultLanguageProvider: suspend () -> String = { "en-IN" },
) : Tool {
    override val name: String = "call_me"
    override val description: String =
        "Place an outbound phone call to the user via Sarvam Voice Agents to deliver a message or reminder. " +
            "Requires agent and user phone numbers in Settings."
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "message" to JsonSchema.stringProp("What the voice agent should convey during the call"),
            "language" to JsonSchema.stringProp("Optional BCP-47 language code (e.g. en-IN, hi-IN)"),
            "phone_number" to JsonSchema.stringProp("Optional destination E.164 phone number override"),
        ),
        required = listOf("message"),
    )
    override val permissionId: String = ToolPermissions.VOICE_AGENTS_CALL
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = true

    override suspend fun execute(args: JsonObject): ToolResult {
        val message = args["message"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (message.isEmpty()) {
            return ToolResult.Failure(AppError.BadRequest("message is required"))
        }
        val apiKey = apiKeyProvider().trim()
        if (apiKey.isEmpty()) {
            return ToolResult.Failure(AppError.MissingKey)
        }
        val language = args["language"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            .ifEmpty { defaultLanguageProvider() }
        val toOverride = args["phone_number"]?.jsonPrimitive?.contentOrNull?.trim()
        val config = configProvider()

        return when (val result = callAgentClient.placeCall(apiKey, config, message, language, toOverride)) {
            is AppResult.Success -> ToolResult.Success(
                "Outbound call queued to ${result.value.toNumber} (attempt ID: ${result.value.attemptId}).",
            )
            is AppResult.Failure -> ToolResult.Failure(result.error)
        }
    }
}
