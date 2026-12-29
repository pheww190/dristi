package com.dristi.app.data.chat

import com.dristi.app.core.error.AppError
import com.dristi.app.core.log.Log
import com.dristi.app.data.settings.ApiSettings
import com.dristi.app.domain.chat.ChatEvent
import com.dristi.app.domain.chat.ChatService
import com.dristi.app.domain.tools.ToolResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

class OpenAiChatService(
    private val settingsProvider: suspend () -> ApiSettings,
    private val toolSchemasProvider: () -> List<JsonObject> = { emptyList() },
    private val toolSchemasForMessageProvider: (suspend (userText: String) -> List<JsonObject>)? = null,
    private val toolSchemasForHistoryProvider: (suspend (history: List<ChatMessage>) -> List<JsonObject>)? = null,
    private val toolExecutor: (suspend (name: String, args: JsonObject) -> ToolResult)? = null,
    private val includeTools: Boolean = false,
    private val systemPrompt: String? = null,
    private val systemPromptProvider: (() -> String?)? = null,
    private val requestSystemPromptProvider: (suspend (history: List<ChatMessage>, attachedToolNames: Set<String>) -> String?)? = null,
    private val onTurnDiagnostics: ((attachedToolNames: Set<String>, executedToolNames: List<String>) -> Unit)? = null,
    private val httpClient: HttpClient = defaultHttpClient(),
    private val json: Json = defaultJson,
    private val clock: () -> Long = System::currentTimeMillis,
    private val completionTransport: (suspend (endpoint: String, apiKey: String, payload: ChatCompletionRequest) -> TransportResult)? = null,
) : ChatService {

    constructor(
        apiSettingsFlow: Flow<ApiSettings>,
        toolSchemasProvider: () -> List<JsonObject> = { emptyList() },
        toolExecutor: (suspend (name: String, args: JsonObject) -> ToolResult)? = null,
        includeTools: Boolean = false,
        systemPrompt: String? = null,
    ) : this(
        settingsProvider = { apiSettingsFlow.first() },
        toolSchemasProvider = toolSchemasProvider,
        toolExecutor = toolExecutor,
        includeTools = includeTools,
        systemPrompt = systemPrompt,
    )

    sealed interface TransportResult {
        data class Ok(val rawBody: String) : TransportResult
        data class Error(val error: AppError) : TransportResult
    }

    override fun send(history: List<ChatMessage>): Flow<ChatEvent> = flow {
        emit(ChatEvent.Started)

        val settings = settingsProvider()
        val apiKey = settings.apiKey.trim()
        if (apiKey.isEmpty()) {
            emit(ChatEvent.Failed(AppError.MissingKey))
            return@flow
        }

        val endpoint = settings.endpointUrl.trim()
        if (!endpoint.startsWith("https://")) {
            emit(ChatEvent.Failed(AppError.NetworkUnavailable("Endpoint must use HTTPS")))
            return@flow
        }

        val model = settings.model.trim()
        if (model.isEmpty()) {
            emit(ChatEvent.Failed(AppError.NotFound(null)))
            return@flow
        }

        val tools = if (includeTools) {
            val latestUserText = history.lastOrNull { it.role == Role.USER }?.text.orEmpty()
            val resolved = when {
                toolSchemasForHistoryProvider != null && latestUserText.isNotBlank() ->
                    runCatching { toolSchemasForHistoryProvider.invoke(history) }
                        .getOrElse { toolSchemasProvider() }
                toolSchemasForMessageProvider != null && latestUserText.isNotBlank() ->
                    runCatching { toolSchemasForMessageProvider.invoke(latestUserText) }
                        .getOrElse { toolSchemasProvider() }
                else -> toolSchemasProvider()
            }
            resolved.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val attachedToolNames: Set<String> = tools.orEmpty().mapNotNull { schema ->
            (schema["function"] as? JsonObject)?.get("name")
                ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
        }.toSet()
        val builtRequest = buildRequestWithImages(history = history, model = model)
        val workingMessages = builtRequest.request.messages.toMutableList()
        val imageDataUrlsByIndex = builtRequest.imageDataUrlsByIndex.toMutableMap()
        if (requestSystemPromptProvider != null) {
            val dynamicPrompt = runCatching { requestSystemPromptProvider.invoke(history, attachedToolNames) }
                .getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            if (dynamicPrompt != null) {
                if (workingMessages.isNotEmpty() && workingMessages.first().role == "system") {
                    workingMessages[0] = ChatCompletionMessage(role = "system", content = dynamicPrompt)
                } else {
                    workingMessages.add(0, ChatCompletionMessage(role = "system", content = dynamicPrompt))
                    val shifted = imageDataUrlsByIndex.entries.associate { (k, v) -> (k + 1) to v }
                    imageDataUrlsByIndex.clear()
                    imageDataUrlsByIndex.putAll(shifted)
                }
            }
        }
        val collectedReasoning = mutableListOf<String>()
        val collectedToolCalls = mutableListOf<ToolCallRecord>()

        var iteration = 0
        while (iteration <= MAX_TOOL_ITERATIONS) {
            val requestPayload = ChatCompletionRequest(
                model = model,
                messages = workingMessages.toList(),
                stream = false,
                tools = tools,
            )

            val transportResult = executeTransport(
                endpoint = endpoint,
                apiKey = apiKey,
                model = model,
                payload = requestPayload,
                imageDataUrlsByIndex = imageDataUrlsByIndex,
            )
            val rawBody = when (transportResult) {
                is TransportResult.Ok -> transportResult.rawBody
                is TransportResult.Error -> {
                    emit(
                        ChatEvent.Failed(
                            error = transportResult.error,
                            reasoning = collectedReasoning.joinToString("\n\n").ifBlank { null },
                            toolCalls = collectedToolCalls.toList(),
                        ),
                    )
                    return@flow
                }
            }

            val parsed = try {
                json.decodeFromString<ChatCompletionResponse>(rawBody)
            } catch (e: SerializationException) {
                emit(
                    ChatEvent.Failed(
                        error = AppError.MalformedResponse(e.message),
                        reasoning = collectedReasoning.joinToString("\n\n").ifBlank { null },
                        toolCalls = collectedToolCalls.toList(),
                    ),
                )
                return@flow
            }

            val assistantMessage = parsed.choices.firstOrNull()?.message
            if (assistantMessage == null) {
                emit(
                    ChatEvent.Failed(
                        error = AppError.MalformedResponse("Response contained no assistant message"),
                        reasoning = collectedReasoning.joinToString("\n\n").ifBlank { null },
                        toolCalls = collectedToolCalls.toList(),
                    ),
                )
                return@flow
            }

            val extracted = extractReasoning(
                rawContent = assistantMessage.content,
                reasoningField = assistantMessage.reasoningContent,
            )
            if (!extracted.reasoning.isNullOrBlank()) {
                collectedReasoning += extracted.reasoning
                emit(ChatEvent.Thinking(collectedReasoning.joinToString("\n\n")))
            }

            val requestedCalls = assistantMessage.toolCalls.orEmpty()
            if (requestedCalls.isEmpty() || toolExecutor == null || iteration == MAX_TOOL_ITERATIONS) {
                val finalText = extracted.content.trim()
                if (finalText.isEmpty()) {
                    onTurnDiagnostics?.invoke(attachedToolNames, collectedToolCalls.map { it.toolName })
                    emit(
                        ChatEvent.Failed(
                            error = AppError.MalformedResponse(
                                if (requestedCalls.isNotEmpty() && iteration == MAX_TOOL_ITERATIONS) {
                                    "Tool call limit reached without final response"
                                } else {
                                    "Response contained no assistant text"
                                },
                            ),
                            reasoning = collectedReasoning.joinToString("\n\n").ifBlank { null },
                            toolCalls = collectedToolCalls.toList(),
                        ),
                    )
                } else {
                    onTurnDiagnostics?.invoke(attachedToolNames, collectedToolCalls.map { it.toolName })
                    emit(
                        ChatEvent.Completed(
                            text = finalText,
                            reasoning = collectedReasoning.joinToString("\n\n").ifBlank { null },
                            toolCalls = collectedToolCalls.toList(),
                        ),
                    )
                }
                return@flow
            }

            // Normalize tool_call IDs once so assistant.tool_calls and role="tool" always match.
            val normalizedCalls = requestedCalls.map { call ->
                val resolvedId = call.id.ifBlank { "call_${UUID.randomUUID().toString().take(8)}" }
                call.copy(
                    id = resolvedId,
                    type = call.type.ifBlank { "function" },
                    function = call.function.copy(
                        name = call.function.name.trim(),
                        arguments = call.function.arguments.trim().ifEmpty { "{}" },
                    ),
                )
            }

            // Append assistant message with tool_calls (preserving reasoning_content when provided).
            workingMessages += ChatCompletionMessage(
                role = "assistant",
                content = extracted.content.ifBlank { null },
                reasoningContent = assistantMessage.reasoningContent?.takeIf { it.isNotBlank() },
                toolCalls = normalizedCalls,
            )

            for (call in normalizedCalls) {
                val callId = call.id
                val toolName = call.function.name
                val argsJson = call.function.arguments

                emit(
                    ChatEvent.ToolCallStarted(
                        callId = callId,
                        toolName = toolName,
                        argumentsJson = argsJson,
                    ),
                )

                val startedAt = clock()
                val toolResult = runSingleTool(toolName, argsJson, toolExecutor)
                val durationMs = (clock() - startedAt).coerceAtLeast(0L)

                val record = toToolCallRecord(
                    callId = callId,
                    toolName = toolName,
                    argumentsJson = argsJson,
                    result = toolResult,
                    durationMs = durationMs,
                    orderIndex = collectedToolCalls.size,
                    createdAt = startedAt,
                )
                collectedToolCalls += record
                emit(ChatEvent.ToolCallCompleted(record))

                workingMessages += ChatCompletionMessage(
                    role = "tool",
                    toolCallId = callId,
                    content = record.resultText,
                )
            }

            iteration++
        }
    }

    private suspend fun executeTransport(
        endpoint: String,
        apiKey: String,
        model: String,
        payload: ChatCompletionRequest,
        imageDataUrlsByIndex: Map<Int, List<String>> = emptyMap(),
    ): TransportResult {
        val custom = completionTransport
        if (custom != null) {
            return custom(endpoint, apiKey, payload)
        }
        return try {
            val response = httpClient.post(endpoint) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                if (imageDataUrlsByIndex.isNotEmpty()) {
                    setBody(encodeMultimodalRequestJson(payload, imageDataUrlsByIndex, json))
                } else {
                    setBody(payload)
                }
            }
            val requestId = response.headers["x-request-id"] ?: response.headers["request-id"]
            val retryAfter = response.headers[HttpHeaders.RetryAfter]?.trim()?.toIntOrNull()
            val rawBody = response.bodyAsText()
            if (response.status.value in 200..299) {
                TransportResult.Ok(rawBody)
            } else {
                val snippet = rawBody.replace(Regex("\\s+"), " ").trim().take(500)
                Log.w(TAG, "Chat request failed with HTTP ${response.status.value}: $snippet")
                TransportResult.Error(
                    mapHttpError(
                        status = response.status,
                        model = model,
                        requestId = requestId,
                        retryAfterSeconds = retryAfter,
                    ),
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: HttpRequestTimeoutException) {
            TransportResult.Error(AppError.Timeout)
        } catch (_: SocketTimeoutException) {
            TransportResult.Error(AppError.Timeout)
        } catch (e: IOException) {
            Log.w(TAG, "Network error: ${e.message}")
            TransportResult.Error(AppError.NetworkUnavailable(e.message ?: e.javaClass.simpleName))
        } catch (e: SerializationException) {
            Log.w(TAG, "Serialization error: ${e.message}")
            TransportResult.Error(AppError.MalformedResponse(e.message))
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected chat error: ${e.message}", e)
            TransportResult.Error(AppError.NetworkUnavailable(e.message ?: e.javaClass.simpleName))
        }
    }

    private suspend fun runSingleTool(
        toolName: String,
        argsJson: String,
        executor: suspend (name: String, args: JsonObject) -> ToolResult,
    ): ToolResult {
        val parsedArgs = try {
            val element = json.parseToJsonElement(argsJson)
            element as? JsonObject
                ?: return ToolResult.Failure(
                    AppError.InvalidArguments(toolName, "Tool arguments must be a JSON object"),
                )
        } catch (e: Exception) {
            return ToolResult.Failure(
                AppError.InvalidArguments(toolName, "Invalid JSON arguments: ${e.message ?: "parse error"}"),
            )
        }
        return executor(toolName, parsedArgs)
    }

    internal data class BuiltRequest(
        val request: ChatCompletionRequest,
        val imageDataUrlsByIndex: Map<Int, List<String>>,
    )

    internal fun buildRequestWithImages(history: List<ChatMessage>, model: String): BuiltRequest {
        val imageDataUrlsByIndex = mutableMapOf<Int, List<String>>()
        val messages = buildList {
            val activePrompt = systemPromptProvider?.invoke() ?: systemPrompt
            activePrompt?.trim()?.takeIf { it.isNotEmpty() }?.let { prompt ->
                add(ChatCompletionMessage(role = "system", content = prompt))
            }
            history
                .filter { it.status != MessageStatus.ERROR && it.text.isNotBlank() && it.role != Role.TOOL }
                .forEach { msg ->
                    val idx = size
                    if (msg.role == Role.USER && msg.imageDataUrls.isNotEmpty()) {
                        imageDataUrlsByIndex[idx] = msg.imageDataUrls
                    }
                    add(
                        ChatCompletionMessage(
                            role = when (msg.role) {
                                Role.USER -> "user"
                                Role.ASSISTANT -> "assistant"
                                Role.TOOL -> "tool"
                            },
                            content = msg.text,
                        ),
                    )
                }
        }
        val schemas = if (includeTools) toolSchemasProvider().takeIf { it.isNotEmpty() } else null
        return BuiltRequest(
            request = ChatCompletionRequest(
                model = model,
                messages = messages,
                stream = false,
                tools = schemas,
            ),
            imageDataUrlsByIndex = imageDataUrlsByIndex,
        )
    }

    internal fun buildRequest(history: List<ChatMessage>, model: String): ChatCompletionRequest =
        buildRequestWithImages(history = history, model = model).request

    internal fun parseSuccess(rawBody: String): ChatEvent {
        return try {
            val parsed = json.decodeFromString<ChatCompletionResponse>(rawBody)
            val msg = parsed.choices.firstOrNull()?.message
            val extracted = extractReasoning(msg?.content, msg?.reasoningContent)
            val content = extracted.content.trim()
            if (content.isEmpty()) {
                ChatEvent.Failed(AppError.MalformedResponse("Response contained no assistant text"))
            } else {
                ChatEvent.Completed(text = content, reasoning = extracted.reasoning)
            }
        } catch (e: SerializationException) {
            ChatEvent.Failed(AppError.MalformedResponse(e.message))
        }
    }

    companion object {
        private const val TAG = "OpenAiChatService"
        private const val MAX_TOOL_ITERATIONS = 5
        private val thinkBlockRegex = Regex("(?is)<think>(.*?)</think>")

        internal val defaultJson = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

        /**
         * Encodes a chat completion request with OpenAI-compatible `image_url` content parts
         * for messages carrying local image data URLs. Keeps [ChatCompletionMessage.content]
         * as a plain string everywhere else.
         */
        internal fun encodeMultimodalRequestJson(
            payload: ChatCompletionRequest,
            imageDataUrlsByIndex: Map<Int, List<String>>,
            codec: Json = defaultJson,
        ): String {
            val base = codec.encodeToJsonElement(ChatCompletionRequest.serializer(), payload).jsonObject
            val rawMessages = base["messages"]?.jsonArray ?: return base.toString()
            val updatedMessages = buildJsonArray {
                rawMessages.forEachIndexed { idx, elem ->
                    val urls = imageDataUrlsByIndex[idx]
                    val msgObj = elem.jsonObject
                    if (urls.isNullOrEmpty()) {
                        add(msgObj)
                    } else {
                        val text = msgObj["content"]?.let {
                            (it as? kotlinx.serialization.json.JsonPrimitive)?.content
                        }.orEmpty()
                        val parts = buildJsonArray {
                            if (text.isNotBlank()) {
                                add(
                                    buildJsonObject {
                                        put("type", "text")
                                        put("text", text)
                                    },
                                )
                            }
                            urls.forEach { url ->
                                add(
                                    buildJsonObject {
                                        put("type", "image_url")
                                        put(
                                            "image_url",
                                            buildJsonObject { put("url", url) },
                                        )
                                    },
                                )
                            }
                        }
                        add(
                            buildJsonObject {
                                msgObj.forEach { (k, v) ->
                                    if (k != "content") put(k, v)
                                }
                                put("content", parts)
                            },
                        )
                    }
                }
            }
            val result = buildJsonObject {
                base.forEach { (k, v) ->
                    if (k != "messages") put(k, v)
                }
                put("messages", updatedMessages)
                if (ChatModelCatalog.needsLowReasoningEffortForVision(payload.model) && "reasoning_effort" !in base) {
                    put("reasoning_effort", "low")
                }
            }
            return result.toString()
        }

        internal data class ExtractedReasoning(
            val content: String,
            val reasoning: String?,
        )

        internal fun extractReasoning(
            rawContent: String?,
            reasoningField: String?,
        ): ExtractedReasoning {
            val parts = mutableListOf<String>()
            val fieldClean = reasoningField?.trim().orEmpty()
            if (fieldClean.isNotEmpty()) {
                parts += fieldClean
            }
            val raw = rawContent.orEmpty()
            val matches = thinkBlockRegex.findAll(raw)
            for (match in matches) {
                val inner = match.groupValues[1].trim()
                if (inner.isNotEmpty()) {
                    parts += inner
                }
            }
            val cleanedContent = raw.replace(thinkBlockRegex, "").trim()
            return ExtractedReasoning(
                content = cleanedContent,
                reasoning = parts.joinToString("\n\n").ifBlank { null },
            )
        }

        private fun toToolCallRecord(
            callId: String,
            toolName: String,
            argumentsJson: String,
            result: ToolResult,
            durationMs: Long,
            orderIndex: Int,
            createdAt: Long,
        ): ToolCallRecord = when (result) {
            is ToolResult.Success -> ToolCallRecord(
                id = UUID.randomUUID().toString(),
                callId = callId,
                toolName = toolName,
                argumentsJson = argumentsJson,
                resultText = result.text,
                status = ToolCallStatus.SUCCESS,
                errorCode = null,
                durationMs = durationMs,
                orderIndex = orderIndex,
                createdAt = createdAt,
            )
            is ToolResult.Failure -> {
                val (status, code, message) = describeToolError(result.error)
                ToolCallRecord(
                    id = UUID.randomUUID().toString(),
                    callId = callId,
                    toolName = toolName,
                    argumentsJson = argumentsJson,
                    resultText = message,
                    status = status,
                    errorCode = code,
                    durationMs = durationMs,
                    orderIndex = orderIndex,
                    createdAt = createdAt,
                )
            }
        }

        private fun describeToolError(error: AppError): Triple<ToolCallStatus, String, String> = when (error) {
            is AppError.PermissionDenied -> Triple(
                ToolCallStatus.PERMISSION_DENIED,
                "permission_denied",
                "Permission denied: ${error.permission}",
            )
            is AppError.SpecialAccessMissing -> Triple(
                ToolCallStatus.PERMISSION_DENIED,
                "special_access_missing",
                "Special access required: ${error.access.name}",
            )
            is AppError.InvalidArguments -> Triple(
                ToolCallStatus.FAILED,
                "invalid_arguments",
                "Invalid arguments for ${error.tool}: ${error.detail}",
            )
            is AppError.ToolFailed -> Triple(
                ToolCallStatus.FAILED,
                "tool_failed",
                "${error.tool} failed: ${error.reason}",
            )
            else -> Triple(
                ToolCallStatus.FAILED,
                "error",
                error.toString(),
            )
        }

        internal fun mapHttpError(
            status: HttpStatusCode,
            model: String,
            requestId: String?,
            retryAfterSeconds: Int?,
        ): AppError = when (status.value) {
            401, 403 -> AppError.InvalidKey
            402 -> AppError.InsufficientCredits
            429 -> AppError.RateLimited(retryAfterSeconds)
            400, 422 -> AppError.BadRequest(requestId)
            404 -> AppError.NotFound(model)
            in 500..599 -> AppError.ServerError(status.value, requestId)
            else -> AppError.ServerError(status.value, requestId)
        }

        fun defaultHttpClient(): HttpClient = HttpClient(OkHttp) {
            install(ContentNegotiation) {
                json(defaultJson)
            }
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                requestTimeoutMillis = 60_000
                socketTimeoutMillis = 60_000
            }
        }
    }
}

@Serializable
data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatCompletionMessage>,
    val stream: Boolean = false,
    val tools: List<JsonObject>? = null,
    @SerialName("max_tokens") val maxTokens: Int? = null,
)

@Serializable
data class ChatCompletionMessage(
    val role: String,
    val content: String? = null,
    @SerialName("reasoning_content") val reasoningContent: String? = null,
    @SerialName("tool_calls") val toolCalls: List<ChatToolCall>? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
    val name: String? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ChatToolCall(
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val id: String = "",
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val type: String = "function",
    val function: ChatToolCallFunction,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ChatToolCallFunction(
    val name: String,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val arguments: String = "{}",
)

@Serializable
data class ChatCompletionResponse(
    val id: String? = null,
    val choices: List<ChatCompletionChoice> = emptyList(),
)

@Serializable
data class ChatCompletionChoice(
    val index: Int = 0,
    val message: ChatCompletionMessage? = null,
    @SerialName("finish_reason") val finishReason: String? = null,
)
