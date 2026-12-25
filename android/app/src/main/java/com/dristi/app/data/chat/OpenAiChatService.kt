package com.dristi.app.data.chat

import com.dristi.app.core.error.DristiError
import com.dristi.app.core.log.Log
import com.dristi.app.data.settings.ApiSettings
import com.dristi.app.domain.chat.ChatEvent
import com.dristi.app.domain.chat.ChatService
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.net.SocketTimeoutException

class OpenAiChatService(
    private val settingsProvider: suspend () -> ApiSettings,
    private val toolSchemasProvider: () -> List<JsonObject> = { emptyList() },
    private val includeTools: Boolean = false,
    private val httpClient: HttpClient = defaultHttpClient(),
    private val json: Json = defaultJson,
) : ChatService {

    constructor(
        apiSettingsFlow: Flow<ApiSettings>,
        toolSchemasProvider: () -> List<JsonObject> = { emptyList() },
        includeTools: Boolean = false,
    ) : this(
        settingsProvider = { apiSettingsFlow.first() },
        toolSchemasProvider = toolSchemasProvider,
        includeTools = includeTools,
    )

    override fun send(history: List<ChatMessage>): Flow<ChatEvent> = flow {
        emit(ChatEvent.Started)

        val settings = settingsProvider()
        val apiKey = settings.apiKey.trim()
        if (apiKey.isEmpty()) {
            emit(ChatEvent.Failed(DristiError.MissingKey))
            return@flow
        }

        val endpoint = settings.endpointUrl.trim()
        if (!endpoint.startsWith("https://")) {
            emit(ChatEvent.Failed(DristiError.NetworkUnavailable("Endpoint must use HTTPS")))
            return@flow
        }

        val model = settings.model.trim()
        if (model.isEmpty()) {
            emit(ChatEvent.Failed(DristiError.NotFound(null)))
            return@flow
        }

        val requestPayload = buildRequest(history = history, model = model)

        try {
            val response = httpClient.post(endpoint) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(requestPayload)
            }

            val requestId = response.headers["x-request-id"] ?: response.headers["request-id"]
            val retryAfter = response.headers[HttpHeaders.RetryAfter]?.trim()?.toIntOrNull()
            val rawBody = response.bodyAsText()

            if (response.status.value in 200..299) {
                emit(parseSuccess(rawBody))
            } else {
                Log.w(TAG, "Chat request failed with HTTP ${response.status.value}")
                emit(
                    ChatEvent.Failed(
                        mapHttpError(
                            status = response.status,
                            model = model,
                            requestId = requestId,
                            retryAfterSeconds = retryAfter,
                        ),
                    ),
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: HttpRequestTimeoutException) {
            emit(ChatEvent.Failed(DristiError.Timeout))
        } catch (_: SocketTimeoutException) {
            emit(ChatEvent.Failed(DristiError.Timeout))
        } catch (e: IOException) {
            Log.w(TAG, "Network error: ${e.message}")
            emit(ChatEvent.Failed(DristiError.NetworkUnavailable(e.message ?: e.javaClass.simpleName)))
        } catch (e: SerializationException) {
            Log.w(TAG, "Serialization error: ${e.message}")
            emit(ChatEvent.Failed(DristiError.MalformedResponse(e.message)))
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected chat error: ${e.message}", e)
            emit(ChatEvent.Failed(DristiError.NetworkUnavailable(e.message ?: e.javaClass.simpleName)))
        }
    }

    internal fun buildRequest(history: List<ChatMessage>, model: String): ChatCompletionRequest {
        val messages = history
            .filter { it.status != MessageStatus.ERROR && it.text.isNotBlank() }
            .map { msg ->
                ChatCompletionMessage(
                    role = when (msg.role) {
                        Role.USER -> "user"
                        Role.ASSISTANT -> "assistant"
                        Role.TOOL -> "tool"
                    },
                    content = msg.text,
                )
            }
        val schemas = if (includeTools) toolSchemasProvider().takeIf { it.isNotEmpty() } else null
        return ChatCompletionRequest(
            model = model,
            messages = messages,
            stream = false,
            tools = schemas,
        )
    }

    internal fun parseSuccess(rawBody: String): ChatEvent {
        return try {
            val parsed = json.decodeFromString<ChatCompletionResponse>(rawBody)
            val content = parsed.choices.firstOrNull()?.message?.content?.trim()
            if (content.isNullOrEmpty()) {
                ChatEvent.Failed(DristiError.MalformedResponse("Response contained no assistant text"))
            } else {
                ChatEvent.Completed(content)
            }
        } catch (e: SerializationException) {
            ChatEvent.Failed(DristiError.MalformedResponse(e.message))
        }
    }

    companion object {
        private const val TAG = "OpenAiChatService"

        internal val defaultJson = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

        internal fun mapHttpError(
            status: HttpStatusCode,
            model: String,
            requestId: String?,
            retryAfterSeconds: Int?,
        ): DristiError = when (status.value) {
            401, 403 -> DristiError.InvalidKey
            429 -> DristiError.RateLimited(retryAfterSeconds)
            400, 422 -> DristiError.BadRequest(requestId)
            404 -> DristiError.NotFound(model)
            in 500..599 -> DristiError.ServerError(status.value, requestId)
            else -> DristiError.ServerError(status.value, requestId)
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
)

@Serializable
data class ChatCompletionMessage(
    val role: String,
    val content: String? = null,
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
