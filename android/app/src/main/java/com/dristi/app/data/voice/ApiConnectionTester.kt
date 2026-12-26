package com.dristi.app.data.voice

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.data.chat.ChatCompletionMessage
import com.dristi.app.data.chat.ChatCompletionRequest
import com.dristi.app.data.chat.OpenAiChatService
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException

/**
 * Verifies the user's BYOK Sarvam API key and configured endpoint with a minimal
 * chat completions ping. Never logs the API key.
 */
class ApiConnectionTester(
    private val httpClient: HttpClient = OpenAiChatService.defaultHttpClient(),
) {
    suspend fun testConnection(
        apiKey: String,
        endpointUrl: String = SarvamVoiceConfig.LLM_ENDPOINT_URL,
        model: String = SarvamVoiceConfig.VOICE_LLM_MODEL,
    ): AppResult<String> {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return AppResult.Failure(AppError.MissingKey)
        }
        val endpoint = endpointUrl.trim()
        if (!endpoint.startsWith("https://")) {
            return AppResult.Failure(AppError.NetworkUnavailable("Endpoint must use HTTPS"))
        }
        val trimmedModel = model.trim().ifEmpty { SarvamVoiceConfig.VOICE_LLM_MODEL }

        return try {
            val response = httpClient.post(endpoint) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                header(HttpHeaders.Authorization, "Bearer $trimmedKey")
                setBody(
                    ChatCompletionRequest(
                        model = trimmedModel,
                        messages = listOf(ChatCompletionMessage(role = "user", content = "ping")),
                        stream = false,
                        tools = null,
                        maxTokens = 1,
                    ),
                )
            }
            if (response.status.value in 200..299) {
                AppResult.Success(trimmedModel)
            } else {
                val requestId = response.headers["x-request-id"] ?: response.headers["request-id"]
                val retryAfter = response.headers[HttpHeaders.RetryAfter]?.trim()?.toIntOrNull()
                AppResult.Failure(
                    OpenAiChatService.mapHttpError(
                        status = response.status,
                        model = trimmedModel,
                        requestId = requestId,
                        retryAfterSeconds = retryAfter,
                    ),
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: HttpRequestTimeoutException) {
            AppResult.Failure(AppError.Timeout)
        } catch (_: SocketTimeoutException) {
            AppResult.Failure(AppError.Timeout)
        } catch (e: IOException) {
            AppResult.Failure(AppError.NetworkUnavailable(e.message ?: e.javaClass.simpleName))
        } catch (e: Exception) {
            AppResult.Failure(AppError.NetworkUnavailable(e.message ?: e.javaClass.simpleName))
        }
    }
}
