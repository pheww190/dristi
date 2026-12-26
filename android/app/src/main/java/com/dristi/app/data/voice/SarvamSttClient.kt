package com.dristi.app.data.voice

import com.dristi.app.core.error.AppError
import com.dristi.app.core.log.Log
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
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

sealed interface SttEvent {
    data class SessionBegin(val sessionId: String?) : SttEvent
    data object SpeechStart : SttEvent
    data object SpeechEnd : SttEvent
    data class PartialTranscript(
        val text: String,
        val languageCode: String? = null,
    ) : SttEvent
    data class FinalTranscript(val text: String, val languageCode: String?) : SttEvent
    data class SessionEnd(val audioDurationSeconds: Double? = null) : SttEvent
    data class Error(val error: AppError, val isFatal: Boolean = true) : SttEvent
    data class Closed(val code: Int, val reason: String) : SttEvent
}

interface SttSession {
    val events: Flow<SttEvent>
    suspend fun awaitOpen(): AppError?
    fun sendAudioChunk(pcmBytes: ByteArray): Boolean
    fun sendPing(): Boolean
    fun sendEnd()
    fun close()
}

fun interface SttSessionFactory {
    fun create(apiKey: String, languageCode: String): SttSession
    fun create(apiKey: String, languageCode: String, sttMode: String): SttSession =
        create(apiKey, languageCode)
}

/**
 * OkHttp WebSocket client for Sarvam Saaras v4 Realtime STT:
 * `wss://api.sarvam.ai/speech-to-text-realtime/ws`.
 *
 * Authentication is passed exclusively via the `Api-Subscription-Key` header (never URL or logs).
 */
