package com.dristi.app.domain.routing

import com.dristi.app.domain.vision.VisualSource

/**
 * High-level user intent categories picked by [IntentRouter] (Sarvam Prism).
 */
enum class RouteIntent {
    CHAT,
    DEVICE_ACTION,
    SCHEDULE,
    DOCUMENT,
    TRANSLATE,
    RESEARCH,
    CALL,
    LANGUAGE_SWITCH,
    VISION,
    AUDIO,
}

/**
 * Fine-grained domain hint used when [RouteIntent] is [RouteIntent.DEVICE_ACTION] so
 * narrow requests (e.g. "set an alarm") only attach the relevant tool schemas.
 */
enum class DeviceDomain {
    CLOCK,
    NOTES,
    CALENDAR,
    SYSTEM,
    NOTIFICATIONS,
    COMMS,
    ALL,
}

enum class TurnModality {
    TEXT,
    VOICE,
    SCHEDULED,
}

/**
 * Runtime context supplied to [IntentRouter.plan] on every turn so routing is aware of
 * modality, active visual state, recent dialogue, last vision answer, language, and models.
 */
data class TurnContext(
    val text: String,
    val modality: TurnModality = TurnModality.TEXT,
    val visualSource: VisualSource = VisualSource.NONE,
    val lastVisionAnswer: String? = null,
    val recentTurns: List<String> = emptyList(),
    val availableTools: Set<String> = emptySet(),
    val activeLanguage: String? = null,
    val visionModel: String? = null,
    val ttsSpeaker: String? = null,
)

/**
 * Provider/model hints selected by the router for this turn.
 */
data class ModelSelection(
    val visionModel: String? = null,
    val ttsVoice: String? = null,
    val translationProvider: String? = null,
)

/**
 * Unified routing plan returning intent decision, optional extra tool names to guarantee
 * availability, and model/provider hints.
 */
data class TurnPlan(
    val decision: RouteDecision,
    val extraToolNames: Set<String> = emptySet(),
    val models: ModelSelection = ModelSelection(),
)

data class RouteDecision(
    val intent: RouteIntent,
    val probability: Double,
    val deviceDomain: DeviceDomain = DeviceDomain.ALL,
    val usedFallback: Boolean = false,
) {
    companion object {
        val FALLBACK = RouteDecision(
            intent = RouteIntent.CHAT,
            probability = 0.0,
            deviceDomain = DeviceDomain.ALL,
            usedFallback = true,
        )
    }
}

interface IntentRouter {
    suspend fun route(
        text: String,
        options: List<RouteIntent> = RouteIntent.entries,
    ): RouteDecision

    suspend fun plan(
        context: TurnContext,
        options: List<RouteIntent> = RouteIntent.entries,
    ): TurnPlan {
        val decision = route(context.text, options)
        return TurnPlan(
            decision = decision,
            models = ModelSelection(
                visionModel = context.visionModel,
                ttsVoice = context.ttsSpeaker,
            ),
        )
    }
}
