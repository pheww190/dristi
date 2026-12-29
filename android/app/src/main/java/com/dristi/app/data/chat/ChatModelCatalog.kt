package com.dristi.app.data.chat

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

enum class ChatModelProviderGroup(val label: String) {
    SARVAM("Sarvam"),
    TOKEN_FACTORY("Token Factory"),
    CUSTOM("Settings / Custom"),
}

data class ChatModelOption(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val group: ChatModelProviderGroup,
    val supportsVision: Boolean = false,
)

/**
 * Curated Sarvam AI & Token Factory `/v2/chat/completions` models, plus optional live fetch
 * from `GET {base}/models` so newly added Token Factory models appear automatically.
 */
object ChatModelCatalog {
    val CURATED_MODELS: List<ChatModelOption> = listOf(
        ChatModelOption(
            id = "sarvam-105b",
            displayName = "Sarvam 105B",
            subtitle = "Flagship · 128K · Reasoning",
            group = ChatModelProviderGroup.SARVAM,
        ),
        ChatModelOption(
            id = "sarvam-105b-conversations",
            displayName = "Sarvam 105B Conv.",
            subtitle = "Fast chat & voice · 32K",
            group = ChatModelProviderGroup.SARVAM,
        ),
        ChatModelOption(
            id = "glm5.3-flash",
            displayName = "GLM-5.3 Flash",
            subtitle = "Fast · 1M · Vision & reasoning",
            group = ChatModelProviderGroup.TOKEN_FACTORY,
            supportsVision = true,
        ),
        ChatModelOption(
            id = "glm5.3",
            displayName = "GLM-5.3",
            subtitle = "Frontier · 1M · Deep reasoning",
            group = ChatModelProviderGroup.TOKEN_FACTORY,
        ),
        ChatModelOption(
            id = "gemma4",
            displayName = "Gemma 4 31B",
            subtitle = "Balanced · 256K · Vision",
            group = ChatModelProviderGroup.TOKEN_FACTORY,
            supportsVision = true,
        ),
        ChatModelOption(
            id = "qwen38-27b",
            displayName = "Qwen 3.8 27B",
            subtitle = "Compact · Open-weight",
            group = ChatModelProviderGroup.TOKEN_FACTORY,
        ),
        ChatModelOption(
            id = "deepseekv4.1-flash-1214",
            displayName = "DeepSeek V4.1 Flash",
            subtitle = "Fast reasoning · Open-weight",
            group = ChatModelProviderGroup.TOKEN_FACTORY,
        ),
        ChatModelOption(
            id = "deepseekv4.1-flash-1017",
            displayName = "DeepSeek V4.1 Flash (1017)",
            subtitle = "Stable snapshot · Open-weight",
            group = ChatModelProviderGroup.TOKEN_FACTORY,
        ),
        ChatModelOption(
            id = "deepseekv4.1-flash-1017-interactive",
            displayName = "DeepSeek V4.1 Interactive",
            subtitle = "Low-latency interactive",
            group = ChatModelProviderGroup.TOKEN_FACTORY,
        ),
    )

    private val json = Json { ignoreUnknownKeys = true }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    fun shortLabel(modelId: String): String {
        val trimmed = modelId.trim()
        if (trimmed.isEmpty()) return "Default"
        return CURATED_MODELS.firstOrNull { it.id.equals(trimmed, ignoreCase = true) }?.displayName
            ?: trimmed
    }

    /**
     * Returns true when the given model ID has inbuilt multimodal image/vision support.
     * Unknown custom/remote models default to false so users are explicitly offered Doc AI
     * or switching to a known vision model instead of sending broken image payloads.
     */
    fun supportsVision(modelId: String): Boolean {
        val trimmed = modelId.trim()
        if (trimmed.isEmpty()) return false
        return CURATED_MODELS.firstOrNull { it.id.equals(trimmed, ignoreCase = true) }
            ?.supportsVision
            ?: false
    }

    /** True for vision models that default to high reasoning_effort unless overridden. */
    fun needsLowReasoningEffortForVision(modelId: String): Boolean =
        modelId.trim().equals("glm5.3-flash", ignoreCase = true)

    fun mergeOptions(
        defaultModelId: String,
        remoteIds: List<String> = emptyList(),
    ): List<ChatModelOption> {
        val byId = LinkedHashMap<String, ChatModelOption>()
        CURATED_MODELS.forEach { byId[it.id] = it }
        remoteIds
            .map { it.trim() }
            .filter { it.isNotEmpty() && it !in byId }
            .forEach { id ->
                val group = if (id.startsWith("sarvam", ignoreCase = true)) {
                    ChatModelProviderGroup.SARVAM
                } else {
                    ChatModelProviderGroup.TOKEN_FACTORY
                }
                byId[id] = ChatModelOption(
                    id = id,
                    displayName = id,
                    subtitle = "Available from API",
                    group = group,
                )
            }
        val cleanDefault = defaultModelId.trim()
        if (cleanDefault.isNotEmpty() && cleanDefault !in byId) {
            byId[cleanDefault] = ChatModelOption(
                id = cleanDefault,
                displayName = cleanDefault,
                subtitle = "Configured in Settings",
                group = ChatModelProviderGroup.CUSTOM,
            )
        }
        return byId.values.toList()
    }

    /**
     * Derives the OpenAI-compatible models list endpoint from a chat completions URL.
     * Example: `https://api.sarvam.ai/v2/chat/completions` -> `https://api.sarvam.ai/v2/models`.
     */
    fun modelsEndpointFor(chatCompletionsUrl: String): String? {
        val trimmed = chatCompletionsUrl.trim().trimEnd('/')
        if (!trimmed.startsWith("https://")) return null
        return when {
            trimmed.endsWith("/chat/completions", ignoreCase = true) ->
                trimmed.dropLast("/chat/completions".length) + "/models"
            trimmed.endsWith("/models", ignoreCase = true) -> trimmed
            else -> null
        }
    }

    suspend fun fetchRemoteModelIds(
        chatCompletionsUrl: String,
        apiKey: String,
    ): List<String> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) return@withContext emptyList()
        val url = modelsEndpointFor(chatCompletionsUrl) ?: return@withContext emptyList()
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $key")
                .header("api-subscription-key", key)
                .header("Accept", "application/json")
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext emptyList()
                val body = response.body.string()
                parseModelIds(body)
            }
        }.getOrDefault(emptyList())
    }

    internal fun parseModelIds(rawJson: String): List<String> {
        if (rawJson.isBlank()) return emptyList()
        return runCatching {
            val root = json.parseToJsonElement(rawJson).jsonObject
            val arr = root["data"]?.jsonArray ?: return@runCatching emptyList()
            arr.mapNotNull { elem ->
                runCatching { elem.jsonObject["id"]?.jsonPrimitive?.contentOrNull?.trim() }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() }
            }.distinct()
        }.getOrDefault(emptyList())
    }
}
