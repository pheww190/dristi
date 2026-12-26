package com.dristi.app.platform.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import com.dristi.app.core.error.AppError
import com.dristi.app.core.log.Log
import com.dristi.app.data.voice.SarvamVoiceConfig
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

interface AudioPlaybackController {
    suspend fun playPcm(
        pcmBytes: ByteArray,
        sampleRate: Int = SarvamVoiceConfig.TTS_SAMPLE_RATE,
        onInterrupted: () -> Unit = {},
    ): AudioPlaybackResult

    fun stopImmediately()
}

sealed interface AudioPlaybackResult {
    data object Completed : AudioPlaybackResult
    data object Interrupted : AudioPlaybackResult
    data class Failed(val error: AppError) : AudioPlaybackResult
}

/**
 * Streaming-ready [AudioTrack] session so incremental TTS playback can write decoded PCM chunks
 * directly without buffering the entire response.
 */
class PcmPlaybackStream internal constructor(
    private val track: AudioTrack,
    private val stopFlag: AtomicBoolean,
    private val onRelease: () -> Unit,
) {
    fun write(pcmChunk: ByteArray): Int {
        if (stopFlag.get() || pcmChunk.isEmpty()) return 0
        return track.write(pcmChunk, 0, pcmChunk.size, AudioTrack.WRITE_BLOCKING)
    }

    fun finish() {
        runCatching {
            if (!stopFlag.get()) {
                track.stop()
            }
        }
        onRelease()
    }

    fun abort() {
        stopFlag.set(true)
        onRelease()
    }
}

/**
 * Plays raw signed 16-bit mono PCM returned by Sarvam Bulbul TTS (`output_audio_codec = "linear16"`),
 * with proper Android AudioFocus handling and instant interruption support.
 */
class AudioPlayer(context: Context) : AudioPlaybackController {
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    private val stopRequested = AtomicBoolean(false)

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var activeFocusRequest: AudioFocusRequest? = null

    override suspend fun playPcm(
        pcmBytes: ByteArray,
        sampleRate: Int,
        onInterrupted: () -> Unit,
    ): AudioPlaybackResult = withContext(Dispatchers.IO) {
        if (pcmBytes.isEmpty()) return@withContext AudioPlaybackResult.Completed

        stopImmediately()
        stopRequested.set(false)

        val focusInterrupted = AtomicBoolean(false)
        val focusGranted = requestFocus {
            focusInterrupted.set(true)
            stopImmediately()
            onInterrupted()
        }
        if (!focusGranted) {
            return@withContext AudioPlaybackResult.Interrupted
        }

        val track = createTrack(sampleRate) ?: run {
            abandonFocus()
            return@withContext AudioPlaybackResult.Failed(
                AppError.AudioPlaybackError("AudioTrack failed to initialize (${sampleRate}Hz PCM16)"),
            )
        }
        activeTrack = track

        try {
            track.play()
            var offset = 0
            val step = 4096
            while (offset < pcmBytes.size && currentCoroutineContext().isActive && !stopRequested.get()) {
                val count = minOf(step, pcmBytes.size - offset)
                val written = track.write(pcmBytes, offset, count, AudioTrack.WRITE_BLOCKING)
                if (written < 0) {
                    Log.w(TAG, "AudioTrack.write returned error code $written")
                    return@withContext if (stopRequested.get() || focusInterrupted.get()) {
                        AudioPlaybackResult.Interrupted
                    } else {
                        AudioPlaybackResult.Failed(
                            AppError.AudioPlaybackError("Playback write failed (code $written)"),
                        )
                    }
                }
                offset += written
            }

            if (stopRequested.get() || focusInterrupted.get() || !currentCoroutineContext().isActive) {
                return@withContext AudioPlaybackResult.Interrupted
            }

            // Drain remaining audio frames before reporting completion.
            runCatching { track.stop() }
            AudioPlaybackResult.Completed
        } catch (_: CancellationException) {
            AudioPlaybackResult.Interrupted
        } catch (e: Exception) {
            Log.e(TAG, "Playback error: ${e.message}", e)
            if (stopRequested.get() || focusInterrupted.get()) {
                AudioPlaybackResult.Interrupted
            } else {
                AudioPlaybackResult.Failed(
                    AppError.AudioPlaybackError(e.message ?: e.javaClass.simpleName),
                )
            }
        } finally {
            releaseIfActive(track)
            abandonFocus()
        }
    }

    /**
     * Opens a streaming PCM playback handle for future incremental TTS playback.
     */
    fun openStream(
        sampleRate: Int = SarvamVoiceConfig.TTS_SAMPLE_RATE,
        onInterrupted: () -> Unit = {},
    ): PcmPlaybackStream? {
        stopImmediately()
        stopRequested.set(false)
        if (!requestFocus {
                stopImmediately()
                onInterrupted()
            }
        ) {
            return null
        }
        val track = createTrack(sampleRate) ?: run {
            abandonFocus()
            return null
        }
        activeTrack = track
        track.play()
        return PcmPlaybackStream(
            track = track,
            stopFlag = stopRequested,
            onRelease = {
                releaseIfActive(track)
                abandonFocus()
            },
        )
    }

    override fun stopImmediately() {
        stopRequested.set(true)
        val track = synchronized(this) {
            activeTrack.also { activeTrack = null }
        }
        releaseTrack(track)
        abandonFocus()
    }

    private fun releaseIfActive(track: AudioTrack) {
        val shouldRelease = synchronized(this) {
            if (activeTrack === track) {
                activeTrack = null
                true
            } else {
                false
            }
        }
        if (shouldRelease) {
            releaseTrack(track)
        }
    }

    private fun createTrack(sampleRate: Int): AudioTrack? {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) return null
        val bufferSize = maxOf(minBuffer * 2, 8192)
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        return runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
                .takeIf { it.state == AudioTrack.STATE_INITIALIZED }
        }.getOrNull()
    }

    private fun requestFocus(onFocusLost: () -> Unit): Boolean {
        val manager = audioManager ?: return true
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS,
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
                    -> {
                        if (change != AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                            onFocusLost()
                        }
                    }
                }
            }
            .build()
        val result = manager.requestAudioFocus(request)
        return if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            activeFocusRequest = request
            true
        } else {
            Log.w(TAG, "Audio focus request denied (result=$result)")
            false
        }
    }

    private fun abandonFocus() {
        val req = activeFocusRequest ?: return
        activeFocusRequest = null
        runCatching { audioManager?.abandonAudioFocusRequest(req) }
    }

    private fun releaseTrack(track: AudioTrack?) {
        if (track == null) return
        runCatching { track.pause() }
        runCatching { track.flush() }
        runCatching { track.stop() }
        runCatching { track.release() }
    }

    companion object {
        private const val TAG = "AudioPlayer"
    }
}
