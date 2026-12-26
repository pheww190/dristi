package com.dristi.app.data.voice

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.core.log.Log
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

internal sealed interface TtsFrame {
    data class AudioChunk(val pcmBytes: ByteArray) : TtsFrame
    data object Completed : TtsFrame
    data class Error(val error: AppError) : TtsFrame
}

data class TtsVoiceOptions(
    val model: String = SarvamVoiceConfig.TTS_MODEL_V4_FLASH,
    val speaker: String = SarvamVoiceConfig.DEFAULT_TTS_SPEAKER,
    val sampleRate: Int = SarvamVoiceConfig.TTS_SAMPLE_RATE,
    val pace: Float = SarvamVoiceConfig.DEFAULT_TTS_PACE,
    val pitch: Float = SarvamVoiceConfig.DEFAULT_TTS_PITCH,
    val loudness: Float = SarvamVoiceConfig.DEFAULT_TTS_LOUDNESS,
    val temperature: Float = SarvamVoiceConfig.DEFAULT_TTS_TEMPERATURE,
)

interface TtsSynthesizer {
    /**
     * Synthesizes [text] into complete raw signed 16-bit mono PCM audio.
     */
    suspend fun synthesizeFull(
        text: String,
        apiKey: String,
        languageCode: String,
        options: TtsVoiceOptions = TtsVoiceOptions(),
    ): AppResult<ByteArray>

    /**
     * Streams decoded PCM chunks incrementally (ready for future chunked AudioTrack playback).
     */
    fun synthesizeStream(
        text: String,
        apiKey: String,
        languageCode: String,
        options: TtsVoiceOptions = TtsVoiceOptions(),
    ): Flow<AppResult<ByteArray>>

    /**
     * Immediately closes any active TTS WebSocket (used on stop and barge-in interruption).
     */
    fun cancel()
}

/**
 * OkHttp WebSocket client for Sarvam Bulbul v4 Flash TTS:
 * `wss://api.sarvam.ai/text-to-speech/ws?model=bulbul:v4-flash&send_completion_event=true`.
 *
 * Uses `output_audio_codec = "linear16"` so chunks are raw PCM16 frames that concatenate cleanly
 * and play directly through Android [android.media.AudioTrack] without MP3 frame corruption.
 */
