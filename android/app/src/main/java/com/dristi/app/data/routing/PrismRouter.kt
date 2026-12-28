package com.dristi.app.data.routing

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.core.log.Log
import com.dristi.app.domain.routing.DeviceDomain
import com.dristi.app.domain.routing.IntentRouter
import com.dristi.app.domain.routing.ModelSelection
import com.dristi.app.domain.routing.RouteDecision
import com.dristi.app.domain.routing.RouteIntent
import com.dristi.app.domain.routing.TurnContext
import com.dristi.app.domain.routing.TurnModality
import com.dristi.app.domain.routing.TurnPlan
import com.dristi.app.domain.vision.VisualSource
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Sarvam Prism intent router (`POST https://api.sarvam.ai/v2/systemone`).
 *
 * Verified API contract:
 * - Auth header: `api-subscription-key`
 * - Strict payload: ONLY `model`, `state`, `questions` (each question has ONLY `type`, `instructions`, `criteria`).
 *   Never send `temperature`, `max_tokens`, `stream`, or `images` (returns HTTP 422).
 * - Threshold on raw `probabilities[choice]`, NOT rescaled `confidence`.
 * - Any error, timeout, missing key, or low confidence falls back gracefully to [RouteDecision.FALLBACK].
 */
class PrismRouter(
    private val apiKeyProvider: suspend () -> String,
    private val enabledProvider: suspend () -> Boolean = { true },
    private val httpClient: HttpClient = defaultHttpClient(),
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val minProbability: Double = DEFAULT_MIN_PROBABILITY,
) : IntentRouter {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun route(
        text: String,
        options: List<RouteIntent>,
    ): RouteDecision {
        val cleaned = text.trim()
        if (cleaned.isEmpty() || options.size < 2) {
            return RouteDecision.FALLBACK
        }
        val enabled = runCatching { enabledProvider() }.getOrDefault(false)
        if (!enabled) {
            return RouteDecision.FALLBACK
        }
        val apiKey = runCatching { apiKeyProvider().trim() }.getOrDefault("")
        if (apiKey.isEmpty()) {
            return RouteDecision.FALLBACK
        }

        return when (val result = classify(apiKey, cleaned, options)) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> {
                Log.w(TAG, "Prism routing failed, falling back to full tool set: ${result.error}")
                RouteDecision.FALLBACK
            }
        }
    }

    override suspend fun plan(
        context: TurnContext,
        options: List<RouteIntent>,
    ): TurnPlan {
        // Deterministic pre-router for explicit language switch / auto requests (H4).
        if (RouteIntent.LANGUAGE_SWITCH in options &&
            com.dristi.app.domain.voice.LanguageSwitchDetector.detectExplicitSwitch(context.text) != null
        ) {
            return TurnPlan(
                decision = RouteDecision(
                    intent = RouteIntent.LANGUAGE_SWITCH,
                    probability = 1.0,
                    deviceDomain = DeviceDomain.ALL,
                    usedFallback = false,
                ),
                extraToolNames = buildSet {
                    if (context.visualSource != VisualSource.NONE) {
                        add("see")
                        add("read_text")
                        add("translate_text")
                    }
                },
                models = ModelSelection(
                    visionModel = context.visionModel,
                    ttsVoice = context.ttsSpeaker,
                    translationProvider = if (context.modality == TurnModality.VOICE) PROVIDER_MAYURA else null,
                ),
            )
        }
        val stateText = buildContextualState(context)
        val decision = route(stateText, options)
        val extras = buildSet {
            // Whenever Camera/Screen/Photo is active, always keep vision + Mayura reachable
            // even if Prism classifies the utterance as CHAT or TRANSLATE.
            if (context.visualSource != VisualSource.NONE) {
                add("see")
                add("read_text")
                add("translate_text")
            }
            val lower = context.text.lowercase()
            if (SPEAK_KEYWORDS.any { it in lower }) {
                add("speak")
            }
            if (TRANSCRIBE_KEYWORDS.any { it in lower }) {
                add("transcribe")
            }
            if (VISION_MEMORY_KEYWORDS.any { it in lower } && context.lastVisionAnswer != null) {
                add("see")
                add("read_text")
            }
        }
        val translationProvider = when {
            decision.intent == RouteIntent.DOCUMENT -> PROVIDER_SARVAM_TRANSLATE
            context.modality == TurnModality.VOICE -> PROVIDER_MAYURA
            decision.intent == RouteIntent.TRANSLATE -> PROVIDER_MAYURA
            else -> null
        }
        val visionModel = when {
            !context.visionModel.isNullOrBlank() -> context.visionModel
            context.visualSource == VisualSource.SCREEN -> "glm5.3-flash"
            context.visualSource != VisualSource.NONE -> "gemma4"
            else -> null
        }
        return TurnPlan(
            decision = decision,
            extraToolNames = extras,
            models = ModelSelection(
                visionModel = visionModel,
                ttsVoice = context.ttsSpeaker,
                translationProvider = translationProvider,
            ),
        )
    }

    internal fun buildContextualState(context: TurnContext): String {
        val cleaned = context.text.trim()
        if (
            context.visualSource == VisualSource.NONE &&
            context.lastVisionAnswer.isNullOrBlank() &&
            context.recentTurns.isEmpty() &&
            context.modality == TurnModality.TEXT
        ) {
            return cleaned
        }
        return buildString {
            appendLine("Modality: ${context.modality.name}")
            if (!context.activeLanguage.isNullOrBlank()) {
                appendLine("Language: ${context.activeLanguage}")
            }
            if (context.visualSource != VisualSource.NONE) {
                appendLine("Visual source active: ${context.visualSource.name}")
            }
            if (!context.lastVisionAnswer.isNullOrBlank()) {
                appendLine("Last vision answer: ${context.lastVisionAnswer.trim().take(160)}")
            }
            if (context.recentTurns.isNotEmpty()) {
                appendLine("Recent turns:")
                context.recentTurns.takeLast(3).forEach { appendLine("- ${it.take(120)}") }
            }
            append("User: ")
            append(cleaned)
        }
    }

    /**
     * Exposes raw typed result for direct contract tests and diagnostics.
     */
    suspend fun classify(
        apiKey: String,
        text: String,
        options: List<RouteIntent> = RouteIntent.entries,
    ): AppResult<RouteDecision> {
        val key = apiKey.trim()
        if (key.isEmpty()) return AppResult.Failure(AppError.MissingKey)
        if (text.isBlank()) return AppResult.Failure(AppError.BadRequest("Router state cannot be blank"))
        if (options.size < 2) return AppResult.Failure(AppError.BadRequest("Prism choice requires at least 2 options"))

        val payload = buildRequestPayload(text = text, options = options)

        return try {
            val response = httpClient.post("$baseUrl/v2/systemone") {
                header(AUTH_HEADER, key)
                contentType(ContentType.Application.Json)
                setBody(payload.toString())
            }
            val body = response.bodyAsText()
            when (response.status) {
                HttpStatusCode.OK -> parseResponse(body, options)
                HttpStatusCode.ServiceUnavailable -> AppResult.Failure(AppError.Timeout)
                else -> AppResult.Failure(
                    com.dristi.app.core.error.SarvamErrorParser.mapHttpError(response.status.value, body),
                )
            }
        } catch (e: Exception) {
            AppResult.Failure(AppError.NetworkUnavailable(e.message ?: "Prism request failed"))
        }
    }

    internal fun buildRequestPayload(
        text: String,
        options: List<RouteIntent>,
    ): JsonObject = buildJsonObject {
        put("model", MODEL_PRISM)
        put("state", text)
        putJsonObject("questions") {
            putJsonObject(QUESTION_INTENT) {
                put("type", "choice")
                put("instructions", "Classify the user's primary intent into one option.")
                putJsonObject("criteria") {
                    options.forEach { opt ->
                        put(opt.name, intentDescription(opt))
                    }
                }
            }
            if (RouteIntent.DEVICE_ACTION in options) {
                putJsonObject(QUESTION_DEVICE_DOMAIN) {
                    put("type", "choice")
                    put("instructions", "If the request involves a device action, pick the narrowest domain.")
                    putJsonObject("criteria") {
                        DeviceDomain.entries.forEach { domain ->
                            put(domain.name, domainDescription(domain))
                        }
                    }
                }
            }
        }
    }

    internal fun parseResponse(
        rawBody: String,
        allowedOptions: List<RouteIntent>,
    ): AppResult<RouteDecision> {
        return try {
            val root = json.parseToJsonElement(rawBody).jsonObject
            val answers = root["answers"]?.jsonObject
                ?: return AppResult.Failure(AppError.MalformedResponse("Missing answers in Prism response"))
            val intentAnswer = answers[QUESTION_INTENT]?.jsonObject
                ?: return AppResult.Failure(AppError.MalformedResponse("Missing intent answer in Prism response"))

            val choiceName = intentAnswer["choice"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val intent = allowedOptions.firstOrNull { it.name.equals(choiceName, ignoreCase = true) }
                ?: return AppResult.Failure(AppError.MalformedResponse("Unknown Prism choice: $choiceName"))

            // Use raw probabilities[choice] rather than rescaled confidence.
            val rawProb = intentAnswer["probabilities"]?.jsonObject
                ?.entries
                ?.firstOrNull { it.key.equals(choiceName, ignoreCase = true) }
                ?.value
                ?.jsonPrimitive
                ?.doubleOrNull
                ?: 0.0

            val deviceDomain = if (intent == RouteIntent.DEVICE_ACTION) {
                val domainChoice = answers[QUESTION_DEVICE_DOMAIN]?.jsonObject
                    ?.get("choice")?.jsonPrimitive?.contentOrNull?.trim()
                DeviceDomain.entries.firstOrNull { it.name.equals(domainChoice, ignoreCase = true) }
                    ?: DeviceDomain.ALL
            } else {
                DeviceDomain.ALL
            }

            if (rawProb < minProbability) {
                AppResult.Success(
                    RouteDecision(
                        intent = RouteIntent.CHAT,
                        probability = rawProb,
                        deviceDomain = DeviceDomain.ALL,
                        usedFallback = true,
                    ),
                )
            } else {
                AppResult.Success(
                    RouteDecision(
                        intent = intent,
                        probability = rawProb,
                        deviceDomain = deviceDomain,
                        usedFallback = false,
                    ),
                )
            }
        } catch (e: Exception) {
            AppResult.Failure(AppError.MalformedResponse(e.message ?: "Invalid Prism JSON"))
        }
    }

    private fun intentDescription(intent: RouteIntent): String = when (intent) {
        RouteIntent.CHAT -> "General Q&A, explanation, conversation, coding help, or math with no device/tool action needed"
        RouteIntent.DEVICE_ACTION -> "Android device action: alarm, timer, reminder, note, calendar, flashlight, volume, DND, brightness, settings, notifications, contacts, call log, or SMS"
        RouteIntent.SCHEDULE -> "Create, list, delete, or run recurring/future scheduled AI or offline tasks"
        RouteIntent.DOCUMENT -> "List, inspect, extract structured fields from, or manage uploaded documents"
        RouteIntent.TRANSLATE -> "Translate text or a document between languages or scripts"
        RouteIntent.RESEARCH -> "Deep multi-step web research, analysis, or background report generation saved to notes"
        RouteIntent.CALL -> "Place an outbound phone call to the user or trigger a voice agent call"
        RouteIntent.LANGUAGE_SWITCH -> "Explicit request to switch, lock, unlock, or auto-detect the assistant's spoken language (e.g. 'speak in Kannada', 'switch to Tamil', 'auto')"
    }

    private fun domainDescription(domain: DeviceDomain): String = when (domain) {
        DeviceDomain.CLOCK -> "Alarm, timer, current device time, or reminder"
        DeviceDomain.NOTES -> "Create, read, update, delete, or list notes"
        DeviceDomain.CALENDAR -> "Create, read, search, update, or delete calendar events"
        DeviceDomain.SYSTEM -> "Volume, DND, ringer, flashlight, brightness, screen timeout, auto-rotate, settings, or device status"
        DeviceDomain.NOTIFICATIONS -> "Send, list, or dismiss notifications"
        DeviceDomain.COMMS -> "Search contacts, read call log, or read/send SMS"
        DeviceDomain.ALL -> "Multiple device domains or unclear domain"
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.sarvam.ai"
        const val AUTH_HEADER = "api-subscription-key"
        const val MODEL_PRISM = "sarvam-prism"
        const val DEFAULT_MIN_PROBABILITY = 0.50
        const val DEFAULT_TIMEOUT_MS = 4_000L

        const val PROVIDER_MAYURA = "mayura"
        const val PROVIDER_SARVAM_TRANSLATE = "sarvam-translate"

        private val SPEAK_KEYWORDS = listOf(
            "recite", "read aloud", "speak", "say it aloud", "pronounce", "out loud", "sunao", "बोलकर", "सुनाओ",
        )
        private val TRANSCRIBE_KEYWORDS = listOf(
            "transcribe", "transcription", "dictate", "audio to text", "speech to text",
        )
        private val VISION_MEMORY_KEYWORDS = listOf(
            "just saw", "just see", "moment ago", "earlier", "previous image", "what did you see",
        )

        internal const val QUESTION_INTENT = "intent"
        internal const val QUESTION_DEVICE_DOMAIN = "device_domain"
        private const val TAG = "PrismRouter"

        fun defaultHttpClient(timeoutMs: Long = DEFAULT_TIMEOUT_MS): HttpClient = HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = timeoutMs
                connectTimeoutMillis = timeoutMs
                socketTimeoutMillis = timeoutMs
            }
        }
    }
}
