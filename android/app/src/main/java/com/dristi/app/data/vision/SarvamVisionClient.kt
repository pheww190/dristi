package com.dristi.app.data.vision

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.core.log.Log
import com.dristi.app.data.voice.SarvamVoiceConfig
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

enum class VisionModel(
    val modelId: String,
    val label: String,
    val subtitle: String,
) {
    GEMMA4(
        modelId = "gemma4",
        label = "gemma4",
        subtitle = "Fast Live Vision",
    ),
    GLM5_FLASH(
        modelId = "glm5.3-flash",
        label = "glm5.3-flash",
        subtitle = "Deep Screen/Code Reader",
    ),
}

data class VisionReply(
    val answer: String,
    val model: String,
    val latencyMs: Long,
)

/**
 * Direct BYOK client for Sarvam AI Token Factory Vision API (`POST /v2/chat/completions`).
 * Never exposes or logs the subscription key.
 */
class SarvamVisionClient(
    private val endpointUrl: String = SarvamVoiceConfig.LLM_ENDPOINT_URL,
    private val okHttpClient: OkHttpClient = defaultOkHttpClient(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    internal fun buildRequestJson(
        imageDataUrl: String,
        prompt: String,
        model: String,
        recentContext: List<String> = emptyList(),
        lastVisionAnswer: String? = null,
        mode: String? = null,
    ): String {
        val resolvedModel = model.trim().ifBlank { VisionModel.GEMMA4.modelId }
        val isReasoningByDefault = resolvedModel == VisionModel.GLM5_FLASH.modelId
        val composedPrompt = buildUserPrompt(
            question = prompt,
            recentContext = recentContext,
            lastVisionAnswer = lastVisionAnswer,
            mode = mode,
        )
        val body = buildJsonObject {
            put("model", resolvedModel)
            put("max_tokens", if (isReasoningByDefault) REASONING_MAX_TOKENS else MAX_TOKENS)
            put("temperature", TEMPERATURE)
            if (isReasoningByDefault) {
                // glm5.3-flash defaults to reasoning_effort="high", which can consume all max_tokens
                // and leave message.content null. Keep it low so visual answers return reliably.
                put("reasoning_effort", "low")
            }
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "system")
                            put("content", SYSTEM_PROMPT)
                        },
                    )
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put(
                                "content",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("type", "text")
                                            put("text", composedPrompt)
                                        },
                                    )
                                    add(
                                        buildJsonObject {
                                            put("type", "image_url")
                                            put(
                                                "image_url",
                                                buildJsonObject { put("url", imageDataUrl) },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }
        return body.toString()
    }

    internal fun buildUserPrompt(
        question: String,
        recentContext: List<String> = emptyList(),
        lastVisionAnswer: String? = null,
        mode: String? = null,
    ): String = buildString {
        if (recentContext.isNotEmpty()) {
            appendLine("Recent conversation context:")
            recentContext.takeLast(MAX_CONTEXT_TURNS).forEach { line ->
                appendLine("- ${line.trim()}")
            }
            appendLine()
        }
        if (mode.equals(MODE_READ, ignoreCase = true)) {
            appendLine("Mode: read_text — transcribe ONLY the clearly visible relevant text verbatim. Do not describe layout, colors, or background.")
        }
        append("Question: ")
        append(question.trim())
    }

    internal fun validateInputs(prompt: String, imageDataUrl: String): AppError? {
        if (prompt.isBlank()) return AppError.BadRequest("Question cannot be empty")
        if (!imageDataUrl.startsWith("data:image/")) {
            return AppError.BadRequest("Invalid image frame format")
        }
        if (imageDataUrl.length > MAX_DATA_URL_CHARS) {
            return AppError.BadRequest("Image frame is too large (max ~4 MB)")
        }
        return null
    }

    internal fun mapHttpError(code: Int, rawBody: String, requestId: String?): AppError = when (code) {
        401, 403 -> AppError.InvalidKey
        402 -> AppError.InsufficientCredits
        429 -> AppError.RateLimited(retryAfterSeconds = null)
        400 -> {
            val detail = extractErrorMessage(rawBody) ?: requestId ?: "Bad request"
            AppError.BadRequest(detail)
        }
        404 -> AppError.NotFound(extractErrorMessage(rawBody) ?: "Model or endpoint not found")
        in 500..599 -> AppError.ServerError(code, requestId ?: extractErrorMessage(rawBody))
        else -> AppError.MalformedResponse("HTTP $code: ${extractErrorMessage(rawBody) ?: "Unexpected error"}")
    }

    private fun extractErrorMessage(rawBody: String): String? = runCatching {
        val root = json.parseToJsonElement(rawBody).jsonObject
        val err = root["error"]?.jsonObject
        err?.get("message")?.jsonPrimitive?.contentOrNull
            ?: root["message"]?.jsonPrimitive?.contentOrNull
            ?: root["detail"]?.jsonPrimitive?.contentOrNull
    }.getOrNull()

    suspend fun analyzeFrame(
        apiKey: String,
        imageDataUrl: String,
        prompt: String,
        model: VisionModel = VisionModel.GEMMA4,
        recentContext: List<String> = emptyList(),
        lastVisionAnswer: String? = null,
        mode: String? = null,
    ): AppResult<VisionReply> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) return@withContext AppResult.Failure(AppError.MissingKey)

        validateInputs(prompt, imageDataUrl)?.let { return@withContext AppResult.Failure(it) }

        val payload = buildRequestJson(
            imageDataUrl = imageDataUrl,
            prompt = prompt,
            model = model.modelId,
            recentContext = recentContext,
            lastVisionAnswer = lastVisionAnswer,
            mode = mode,
        )
        val request = Request.Builder()
            .url(endpointUrl)
            .header(SarvamVoiceConfig.AUTH_HEADER, cleanKey)
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val startMs = System.currentTimeMillis()
        try {
            okHttpClient.newCall(request).execute().use { response ->
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                val rawBody = response.body.string()
                val reqId = response.header("x-request-id") ?: response.header("request-id")

                if (!response.isSuccessful) {
                    val detail = extractErrorMessage(rawBody)?.take(180)
                    Log.w(TAG, "Vision HTTP ${response.code} model=${model.modelId} reqId=$reqId detail=$detail")
                    return@withContext AppResult.Failure(mapHttpError(response.code, rawBody, reqId))
                }

                val answer = parseAnswer(rawBody)
                    ?: run {
                        Log.w(TAG, "Vision empty content model=${model.modelId} reqId=$reqId")
                        return@withContext AppResult.Failure(
                            AppError.MalformedResponse("Empty response from ${model.modelId}"),
                        )
                    }

                AppResult.Success(
                    VisionReply(
                        answer = answer.trim(),
                        model = model.modelId,
                        latencyMs = elapsed,
                    ),
                )
            }
        } catch (e: SocketTimeoutException) {
            AppResult.Failure(AppError.Timeout)
        } catch (e: IOException) {
            AppResult.Failure(AppError.NetworkUnavailable(e.message ?: "Connection failed"))
        } catch (e: Exception) {
            AppResult.Failure(AppError.MalformedResponse(e.message ?: "Vision error"))
        }
    }

    internal fun parseAnswer(rawBody: String): String? = runCatching {
        val root = json.parseToJsonElement(rawBody).jsonObject
        val choices = root["choices"]?.jsonArray ?: return@runCatching null
        val first = choices.firstOrNull()?.jsonObject ?: return@runCatching null
        val message = first["message"]?.jsonObject ?: return@runCatching null
        val contentElement = message["content"] ?: return@runCatching null
        val direct = runCatching { contentElement.jsonPrimitive.contentOrNull }.getOrNull()
        if (!direct.isNullOrBlank()) return@runCatching direct
        // Handle structured content arrays defensively.
        val arrayText = runCatching {
            contentElement.jsonArray.mapNotNull { part ->
                part.jsonObject["text"]?.jsonPrimitive?.contentOrNull
            }.joinToString("\n")
        }.getOrNull()
        arrayText?.takeIf { it.isNotBlank() }
    }.getOrNull()

    companion object {
        private const val TAG = "SarvamVisionClient"
        private const val MAX_TOKENS = 300
        private const val REASONING_MAX_TOKENS = 1024
        private const val TEMPERATURE = 0.3
        private const val MAX_DATA_URL_CHARS = 5_500_000
        private const val MAX_CONTEXT_TURNS = 6
        const val MODE_ASK = "ask"
        const val MODE_READ = "read"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        const val SYSTEM_PROMPT =
            "You are a real-time visual assistant looking at a live camera feed or screen share. " +
                "Focus ONLY on the main, highlighted, selected, or centred subject/text the user is pointing at. " +
                "Ignore peripheral clutter, ads, status bars, navigation bars, star ratings, download badges, and unrelated background text. " +
                "Answer ONLY the user's specific question in 1-2 short sentences based strictly on what is clearly visible. " +
                "Never describe the whole image or screen unless the user explicitly asks you to describe it. " +
                "For text questions, quote only the relevant visible text verbatim. " +
                "For translation requests, return only the main visible text verbatim without translating it. " +
                "If the target is blurry, missing, or cut off, state that immediately instead of guessing."

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .build()
    }
}