class SarvamTtsClient(
    private val okHttpClient: OkHttpClient = SarvamSttClient.defaultOkHttpClient(),
) : TtsSynthesizer {

    @Volatile
    private var activeSocket: WebSocket? = null

    override suspend fun synthesizeFull(
        text: String,
        apiKey: String,
        languageCode: String,
        options: TtsVoiceOptions,
    ): AppResult<ByteArray> {
        val output = ByteArrayOutputStream()
        var failure: AppError? = null
        try {
            synthesizeStream(
                text = text,
                apiKey = apiKey,
                languageCode = languageCode,
                options = options,
            ).collect { chunkResult ->
                when (chunkResult) {
                    is AppResult.Success -> output.write(chunkResult.value)
                    is AppResult.Failure -> failure = chunkResult.error
                }
            }
        } catch (ce: CancellationException) {
            cancel()
            throw ce
        }
        val err = failure
        if (err != null) {
            return AppResult.Failure(err)
        }
        return AppResult.Success(output.toByteArray())
    }

    override fun synthesizeStream(
        text: String,
        apiKey: String,
        languageCode: String,
        options: TtsVoiceOptions,
    ): Flow<AppResult<ByteArray>> = callbackFlow {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            trySend(AppResult.Failure(AppError.MissingKey))
            close()
            return@callbackFlow
        }

        val chunks = SpeechTextSanitizer.splitIntoTtsChunks(text)
        if (chunks.isEmpty()) {
            close()
            return@callbackFlow
        }

        val ttsModel = options.model.ifBlank { SarvamVoiceConfig.TTS_MODEL_V4_FLASH }
        val url = SarvamVoiceConfig.TTS_WS_URL
            .replaceFirst("wss://", "https://")
            .toHttpUrl()
            .newBuilder()
            .addQueryParameter("model", ttsModel)
            .addQueryParameter("send_completion_event", "true")
            .build()
            .toString()
            .replaceFirst("https://", "wss://")

        val request = Request.Builder()
            .url(url)
            .header(SarvamVoiceConfig.AUTH_HEADER, trimmedKey)
            .build()

        val ttsLanguage = SarvamVoiceConfig.toTtsLanguageCode(languageCode)
        val speaker = options.speaker.ifBlank { SarvamVoiceConfig.DEFAULT_TTS_SPEAKER }
        val pace = options.pace.coerceIn(SarvamVoiceConfig.MIN_TTS_PACE, SarvamVoiceConfig.MAX_TTS_PACE)
        val pitch = options.pitch.coerceIn(SarvamVoiceConfig.MIN_TTS_PITCH, SarvamVoiceConfig.MAX_TTS_PITCH)
        val loudness = options.loudness.coerceIn(SarvamVoiceConfig.MIN_TTS_LOUDNESS, SarvamVoiceConfig.MAX_TTS_LOUDNESS)
        val temperature = options.temperature.coerceIn(
            SarvamVoiceConfig.MIN_TTS_TEMPERATURE,
            SarvamVoiceConfig.MAX_TTS_TEMPERATURE,
        )

        val receivedAudio = CompletableDeferred<Boolean>()
        Log.d(
            TAG,
            "Opening TTS WebSocket (model=$ttsModel, lang=$ttsLanguage, speaker=$speaker, pace=$pace)",
        )

        val socket = okHttpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    // On the raw TTS wire protocol, the config field name is `language_code`
                    // (NOT `target_language_code`, which is only the Python SDK alias).
                    val configPayload = buildJsonObject {
                        put("type", "config")
                        put(
                            "data",
                            buildJsonObject {
                                put("language_code", ttsLanguage)
                                put("speaker", speaker)
                                put("output_audio_codec", SarvamVoiceConfig.TTS_OUTPUT_CODEC)
                                put("speech_sample_rate", options.sampleRate)
                                put("pace", pace)
                                put("pitch", pitch)
                                put("loudness", loudness)
                                put("temperature", temperature)
                            },
                        )
                    }.toString()
                    webSocket.send(configPayload)

                    for (chunk in chunks) {
                        val textPayload = buildJsonObject {
                            put("type", "text")
                            put(
                                "data",
                                buildJsonObject {
                                    put("text", chunk)
                                },
                            )
                        }.toString()
                        webSocket.send(textPayload)
                    }
                    webSocket.send(FLUSH_FRAME)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    when (val frame = parseTtsFrame(text)) {
                        is TtsFrame.AudioChunk -> {
                            receivedAudio.complete(true)
                            trySend(AppResult.Success(frame.pcmBytes))
                        }
                        TtsFrame.Completed -> {
                            Log.d(TAG, "TTS synthesis complete")
                            runCatching { webSocket.close(NORMAL_CLOSE_CODE, "done") }
                            close()
                        }
                        is TtsFrame.Error -> {
                            Log.w(TAG, "TTS error frame received")
                            trySend(AppResult.Failure(frame.error))
                            runCatching { webSocket.close(NORMAL_CLOSE_CODE, "error") }
                            close()
                        }
                        null -> Unit
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, reason)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!receivedAudio.isCompleted && code != NORMAL_CLOSE_CODE) {
                        trySend(AppResult.Failure(AppError.SocketDropped(code)))
                    }
                    close()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val status = response?.code
                    Log.w(TAG, "TTS WebSocket failure (http=$status): ${t.message}")
                    trySend(
                        AppResult.Failure(
                            SarvamSttClient.mapSocketFailure(status, t, service = "TTS"),
                        ),
                    )
                    close()
                }
            },
        )
        activeSocket = socket

        awaitClose {
            if (activeSocket === socket) {
                activeSocket = null
            }
            runCatching { socket.close(NORMAL_CLOSE_CODE, "cancelled") }
        }
    }

    override fun cancel() {
        val socket = activeSocket
        activeSocket = null
        runCatching { socket?.close(NORMAL_CLOSE_CODE, "client_cancel") }
    }

    companion object {
        private const val TAG = "SarvamTtsClient"
        private const val NORMAL_CLOSE_CODE = 1000
        private const val FLUSH_FRAME = """{"type":"flush"}"""
        private val json = Json { ignoreUnknownKeys = true }

        internal fun parseTtsFrame(rawJson: String): TtsFrame? {
            val obj = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
                ?: return null
            val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: return null
            val data = runCatching { obj["data"]?.jsonObject }.getOrNull()

            return when (type) {
                "audio" -> {
                    val b64 = data?.get("audio")?.jsonPrimitive?.contentOrNull
                        ?: return TtsFrame.Error(AppError.MalformedResponse("TTS audio frame missing data.audio"))
                    val bytes = runCatching { Base64.getDecoder().decode(b64) }.getOrElse {
                        return TtsFrame.Error(AppError.MalformedResponse("Invalid Base64 in TTS audio frame"))
                    }
                    TtsFrame.AudioChunk(bytes)
                }
                "event" -> {
                    val eventType = data?.get("event_type")?.jsonPrimitive?.contentOrNull
                    if (eventType == "final") TtsFrame.Completed else null
                }
                "completion" -> TtsFrame.Completed
                "error" -> {
                    val code = data?.get("code")?.jsonPrimitive?.intOrNull
                    val message = data?.get("message")?.jsonPrimitive?.contentOrNull ?: "TTS error"
                    val err = when (code) {
                        401, 403 -> AppError.InvalidKey
                        402 -> AppError.InsufficientCredits
                        429 -> AppError.RateLimited(null)
                        else -> AppError.VoiceServiceError(service = "TTS", message = message, code = code)
                    }
                    TtsFrame.Error(err)
                }
                else -> {
                    Log.d(TAG, "Ignoring unrecognized TTS frame type: $type")
                    null
                }
            }
        }
    }
}
