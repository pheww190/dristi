package com.dristi.app.platform.tools

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.data.settings.VoiceSettings
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.TtsSynthesizer
import com.dristi.app.data.voice.TtsVoiceOptions
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import com.dristi.app.domain.voice.DictateMode
import com.dristi.app.domain.voice.DictationEngine
import com.dristi.app.domain.voice.SpeakPlaybackController
import com.dristi.app.platform.audio.AudioPlaybackController
import com.dristi.app.platform.audio.AudioPlaybackResult
import java.io.File
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * TTS tool backed by the same [TtsSynthesizer] (Bulbul) and [AudioPlaybackController] used by Lively.
 * Caps overly long text, chunks it for responsive stop-between-chunks playback, runs non-blocking when
 * [playbackScope] is provided, and returns a concise status string so the LLM does not narrate stats.
 */
class SpeakTool(
    private val ttsSynthesizer: TtsSynthesizer,
    private val audioPlayer: AudioPlaybackController,
    private val apiKeyProvider: suspend () -> String,
    private val voiceSettingsProvider: suspend () -> VoiceSettings,
    private val onTtsCharsUsed: suspend (Int) -> Unit = {},
    private val playbackController: SpeakPlaybackController? = null,
    private val playbackScope: CoroutineScope? = null,
    private val maxChars: Int = MAX_SPEAK_CHARS,
    private val chunkChars: Int = SPEAK_CHUNK_CHARS,
) : Tool {
    override val name: String = "speak"
    override val description: String =
        "Synthesize and play ONLY the requested text aloud using Sarvam Bulbul TTS. " +
            "Never pass whole screens or unrequested paragraphs — keep text concise. " +
            "Multiple calls in one turn queue and play sequentially; do not announce or narrate calling this tool."
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "text" to JsonSchema.stringProp("The concise text the user asked to hear aloud"),
            "language" to JsonSchema.stringProp("Optional BCP-47 language code (e.g. hi-IN, en-IN, ta-IN, sa-IN)"),
            "voice" to JsonSchema.stringProp("Optional speaker/voice ID (defaults to the user's selected voice)"),
        ),
        required = listOf("text"),
    )
    override val permissionId: String = ToolPermissions.VOICE_SPEAK
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = false

    override suspend fun execute(args: JsonObject): ToolResult {
        val rawText = args["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (rawText.isEmpty()) {
            return ToolResult.Failure(AppError.BadRequest("text is required"))
        }
        val apiKey = apiKeyProvider().trim()
        if (apiKey.isEmpty()) return ToolResult.Failure(AppError.MissingKey)

        val settings = voiceSettingsProvider()
        val language = args["language"]?.jsonPrimitive?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { SarvamVoiceConfig.normalizeLanguageCode(it) }
            ?: SarvamVoiceConfig.normalizeLanguageCode(settings.languageCode)
        val model = settings.ttsModel.ifBlank { SarvamVoiceConfig.TTS_MODEL_V4_FLASH }
        val voice = args["voice"]?.jsonPrimitive?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: settings.ttsSpeaker.ifBlank { SarvamVoiceConfig.defaultSpeakerForModel(model) }

        val options = TtsVoiceOptions(
            model = model,
            speaker = voice,
            sampleRate = SarvamVoiceConfig.TTS_SAMPLE_RATE,
            pace = settings.ttsPace,
            pitch = settings.ttsPitch,
            loudness = settings.ttsLoudness,
            temperature = settings.ttsTemperature,
        )

        val cappedText = capTextForSpeech(rawText, maxChars)
        val chunks = chunkTextForSpeech(cappedText, chunkChars)
        if (chunks.isEmpty()) {
            return ToolResult.Failure(AppError.BadRequest("text is required"))
        }

        val scope = playbackScope
        val controller = playbackController
        return when {
            scope != null && controller != null -> {
                val queuedBehindActive = controller.enqueue(scope) {
                    playChunks(chunks, apiKey, language, options, queued = true)
                }
                ToolResult.Success(if (queuedBehindActive) "queued" else "speaking")
            }
            scope != null -> {
                scope.launch {
                    playChunks(chunks, apiKey, language, options, queued = false)
                }
                ToolResult.Success("speaking")
            }
            else -> {
                controller?.begin(currentCoroutineContext()[kotlinx.coroutines.Job])
                try {
                    playChunks(chunks, apiKey, language, options, queued = false)
                } finally {
                    controller?.finish(currentCoroutineContext()[kotlinx.coroutines.Job])
                }
            }
        }
    }

    private suspend fun playChunks(
        chunks: List<String>,
        apiKey: String,
        language: String,
        options: TtsVoiceOptions,
        queued: Boolean,
    ): ToolResult {
        for (chunk in chunks) {
            if (!currentCoroutineContext().isActive || playbackController?.stopRequested?.get() == true) {
                if (playbackController?.stopRequested?.get() == true) {
                    audioPlayer.stopImmediately()
                }
                return ToolResult.Success("stopped")
            }
            when (val synth = ttsSynthesizer.synthesizeFull(chunk, apiKey, language, options)) {
                is AppResult.Success -> {
                    if (!currentCoroutineContext().isActive || playbackController?.stopRequested?.get() == true) {
                        if (playbackController?.stopRequested?.get() == true) {
                            audioPlayer.stopImmediately()
                        }
                        return ToolResult.Success("stopped")
                    }
                    onTtsCharsUsed(chunk.length)
                    val playback = try {
                        if (queued) {
                            audioPlayer.playPcmQueued(
                                pcmBytes = synth.value,
                                sampleRate = options.sampleRate,
                            )
                        } else {
                            audioPlayer.playPcm(
                                pcmBytes = synth.value,
                                sampleRate = options.sampleRate,
                            )
                        }
                    } catch (_: CancellationException) {
                        audioPlayer.stopImmediately()
                        return ToolResult.Success("stopped")
                    }
                    when (playback) {
                        AudioPlaybackResult.Completed -> Unit
                        AudioPlaybackResult.Interrupted -> return ToolResult.Success("stopped")
                        is AudioPlaybackResult.Failed -> return ToolResult.Failure(playback.error)
                    }
                }
                is AppResult.Failure -> return ToolResult.Failure(synth.error)
            }
        }
        return ToolResult.Success("ok")
    }

    companion object {
        const val MAX_SPEAK_CHARS = 800
        const val SPEAK_CHUNK_CHARS = 220

        internal fun capTextForSpeech(text: String, maxChars: Int = MAX_SPEAK_CHARS): String {
            val cleaned = text.trim()
            if (cleaned.length <= maxChars) return cleaned
            val slice = cleaned.take(maxChars)
            val boundary = maxOf(
                slice.lastIndexOf('\n'),
                slice.lastIndexOf('.'),
                slice.lastIndexOf('!'),
                slice.lastIndexOf('?'),
                slice.lastIndexOf('।'),
                slice.lastIndexOf(' '),
            )
            return if (boundary > maxChars / 2) {
                slice.substring(0, boundary + if (slice[boundary] == ' ' || slice[boundary] == '\n') 0 else 1).trimEnd()
            } else {
                slice.trimEnd()
            }
        }

        internal fun chunkTextForSpeech(text: String, maxChunkChars: Int = SPEAK_CHUNK_CHARS): List<String> {
            val cleaned = text.trim()
            if (cleaned.isEmpty()) return emptyList()
            val safeMax = maxChunkChars.coerceAtLeast(16)
            if (cleaned.length <= safeMax) return listOf(cleaned)

            val sentences = mutableListOf<String>()
            val current = StringBuilder()
            for (ch in cleaned) {
                current.append(ch)
                if (ch == '.' || ch == '!' || ch == '?' || ch == '।' || ch == '\n' || ch == ';') {
                    val piece = current.toString().trim()
                    if (piece.isNotEmpty()) sentences.add(piece)
                    current.clear()
                }
            }
            val tail = current.toString().trim()
            if (tail.isNotEmpty()) sentences.add(tail)

            val chunks = mutableListOf<String>()
            val bucket = StringBuilder()
            for (sentence in sentences) {
                if (sentence.length > safeMax) {
                    if (bucket.isNotEmpty()) {
                        chunks.add(bucket.toString().trim())
                        bucket.clear()
                    }
                    var remaining = sentence
                    while (remaining.length > safeMax) {
                        val cut = remaining.lastIndexOf(' ', safeMax)
                        val splitAt = if (cut > safeMax / 2) cut else safeMax
                        chunks.add(remaining.substring(0, splitAt).trim())
                        remaining = remaining.substring(splitAt).trim()
                    }
                    if (remaining.isNotEmpty()) chunks.add(remaining)
                } else if (bucket.isEmpty()) {
                    bucket.append(sentence)
                } else if (bucket.length + 1 + sentence.length <= safeMax) {
                    bucket.append(' ').append(sentence)
                } else {
                    chunks.add(bucket.toString().trim())
                    bucket.clear()
                    bucket.append(sentence)
                }
            }
            if (bucket.isNotEmpty()) chunks.add(bucket.toString().trim())
            return chunks
        }
    }
}

