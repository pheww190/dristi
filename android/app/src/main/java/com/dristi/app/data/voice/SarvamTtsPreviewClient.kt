package com.dristi.app.data.voice

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.core.log.Log
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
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

/**
 * Fetches a single short MP3 preview clip from Sarvam REST TTS (`POST https://api.sarvam.ai/text-to-speech`).
 * Called **only on cache miss** — subsequent previews play directly from Room `VoicePreviewDatabase`.
 */
class SarvamTtsPreviewClient(
    private val okHttpClient: OkHttpClient = SarvamSttClient.defaultOkHttpClient(),
) {
    suspend fun fetchPreviewMp3(
        apiKey: String,
        modelId: String,
        speakerId: String,
        languageCode: String,
        text: String,
    ): AppResult<ByteArray> = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return@withContext AppResult.Failure(AppError.MissingKey)
        }

        val ttsLang = SarvamVoiceConfig.toTtsLanguageCode(languageCode)
        val payload = buildJsonObject {
            put("text", text)
            put("language_code", ttsLang)
            put("model", modelId)
            put("speaker", speakerId)
            put("speech_sample_rate", SarvamVoiceConfig.TTS_SAMPLE_RATE)
            put("output_audio_codec", "mp3")
        }.toString()

        val request = Request.Builder()
            .url(TTS_REST_URL)
            .header(SarvamVoiceConfig.AUTH_HEADER, trimmedKey)
            .header("Accept", "application/json")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        Log.d(TAG, "Fetching one-time voice preview (model=$modelId, speaker=$speakerId, lang=$ttsLang)")

        try {
            okHttpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val err = when (response.code) {
                        401, 403 -> AppError.InvalidKey
                        402 -> AppError.InsufficientCredits
                        429 -> AppError.RateLimited(null)
                        400, 422 -> AppError.BadRequest(null)
                        404 -> AppError.NotFound(modelId)
                        in 500..599 -> AppError.ServerError(response.code, null)
                        else -> AppError.VoiceServiceError(
                            service = "TTS",
                            message = "Preview request failed",
                            code = response.code,
                        )
                    }
                    Log.w(TAG, "Preview fetch failed with HTTP ${response.code}")
                    return@withContext AppResult.Failure(err)
                }

                val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
                    ?: return@withContext AppResult.Failure(
                        AppError.MalformedResponse("Invalid JSON from TTS preview endpoint"),
                    )
                val b64 = root["audios"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
                    ?: return@withContext AppResult.Failure(
                        AppError.MalformedResponse("TTS preview response contained no audio"),
                    )
                val audioBytes = runCatching { Base64.getDecoder().decode(b64) }.getOrElse {
                    return@withContext AppResult.Failure(
                        AppError.MalformedResponse("Invalid Base64 audio in TTS preview"),
                    )
                }
                AppResult.Success(audioBytes)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            AppResult.Failure(AppError.NetworkUnavailable(e.message ?: "Network error"))
        } catch (e: Exception) {
            AppResult.Failure(AppError.VoiceServiceError("TTS", e.message ?: "Preview failed"))
        }
    }

    companion object {
        private const val TAG = "SarvamTtsPreviewClient"
        private const val TTS_REST_URL = "https://api.sarvam.ai/text-to-speech"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }
    }
}
