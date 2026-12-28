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
import com.dristi.app.platform.audio.AudioPlaybackController
import com.dristi.app.platform.audio.AudioPlaybackResult
import java.io.File
import java.util.Base64
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * TTS tool backed by the same [TtsSynthesizer] (Bulbul) and [AudioPlaybackController] used by Lively.
 * Lets the LLM recite text, verses, summaries, or translations aloud from Chat, Lively, or scheduled tasks.
 */
class SpeakTool(
    private val ttsSynthesizer: TtsSynthesizer,
    private val audioPlayer: AudioPlaybackController,
    private val apiKeyProvider: suspend () -> String,
    private val voiceSettingsProvider: suspend () -> VoiceSettings,
    private val onTtsCharsUsed: suspend (Int) -> Unit = {},
) : Tool {
    override val name: String = "speak"
    override val description: String =
        "Synthesize and play text aloud using Sarvam Bulbul TTS. Use when the user asks to recite, " +
            "read aloud, pronounce, or speak text/verses/answers."
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "text" to JsonSchema.stringProp("The text to speak aloud"),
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
        val text = args["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (text.isEmpty()) {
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

        return when (val synth = ttsSynthesizer.synthesizeFull(text, apiKey, language, options)) {
            is AppResult.Success -> {
                onTtsCharsUsed(text.length)
                val playback = audioPlayer.playPcm(
                    pcmBytes = synth.value,
                    sampleRate = options.sampleRate,
                )
                when (playback) {
                    AudioPlaybackResult.Completed ->
                        ToolResult.Success("Spoke ${text.length} chars aloud ($language, voice=$voice).")
                    AudioPlaybackResult.Interrupted ->
                        ToolResult.Success("Playback was interrupted ($language, voice=$voice).")
                    is AudioPlaybackResult.Failed ->
                        ToolResult.Failure(playback.error)
                }
            }
            is AppResult.Failure -> ToolResult.Failure(synth.error)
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
