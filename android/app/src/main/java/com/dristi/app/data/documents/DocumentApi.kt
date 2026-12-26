package com.dristi.app.data.documents

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class DocumentJobSubmission(
    val jobId: String,
)

data class DocumentJobStatus(
    val jobId: String,
    val status: String,
    val error: String? = null,
    val pageCount: Int? = null,
) {
    val isTerminalSuccess: Boolean
        get() = status.equals("completed", ignoreCase = true) ||
            status.equals("partially_completed", ignoreCase = true)

    val isTerminalFailure: Boolean
        get() = status.equals("failed", ignoreCase = true) ||
            status.equals("rejected", ignoreCase = true)
}

data class DocumentParseResult(
    val jobId: String,
    val markdown: String,
    val pageCount: Int? = null,
)

data class DocumentExtractResult(
    val jobId: String,
    val extractedJson: String,
)

/**
 * Ktor client for Sarvam Document AI REST endpoints (`docs.sarvam.ai`).
 *
 * Important verified API contract details:
 * - Auth header: `api-subscription-key`
 * - Parse multipart field `output_format` MUST be `"md"` (NOT `"markdown"`, which returns HTTP 400).
 * - Language field MUST be `"language"` (NOT `"language_code"`).
 */
class DocumentApi(
    private val httpClient: HttpClient = defaultHttpClient(),
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val pollDelayMs: Long = DEFAULT_POLL_DELAY_MS,
    private val maxPollAttempts: Int = DEFAULT_MAX_POLL_ATTEMPTS,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun submitParseJob(
        apiKey: String,
        file: File,
        mimeType: String,
        language: String,
        idempotencyKey: String? = null,
    ): AppResult<DocumentJobSubmission> = submitParseBytes(
        apiKey = apiKey,
        fileName = file.name,
        bytes = file.readBytes(),
        mimeType = mimeType,
        language = language,
        idempotencyKey = idempotencyKey,
    )

    suspend fun submitParseBytes(
        apiKey: String,
        fileName: String,
        bytes: ByteArray,
        mimeType: String,
        language: String,
        idempotencyKey: String? = null,
    ): AppResult<DocumentJobSubmission> {
        val key = apiKey.trim()
        if (key.isEmpty()) return AppResult.Failure(AppError.MissingKey)
        val safeLang = language.trim().ifBlank { "en-IN" }

        return try {
            val response = httpClient.submitFormWithBinaryData(
                url = "$baseUrl/doc-ai/v1/job/parse",
                formData = formData {
                    append("language", safeLang)
                    // Sarvam Document AI requires output_format="md" (sending "markdown" returns HTTP 400).
                    append("output_format", OUTPUT_FORMAT_MD)
                    append(
                        "file",
                        bytes,
                        Headers.build {
                            append(HttpHeaders.ContentType, mimeType.ifBlank { "application/octet-stream" })
                            append(HttpHeaders.ContentDisposition, "filename=\"$fileName\"")
                        },
                    )
                },
            ) {
                header(AUTH_HEADER, key)
                if (!idempotencyKey.isNullOrBlank()) {
                    header(IDEMPOTENCY_HEADER, idempotencyKey)
                }
            }
            handleJobSubmissionResponse(response)
        } catch (e: Exception) {
            AppResult.Failure(AppError.NetworkUnavailable(e.message ?: "Document upload failed"))
        }
    }

    suspend fun submitExtractJob(
        apiKey: String,
        file: File,
        mimeType: String,
        language: String,
        schemaJson: String,
        idempotencyKey: String? = null,
    ): AppResult<DocumentJobSubmission> = submitExtractBytes(
        apiKey = apiKey,
        fileName = file.name,
        bytes = file.readBytes(),
        mimeType = mimeType,
        language = language,
        schemaJson = schemaJson,
        idempotencyKey = idempotencyKey,
    )

    suspend fun submitExtractBytes(
        apiKey: String,
        fileName: String,
        bytes: ByteArray,
        mimeType: String,
        language: String,
        schemaJson: String,
        idempotencyKey: String? = null,
    ): AppResult<DocumentJobSubmission> {
        val key = apiKey.trim()
        if (key.isEmpty()) return AppResult.Failure(AppError.MissingKey)
        val safeLang = language.trim().ifBlank { "en-IN" }

        return try {
            val response = httpClient.submitFormWithBinaryData(
                url = "$baseUrl/doc-ai/v1/job/extract",
                formData = formData {
                    append("language", safeLang)
                    append("schema", schemaJson)
                    append(
                        "file",
                        bytes,
                        Headers.build {
                            append(HttpHeaders.ContentType, mimeType.ifBlank { "application/octet-stream" })
                            append(HttpHeaders.ContentDisposition, "filename=\"$fileName\"")
                        },
                    )
                },
            ) {
                header(AUTH_HEADER, key)
                if (!idempotencyKey.isNullOrBlank()) {
                    header(IDEMPOTENCY_HEADER, idempotencyKey)
                }
            }
            handleJobSubmissionResponse(response)
        } catch (e: Exception) {
            AppResult.Failure(AppError.NetworkUnavailable(e.message ?: "Document extract upload failed"))
        }
    }

    suspend fun getJobStatus(
        apiKey: String,
        jobId: String,
    ): AppResult<DocumentJobStatus> {
        val key = apiKey.trim()
        if (key.isEmpty()) return AppResult.Failure(AppError.MissingKey)
        return try {
            val response = httpClient.get("$baseUrl/doc-ai/v1/job/$jobId/status") {
                header(AUTH_HEADER, key)
            }
            val body = response.bodyAsText()
            if (response.status != HttpStatusCode.OK && response.status != HttpStatusCode.Accepted) {
                return AppResult.Failure(mapHttpError(response.status.value, body))
            }
            val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: return AppResult.Failure(AppError.MalformedResponse("Invalid status JSON"))
            val status = obj["status"]?.jsonPrimitive?.contentOrNull
                ?: obj["job_state"]?.jsonPrimitive?.contentOrNull
                ?: "processing"
            val error = obj["error"]?.jsonPrimitive?.contentOrNull
                ?: obj["message"]?.jsonPrimitive?.contentOrNull
            val pages = obj["page_count"]?.jsonPrimitive?.intOrNull
                ?: obj["total_pages"]?.jsonPrimitive?.intOrNull
            AppResult.Success(
                DocumentJobStatus(
                    jobId = jobId,
                    status = status,
                    error = error,
                    pageCount = pages,
                ),
            )
        } catch (e: Exception) {
            AppResult.Failure(AppError.NetworkUnavailable(e.message ?: "Status check failed"))
        }
    }

    suspend fun getJobResults(
        apiKey: String,
        jobId: String,
    ): AppResult<String> {
        val key = apiKey.trim()
        if (key.isEmpty()) return AppResult.Failure(AppError.MissingKey)
        return try {
            val response = httpClient.get("$baseUrl/doc-ai/v1/job/$jobId/results") {
                header(AUTH_HEADER, key)
            }
            val body = response.bodyAsText()
            if (response.status != HttpStatusCode.OK) {
                return AppResult.Failure(mapHttpError(response.status.value, body))
            }
            AppResult.Success(body)
        } catch (e: Exception) {
            AppResult.Failure(AppError.NetworkUnavailable(e.message ?: "Failed to fetch results"))
        }
    }

    suspend fun pollUntilTerminal(
        apiKey: String,
        jobId: String,
        onStatus: suspend (DocumentJobStatus) -> Unit = {},
    ): AppResult<DocumentJobStatus> {
        repeat(maxPollAttempts) { attempt ->
            when (val statusRes = getJobStatus(apiKey, jobId)) {
                is AppResult.Failure -> return statusRes
                is AppResult.Success -> {
                    val status = statusRes.value
                    onStatus(status)
                    if (status.isTerminalSuccess) return AppResult.Success(status)
                    if (status.isTerminalFailure) {
                        return AppResult.Failure(
                            AppError.ServerError(
                                status = 500,
                                requestId = status.error ?: "Document job ${status.status}",
                            ),
                        )
                    }
                }
            }
            // Mild backoff from pollDelayMs up to 5 s.
            val delayForAttempt = (pollDelayMs + attempt * 250L).coerceAtMost(5_000L)
            if (delayForAttempt > 0L) delay(delayForAttempt)
        }
        return AppResult.Failure(AppError.Timeout)
    }

    fun extractMarkdownFromResults(rawJson: String): Pair<String, Int?> {
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return rawJson to null
        if (root is JsonObject) {
            val directMd = root["markdown"]?.jsonPrimitive?.contentOrNull
                ?: root["content"]?.jsonPrimitive?.contentOrNull
                ?: root["text"]?.jsonPrimitive?.contentOrNull
            val pageCount = root["page_count"]?.jsonPrimitive?.intOrNull
                ?: (root["pages"] as? JsonArray)?.size
            if (!directMd.isNullOrBlank()) {
                return directMd to pageCount
            }
            val pagesArray = root["pages"] as? JsonArray
            if (pagesArray != null) {
                val joined = pagesArray.mapNotNull { pageEl ->
                    val pageObj = pageEl as? JsonObject ?: return@mapNotNull null
                    pageObj["markdown"]?.jsonPrimitive?.contentOrNull
                        ?: pageObj["content"]?.jsonPrimitive?.contentOrNull
                        ?: pageObj["text"]?.jsonPrimitive?.contentOrNull
                }.joinToString("\n\n---\n\n")
                if (joined.isNotBlank()) {
                    return joined to pagesArray.size
                }
            }
            val resultObj = root["result"] ?: root["data"]
            if (resultObj is JsonObject) {
                val nested = extractMarkdownFromResults(resultObj.toString())
                if (nested.first.isNotBlank()) return nested
            }
            return rawJson to pageCount
        }
        return rawJson to null
    }

    private suspend fun handleJobSubmissionResponse(response: HttpResponse): AppResult<DocumentJobSubmission> {
        val body = response.bodyAsText()
        if (response.status.value !in 200..299) {
            return AppResult.Failure(mapHttpError(response.status.value, body))
        }
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return AppResult.Failure(AppError.MalformedResponse("Invalid submit response JSON"))
        val jobId = obj["job_id"]?.jsonPrimitive?.contentOrNull
            ?: obj["id"]?.jsonPrimitive?.contentOrNull
            ?: return AppResult.Failure(AppError.MalformedResponse("Response missing job_id"))
        return AppResult.Success(DocumentJobSubmission(jobId = jobId))
    }

    private fun mapHttpError(status: Int, body: String): AppError = when (status) {
        401, 403 -> AppError.InvalidKey
        402 -> AppError.InsufficientCredits
        429 -> AppError.RateLimited(null)
        400, 422 -> AppError.BadRequest(extractErrorMessage(body))
        404 -> AppError.NotFound(extractErrorMessage(body))
        else -> AppError.ServerError(status, extractErrorMessage(body))
    }

    private fun extractErrorMessage(body: String): String? =
        runCatching {
            val obj = json.parseToJsonElement(body).jsonObject
            obj["message"]?.jsonPrimitive?.contentOrNull
                ?: obj["error"]?.jsonPrimitive?.contentOrNull
                ?: obj["detail"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()?.take(160)

    companion object {
        const val DEFAULT_BASE_URL = "https://api.sarvam.ai"
        const val AUTH_HEADER = "api-subscription-key"
        const val IDEMPOTENCY_HEADER = "Idempotency-Key"
        const val OUTPUT_FORMAT_MD = "md"
        const val DEFAULT_POLL_DELAY_MS = 2_500L
        const val DEFAULT_MAX_POLL_ATTEMPTS = 40

        fun defaultHttpClient(): HttpClient = HttpClient(OkHttp) {
            install(HttpTimeout) {
                connectTimeoutMillis = 20_000L
                requestTimeoutMillis = 60_000L
                socketTimeoutMillis = 60_000L
            }
        }
    }
}