class SarvamSttClient(
    private val okHttpClient: OkHttpClient = defaultOkHttpClient(),
) : SttSessionFactory {

    override fun create(apiKey: String, languageCode: String): SttSession =
        create(apiKey, languageCode, SarvamVoiceConfig.STT_MODE)

    override fun create(apiKey: String, languageCode: String, sttMode: String): SttSession {
        return OkHttpSttSession(
            client = okHttpClient,
            apiKey = apiKey,
            languageCode = languageCode,
            sttMode = sttMode.ifBlank { SarvamVoiceConfig.STT_MODE },
        )
    }

    private class OkHttpSttSession(
        private val client: OkHttpClient,
        apiKey: String,
        languageCode: String,
        sttMode: String,
    ) : SttSession {
        private val eventChannel = Channel<SttEvent>(Channel.BUFFERED)
        private val openDeferred = CompletableDeferred<AppError?>()

        @Volatile
        private var closedByClient = false

        @Volatile
        private var sendFailureCount = 0

        private val webSocket: WebSocket

        override val events: Flow<SttEvent> = eventChannel.receiveAsFlow()

        init {
            val sttLang = SarvamVoiceConfig.toSttLanguageCode(languageCode)
            val url = buildSttWebSocketUrl(languageCode, sttMode)

            val request = Request.Builder()
                .url(url)
                .header(SarvamVoiceConfig.AUTH_HEADER, apiKey.trim())
                .build()

            Log.d(
                TAG,
                "Opening STT WebSocket (model=${SarvamVoiceConfig.STT_MODEL}, mode=$sttMode, stream_type=${SarvamVoiceConfig.STT_STREAM_TYPE}, lang=$sttLang)",
            )
            webSocket = client.newWebSocket(
                request,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        Log.d(TAG, "STT WebSocket connected")
                        openDeferred.complete(null)
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val event = parseSttEvent(text)
                        if (event != null) {
                            eventChannel.trySend(event)
                        }
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(code, reason)
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        Log.d(TAG, "STT WebSocket closed (code=$code, clientClosed=$closedByClient)")
                        if (!openDeferred.isCompleted) {
                            openDeferred.complete(AppError.SocketDropped(code))
                        }
                        if (!closedByClient) {
                            eventChannel.trySend(SttEvent.Closed(code, reason))
                        }
                        eventChannel.close()
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        val status = response?.code
                        Log.w(TAG, "STT WebSocket failure (http=$status): ${t.message}")
                        val err = mapSocketFailure(status, t, service = "STT")
                        if (!openDeferred.isCompleted) {
                            openDeferred.complete(err)
                        }
                        if (!closedByClient) {
                            eventChannel.trySend(SttEvent.Error(err, isFatal = true))
                        }
                        eventChannel.close()
                    }
                },
            )
        }

        override suspend fun awaitOpen(): AppError? = openDeferred.await()

        override fun sendAudioChunk(pcmBytes: ByteArray): Boolean {
            if (closedByClient || pcmBytes.isEmpty()) return false
            val base64 = Base64.getEncoder().encodeToString(pcmBytes)
            val payload = buildJsonObject {
                put("event", "audio_input")
                put("audio", base64)
            }.toString()
            val sent = webSocket.send(payload)
            if (!sent) {
                val count = ++sendFailureCount
                if (count == 1 || count % 50 == 0) {
                    Log.w(TAG, "STT audio chunk send returned false (failures=$count)")
                }
            }
            return sent
        }

        override fun sendPing(): Boolean {
            if (closedByClient) return false
            return webSocket.send(PING_FRAME)
        }

        override fun sendEnd() {
            if (closedByClient) return
            runCatching { webSocket.send(END_FRAME) }
        }

        override fun close() {
            if (closedByClient) return
            closedByClient = true
            runCatching { webSocket.send(END_FRAME) }
            runCatching { webSocket.close(NORMAL_CLOSE_CODE, "client_stop") }
            if (!openDeferred.isCompleted) {
                openDeferred.complete(AppError.Cancelled)
            }
            eventChannel.close()
        }
    }

    companion object {
        private const val TAG = "SarvamSttClient"
        private const val NORMAL_CLOSE_CODE = 1000
        private const val END_FRAME = """{"event":"end"}"""
        private const val PING_FRAME = """{"event":"ping"}"""

        internal val json = Json { ignoreUnknownKeys = true }

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS) // Keep WebSockets open
            .pingInterval(20, TimeUnit.SECONDS)
            .build()

        internal fun mapSocketFailure(
            httpStatus: Int?,
            throwable: Throwable,
            service: String,
        ): AppError = when (httpStatus) {
            401, 403 -> AppError.InvalidKey
            402 -> AppError.InsufficientCredits
            429 -> AppError.RateLimited(null)
            400, 422 -> AppError.BadRequest(null)
            404 -> AppError.NotFound(null)
            in 500..599 -> AppError.ServerError(httpStatus ?: 500, null)
            else -> AppError.NetworkUnavailable(
                throwable.message ?: "$service connection failed",
            )
        }

        internal fun buildSttWebSocketUrl(
            languageCode: String,
            sttMode: String = SarvamVoiceConfig.STT_MODE,
        ): String {
            val sttLang = SarvamVoiceConfig.toSttLanguageCode(languageCode)
            val resolvedMode = sttMode.trim().ifBlank { SarvamVoiceConfig.STT_MODE }
            return SarvamVoiceConfig.STT_WS_URL
                .replaceFirst("wss://", "https://")
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("model", SarvamVoiceConfig.STT_MODEL)
                .addQueryParameter("mode", resolvedMode)
                .addQueryParameter("language_code", sttLang)
                .addQueryParameter("endpointing", SarvamVoiceConfig.STT_ENDPOINTING)
                .addQueryParameter("stream_type", SarvamVoiceConfig.STT_STREAM_TYPE)
                .addQueryParameter("sample_rate", SarvamVoiceConfig.STT_SAMPLE_RATE.toString())
                .addQueryParameter("encoding", SarvamVoiceConfig.STT_ENCODING)
                .build()
                .toString()
                .replaceFirst("https://", "wss://")
        }

        internal fun parseSttEvent(rawJson: String): SttEvent? {
            val obj = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
                ?: return null
            val eventName = obj["event"]?.jsonPrimitive?.contentOrNull
                ?: obj["type"]?.jsonPrimitive?.contentOrNull
                ?: return null

            return when (eventName) {
                "session.begin" -> {
                    val sessionId = obj["session_id"]?.jsonPrimitive?.contentOrNull
                    SttEvent.SessionBegin(sessionId)
                }
                "vad.speech_start", "speech_start" -> {
                    Log.d(TAG, "STT event: vad.speech_start")
                    SttEvent.SpeechStart
                }
                "vad.speech_end", "speech_end" -> {
                    Log.d(TAG, "STT event: vad.speech_end")
                    SttEvent.SpeechEnd
                }
                "transcript.partial" -> {
                    val text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val lang = obj["language_code"]?.jsonPrimitive?.contentOrNull
                        ?: obj["language"]?.jsonPrimitive?.contentOrNull
                    Log.d(TAG, "STT event: transcript.partial (len=${text.length}, lang=$lang)")
                    SttEvent.PartialTranscript(text = text, languageCode = lang)
                }
                "transcript.final" -> {
                    val text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                    val lang = obj["language_code"]?.jsonPrimitive?.contentOrNull
                        ?: obj["language"]?.jsonPrimitive?.contentOrNull
                    Log.d(TAG, "STT event: transcript.final (len=${text.length}, lang=$lang)")
                    SttEvent.FinalTranscript(text = text, languageCode = lang)
                }
                "session.end" -> {
                    val duration = obj["audio_duration_s"]?.jsonPrimitive?.doubleOrNull
                    SttEvent.SessionEnd(audioDurationSeconds = duration)
                }
                "error" -> parseErrorEvent(obj)
                else -> {
                    Log.d(TAG, "Ignoring unrecognized STT event: $eventName")
                    null
                }
            }
        }

        private fun parseErrorEvent(obj: JsonObject): SttEvent.Error {
            val code = obj["code"]?.jsonPrimitive?.intOrNull
            val isFatal = obj["is_fatal"]?.jsonPrimitive?.booleanOrNull ?: true
            val message = obj["message"]?.jsonPrimitive?.contentOrNull
                ?: obj["error"]?.jsonPrimitive?.contentOrNull
                ?: "STT error"
            val appError = when (code) {
                401, 403 -> AppError.InvalidKey
                402 -> AppError.InsufficientCredits
                429 -> AppError.RateLimited(null)
                else -> AppError.VoiceServiceError(service = "STT", message = message, code = code)
            }
            return SttEvent.Error(error = appError, isFatal = isFatal)
        }
    }
}
