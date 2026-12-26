package com.dristi.app.platform.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.core.error.toUserMessage
import com.dristi.app.core.log.Log
import com.dristi.app.data.voice.SarvamTtsPreviewClient
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.VoicePreviewCacheKey
import com.dristi.app.data.voice.VoicePreviewDao
import com.dristi.app.data.voice.VoicePreviewEntity
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Cache-first Sarvam Bulbul voice preview player:
 * 1. Plays bundled clip from `res/raw/` if present (0 API calls).
 * 2. Plays cached MP3 BLOB directly from Room [VoicePreviewDao] (0 API calls).
 * 3. On first listen (cache miss), fetches once via [SarvamTtsPreviewClient],
 *    stores the clip permanently in Room, and plays it — every future play is offline.
 */
class LocalVoicePreviewPlayer(
    context: Context,
    private val previewDao: VoicePreviewDao? = null,
    private val previewClient: SarvamTtsPreviewClient? = null,
    private val apiKeyProvider: (suspend () -> String)? = null,
    private val onTtsCharsUsed: (suspend (Int) -> Unit)? = null,
    private val onQuotaExhausted: (suspend () -> Unit)? = null,
) {
    private val appContext = context.applicationContext
    private val tempPlaybackFile = File(appContext.cacheDir, "active_voice_preview.mp3")

    private val _playingSpeakerId = MutableStateFlow<String?>(null)
    val playingSpeakerId: StateFlow<String?> = _playingSpeakerId.asStateFlow()

    private val _loadingSpeakerId = MutableStateFlow<String?>(null)
    val loadingSpeakerId: StateFlow<String?> = _loadingSpeakerId.asStateFlow()

    val cachedKeys: Flow<Set<String>> =
        previewDao?.observeCachedKeys()?.map { it.toSet() }
            ?: MutableStateFlow(emptySet())

    @Volatile
    private var mediaPlayer: MediaPlayer? = null

    fun hasBundledPreview(modelId: String, speakerId: String): Boolean =
        findBundledRawResource(modelId, speakerId) != 0

    suspend fun preview(
        modelId: String,
        speakerId: String,
        languageCode: String,
        pace: Float = SarvamVoiceConfig.DEFAULT_TTS_PACE,
        pitch: Float = SarvamVoiceConfig.DEFAULT_TTS_PITCH,
    ): String? {
        if (_playingSpeakerId.value == speakerId || _loadingSpeakerId.value == speakerId) {
            stop()
            return null
        }
        stop()

        val clampedPace = pace.coerceIn(SarvamVoiceConfig.MIN_TTS_PACE, SarvamVoiceConfig.MAX_TTS_PACE)
        val adjustedPitch = (1.0f + pitch * 0.5f).coerceIn(0.5f, 1.5f)

        // 1. Bundled raw audio asset (zero network).
        val rawResId = findBundledRawResource(modelId, speakerId)
        if (rawResId != 0) {
            _playingSpeakerId.value = speakerId
            val err = withContext(Dispatchers.IO) {
                Log.d(TAG, "Playing bundled preview for $modelId/$speakerId")
                playRawResource(rawResId, clampedPace, adjustedPitch)
            }
            if (_playingSpeakerId.value == speakerId) _playingSpeakerId.value = null
            return err
        }

        // 2. Room database cache lookup (zero network).
        val speakerMeta = SarvamVoiceConfig.speakersForModel(modelId)
            .firstOrNull { it.id == speakerId }
        val resolvedLang = SarvamVoiceConfig.toTtsLanguageCode(
            speakerMeta?.languageHint ?: languageCode,
        )
        val cacheKey = VoicePreviewCacheKey.build(modelId, speakerId, resolvedLang)

        val cached = withContext(Dispatchers.IO) {
            previewDao?.getByKey(cacheKey)
        }
        if (cached != null && cached.audioBytes.isNotEmpty()) {
            _playingSpeakerId.value = speakerId
            val err = withContext(Dispatchers.IO) {
                Log.d(TAG, "Playing Room-cached preview for $modelId/$speakerId (${cached.audioBytes.size} bytes)")
                playBytes(cached.audioBytes, clampedPace, adjustedPitch)
            }
            if (_playingSpeakerId.value == speakerId) _playingSpeakerId.value = null
            return err
        }

        // 3. First-time cache miss: fetch once from Sarvam REST TTS, save to Room, then play.
        val client = previewClient
        val keyProvider = apiKeyProvider
        if (client == null || keyProvider == null) {
            return "Voice preview fetcher is not configured."
        }

        _loadingSpeakerId.value = speakerId
        val sampleText = SarvamVoiceConfig.previewSampleText(resolvedLang)
        val fetchResult = try {
            val apiKey = keyProvider().trim()
            client.fetchPreviewMp3(
                apiKey = apiKey,
                modelId = modelId,
                speakerId = speakerId,
                languageCode = resolvedLang,
                text = sampleText,
            )
        } finally {
            if (_loadingSpeakerId.value == speakerId) {
                _loadingSpeakerId.value = null
            }
        }

        val mp3Bytes = when (fetchResult) {
            is AppResult.Success -> fetchResult.value
            is AppResult.Failure -> {
                if (fetchResult.error == AppError.InsufficientCredits) {
                    onQuotaExhausted?.invoke()
                }
                return fetchResult.error.toUserMessage(appContext)
            }
        }

        withContext(Dispatchers.IO) {
            previewDao?.insert(
                VoicePreviewEntity(
                    cacheKey = cacheKey,
                    modelId = modelId,
                    speakerId = speakerId,
                    languageCode = resolvedLang,
                    audioBytes = mp3Bytes,
                    mimeType = "audio/mpeg",
                ),
            )
            onTtsCharsUsed?.invoke(sampleText.length)
        }

        _playingSpeakerId.value = speakerId
        val playErr = withContext(Dispatchers.IO) {
            Log.d(TAG, "Cached & playing preview for $modelId/$speakerId (${mp3Bytes.size} bytes)")
            playBytes(mp3Bytes, clampedPace, adjustedPitch)
        }
        if (_playingSpeakerId.value == speakerId) _playingSpeakerId.value = null
        return playErr
    }

    suspend fun clearCache() {
        withContext(Dispatchers.IO) {
            previewDao?.clearAll()
        }
    }

    fun stop() {
        _playingSpeakerId.value = null
        _loadingSpeakerId.value = null
        val player = mediaPlayer
        mediaPlayer = null
        if (player != null) {
            runCatching { player.stop() }
            runCatching { player.release() }
        }
    }

    fun release() {
        stop()
    }

    private fun findBundledRawResource(modelId: String, speakerId: String): Int {
        val sanitized = speakerId
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9_]"), "_")
        val modelPrefix = when (modelId) {
            SarvamVoiceConfig.TTS_MODEL_V3 -> "v3"
            else -> "v4"
        }
        val scopedRes = appContext.resources.getIdentifier(
            "preview_${modelPrefix}_$sanitized",
            "raw",
            appContext.packageName,
        )
        if (scopedRes != 0) return scopedRes

        return appContext.resources.getIdentifier(
            "preview_$sanitized",
            "raw",
            appContext.packageName,
        )
    }

    private suspend fun playBytes(
        bytes: ByteArray,
        pace: Float,
        pitch: Float,
    ): String? {
        return try {
            tempPlaybackFile.writeBytes(bytes)
            playWithMediaPlayer(pace, pitch) { mp ->
                mp.setDataSource(tempPlaybackFile.absolutePath)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Cached preview playback error: ${e.message}")
            e.message ?: "Failed to play cached preview."
        }
    }

    private suspend fun playRawResource(
        resId: Int,
        pace: Float,
        pitch: Float,
    ): String? {
        return try {
            val afd = appContext.resources.openRawResourceFd(resId)
                ?: return "Unable to open bundled audio preview."
            afd.use { descriptor ->
                playWithMediaPlayer(pace, pitch) { mp ->
                    mp.setDataSource(descriptor.fileDescriptor, descriptor.startOffset, descriptor.length)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Raw preview error: ${e.message}")
            e.message ?: "Failed to play bundled preview."
        }
    }

    private suspend fun playWithMediaPlayer(
        pace: Float,
        pitch: Float,
        configure: (MediaPlayer) -> Unit,
    ): String? {
        val finished = CompletableDeferred<String?>()
        val player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            configure(this)
            setOnCompletionListener { mp ->
                runCatching { mp.release() }
                if (mediaPlayer === mp) mediaPlayer = null
                finished.complete(null)
            }
            setOnErrorListener { mp, what, extra ->
                runCatching { mp.release() }
                if (mediaPlayer === mp) mediaPlayer = null
                finished.complete("Playback error ($what/$extra).")
                true
            }
            prepare()
            runCatching {
                playbackParams = PlaybackParams()
                    .setSpeed(pace)
                    .setPitch(pitch)
            }
            start()
        }
        mediaPlayer = player
        return finished.await()
    }

    companion object {
        private const val TAG = "LocalVoicePreview"
    }
}