/**
 * STT tool backed by [DictationEngine] (Sarvam Dictate `/v2/dictate`).
 * Accepts a base64 audio clip, `data:audio/...;base64,...` URI, or local file path (or optional
 * latest recorded audio buffer when provided).
 */
class TranscribeTool(
    private val dictationEngine: DictationEngine,
    private val apiKeyProvider: suspend () -> String,
    private val defaultLanguageProvider: suspend () -> String = { "auto" },
    private val allowedBaseDir: File? = null,
    private val latestClipProvider: (() -> ByteArray?)? = null,
) : Tool {
    override val name: String = "transcribe"
    override val description: String =
        "Transcribe an audio clip to text using Sarvam Dictate (STT). Accepts an optional base64 audio " +
            "string, data URI, or app-local file path."
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "audio" to JsonSchema.stringProp("Optional base64 audio payload, data:audio/... URI, or local audio file path"),
            "language" to JsonSchema.stringProp("Optional BCP-47 language code or 'auto'"),
            "mode" to JsonSchema.enumStringProp(
                description = "Transcription mode: transcribe (default), translate, or clean",
                values = DictateMode.entries.map { it.wireValue },
            ),
        ),
    )
    override val permissionId: String = ToolPermissions.VOICE_TRANSCRIBE
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = false

    override suspend fun execute(args: JsonObject): ToolResult {
        val apiKey = apiKeyProvider().trim()
        if (apiKey.isEmpty()) return ToolResult.Failure(AppError.MissingKey)

        val audioArg = args["audio"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val resolvedClip = resolveAudioBytes(audioArg)
            ?: return ToolResult.Failure(
                AppError.BadRequest(
                    "No audio clip provided. Pass a base64 audio clip or local file path, or record with the mic button.",
                ),
            )

        val language = args["language"]?.jsonPrimitive?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: defaultLanguageProvider().ifBlank { "auto" }
        val modeWire = args["mode"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase()
        val mode = DictateMode.entries.firstOrNull { it.wireValue == modeWire } ?: DictateMode.TRANSCRIBE

        return when (
            val result = dictationEngine.transcribeClip(
                apiKey = apiKey,
                audioBytes = resolvedClip.bytes,
                fileName = resolvedClip.fileName,
                mimeType = resolvedClip.mimeType,
                languageCode = language,
                mode = mode,
            )
        ) {
            is AppResult.Success -> ToolResult.Success(result.value.text)
            is AppResult.Failure -> ToolResult.Failure(result.error)
        }
    }

    private data class ResolvedClip(
        val bytes: ByteArray,
        val fileName: String,
        val mimeType: String,
    )

    private fun resolveAudioBytes(audioArg: String): ResolvedClip? {
        if (audioArg.isEmpty()) {
            val cached = latestClipProvider?.invoke()?.takeIf { it.isNotEmpty() } ?: return null
            return ResolvedClip(cached, "clip.wav", "audio/wav")
        }
        if (audioArg.startsWith("data:")) {
            val comma = audioArg.indexOf(',')
            if (comma <= 5) return null
            val header = audioArg.substring(5, comma)
            val mime = header.substringBefore(';').ifBlank { "audio/wav" }
            val ext = mime.substringAfter('/', "wav").ifBlank { "wav" }
            val encoded = audioArg.substring(comma + 1)
            val bytes = runCatching { Base64.getDecoder().decode(encoded) }.getOrNull() ?: return null
            return if (bytes.isEmpty()) null else ResolvedClip(bytes, "clip.$ext", mime)
        }
        // Check local file path (restricted to allowedBaseDir when provided to prevent path traversal).
        val candidate = File(audioArg)
        if (candidate.exists() && candidate.isFile) {
            val allowed = allowedBaseDir?.canonicalFile
            val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
            if (allowed != null && !canonical.path.startsWith(allowed.path + File.separator) && canonical != allowed) {
                return null
            }
            val bytes = runCatching { canonical.readBytes() }.getOrNull() ?: return null
            val mime = when (canonical.extension.lowercase()) {
                "mp3" -> "audio/mpeg"
                "m4a", "mp4" -> "audio/mp4"
                "ogg", "opus" -> "audio/ogg"
                "flac" -> "audio/flac"
                else -> "audio/wav"
            }
            return if (bytes.isEmpty()) null else ResolvedClip(bytes, canonical.name, mime)
        }
        // Fallback: raw base64 audio string
        val decoded = runCatching { Base64.getDecoder().decode(audioArg) }.getOrNull() ?: return null
        return if (decoded.isEmpty()) null else ResolvedClip(decoded, "clip.wav", "audio/wav")
    }
}
