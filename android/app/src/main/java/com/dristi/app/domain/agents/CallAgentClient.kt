package com.dristi.app.domain.agents

import com.dristi.app.core.error.AppResult
import com.dristi.app.data.settings.VoiceAgentsConfig

data class CallAttemptResult(
    val attemptId: String,
    val toNumber: String,
)

/**
 * Provider seam for Sarvam Voice Agents outbound phone calls.
 */
interface CallAgentClient {
    suspend fun placeCall(
        apiKey: String,
        config: VoiceAgentsConfig,
        message: String,
        language: String = "en-IN",
        toNumberOverride: String? = null,
    ): AppResult<CallAttemptResult>
}
