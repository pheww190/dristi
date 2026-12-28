package com.dristi.app.data.agents

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.data.settings.VoiceAgentsConfig
import com.dristi.app.domain.agents.CallAgentClient
import com.dristi.app.domain.agents.CallAttemptResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import java.net.URLEncoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Ktor client for Sarvam Voice Agents outbound telephony API.
 *
 * Verified contract (distinct from `api.sarvam.ai`!):
 * - Host: `https://apps.sarvam.ai`
 * - Endpoint: `POST /api/outbounds/v1/orgs/{org_id}/workspaces/{workspace_id}/outbounds`
 * - Auth header: `X-API-Key` (NOT `api-subscription-key`)
 * - Returns `{ attempt_id }`
 *
 * Requires user-provisioned telephony (e.g. Exotel) and deployed agent app IDs.
 */
class VoiceAgentsClient(
    private val httpClient: HttpClient = defaultHttpClient(),
    private val baseUrl: String = DEFAULT_BASE_URL,
) : CallAgentClient {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun placeCall(
        apiKey: String,
        config: VoiceAgentsConfig,
        message: String,
        language: String,
        toNumberOverride: String?,
    ): AppResult<CallAttemptResult> {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return AppResult.Failure(AppError.MissingKey)
        }
        val targetPhone = toNumberOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: config.userPhoneNumber.trim()
        val effectiveConfig = config.copy(userPhoneNumber = targetPhone)
        if (!effectiveConfig.isConfigured) {
            return AppResult.Failure(
                AppError.BadRequest(
                    "Phone numbers are not configured — add agent phone and your phone in Settings.",
                ),
            )
        }

        val normalizedBase = baseUrl.trimEnd('/')
        val org = effectiveConfig.orgId.trim()
        val ws = effectiveConfig.workspaceId.trim()
        val url = if (org.isNotEmpty() && ws.isNotEmpty()) {
            val encodedOrg = URLEncoder.encode(org, "UTF-8")
            val encodedWs = URLEncoder.encode(ws, "UTF-8")
            "$normalizedBase/api/outbounds/v1/orgs/$encodedOrg/workspaces/$encodedWs/outbounds"
        } else {
            "$normalizedBase/api/outbounds/v1/outbounds"
        }

        val payload = buildJsonObject {
            put(
                "app_config",
                buildJsonObject {
                    if (effectiveConfig.appId.isNotBlank()) {
                        put("app_id", effectiveConfig.appId.trim())
                    }
                    put("app_version", effectiveConfig.appVersion.trim().toIntOrNull() ?: 1)
                    put(
                        "connection_config",
                        buildJsonObject {
                            if (effectiveConfig.connectionId.isNotBlank()) {
                                put("connection_id", effectiveConfig.connectionId.trim())
                            }
                            put("agent_phone_number", effectiveConfig.agentPhoneNumber.trim())
                        },
                    )
                },
            )
            put(
                "user_config",
                buildJsonObject {
                    put("user_phone_number", targetPhone)
                },
            )
        }.toString()

        return try {
            val response = httpClient.post(url) {
                header(AUTH_HEADER, cleanKey)
                contentType(ContentType.Application.Json)
                setBody(payload)
            }
            val body = response.bodyAsText()
            if (response.status.value !in 200..299) {
                return AppResult.Failure(mapHttpError(response.status.value, body))
            }
            val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: return AppResult.Failure(AppError.MalformedResponse("Invalid JSON from Voice Agents outbound API"))
            val attemptId = obj["attempt_id"]?.jsonPrimitive?.contentOrNull?.trim()
                ?: obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (attemptId.isEmpty()) {
                return AppResult.Failure(AppError.MalformedResponse("Missing attempt_id from Voice Agents response"))
            }
            AppResult.Success(CallAttemptResult(attemptId = attemptId, toNumber = targetPhone))
        } catch (e: Exception) {
            AppResult.Failure(AppError.NetworkUnavailable(e.message ?: "Voice Agents call failed"))
        }
    }

    private fun mapHttpError(status: Int, body: String): AppError =
        com.dristi.app.core.error.SarvamErrorParser.mapHttpError(status, body)

    companion object {
        const val DEFAULT_BASE_URL = "https://apps.sarvam.ai"
        const val AUTH_HEADER = "X-API-Key"

        fun defaultHttpClient(): HttpClient = HttpClient(OkHttp) {
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000L
                requestTimeoutMillis = 30_000L
                socketTimeoutMillis = 30_000L
            }
        }
    }
}
