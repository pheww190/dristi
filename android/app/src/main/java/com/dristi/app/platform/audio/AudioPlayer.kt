package com.dristi.app.platform.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Process
import com.dristi.app.core.error.AppError
import com.dristi.app.core.log.Log
import com.dristi.app.data.voice.SarvamVoiceConfig
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

interface StreamingAudioSink {
    fun write(pcmChunk: ByteArray): Int
    fun finish()
    fun abort()
    /** Real elapsed audio played by the speaker in milliseconds (0 when unavailable). */
    fun playbackPositionMs(): Long = 0L
    /** Total duration of PCM audio written to this sink so far in milliseconds. */
    fun writtenDurationMs(): Long = 0L
}

interface AudioPlaybackController {
    suspend fun playPcm(
        pcmBytes: ByteArray,
        sampleRate: Int = SarvamVoiceConfig.TTS_SAMPLE_RATE,
        onInterrupted: () -> Unit = {},
    ): AudioPlaybackResult

    /**
     * Plays a queued PCM utterance without interrupting any preceding track via `stopImmediately()`.
     * Defaults to [playPcm] for test fakes and controllers without separate queue handling.
     */
    suspend fun playPcmQueued(
        pcmBytes: ByteArray,
        sampleRate: Int = SarvamVoiceConfig.TTS_SAMPLE_RATE,
        onInterrupted: () -> Unit = {},
    ): AudioPlaybackResult = playPcm(pcmBytes, sampleRate, onInterrupted)

    /**
     * Switches audio routing to `MODE_IN_COMMUNICATION` so Android's AcousticEchoCanceler (AEC)
     * uses the active TTS playback stream as its echo reference during full-duplex barge-in.
     */
    fun setCommunicationMode(enabled: Boolean) {}

    /**
     * Opens a streaming PCM playback sink so TTS chunks start playing as soon as the first frame
     * arrives. Returns `null` if streaming is unsupported by the controller or audio focus is denied.
     */
    fun openPlaybackStream(
        sampleRate: Int = SarvamVoiceConfig.TTS_SAMPLE_RATE,
        onInterrupted: () -> Unit = {},
    ): StreamingAudioSink? = null

    fun resetStopFlag() {}

    fun stopImmediately()
}

sealed interface AudioPlaybackResult {
    data object Completed : AudioPlaybackResult
    data object Interrupted : AudioPlaybackResult
    data class Failed(val error: AppError) : AudioPlaybackResult
}

/**
 * Streaming [AudioTrack] session so incremental TTS playback can write decoded PCM chunks
 * directly without buffering the entire response.
 */
class PcmPlaybackStream internal constructor(
    private val track: AudioTrack,
    private val sampleRate: Int,
    private val stopFlag: AtomicBoolean,
    private val onRelease: () -> Unit,
    private val runOnAudioThread: ((() -> Unit) -> Unit)? = null,
) : StreamingAudioSink {
    private val released = AtomicBoolean(false)
    private val totalBytesWritten = AtomicLong(0L)

    override fun write(pcmChunk: ByteArray): Int {
        if (stopFlag.get() || released.get() || pcmChunk.isEmpty()) return 0
        var offset = 0
        val step = 4096
        val perform = {
            while (offset < pcmChunk.size && !stopFlag.get() && !released.get()) {
                val count = minOf(step, pcmChunk.size - offset)
                val written = track.write(pcmChunk, offset, count, AudioTrack.WRITE_BLOCKING)
                if (written < 0) {
                    offset = written
                    break
                }
                if (written == 0) break
                offset += written
                totalBytesWritten.addAndGet(written.toLong())
            }
        }
        val runner = runOnAudioThread
        if (runner != null) {
            runner(perform)
        } else {
            perform()
        }
        return offset
    }

    override fun playbackPositionMs(): Long {
        if (released.get() || sampleRate <= 0) return 0L
        val frames = runCatching { track.playbackHeadPosition.toLong() and 0xFFFFFFFFL }.getOrDefault(0L)
        return frames * 1000L / sampleRate.toLong()
    }

    override fun writtenDurationMs(): Long {
        if (sampleRate <= 0) return 0L
        val frames = totalBytesWritten.get() / 2L // PCM 16-bit mono = 2 bytes per frame
        return frames * 1000L / sampleRate.toLong()
    }

    override fun finish() {
        if (!released.compareAndSet(false, true)) return
        val doFinish = {
            runCatching {
                if (!stopFlag.get()) {
                    track.stop()
                }
            }
            onRelease()
        }
        val runner = runOnAudioThread
        if (runner != null) runner(doFinish) else doFinish()
    }

    override fun abort() {
        stopFlag.set(true)
        if (!released.compareAndSet(false, true)) return
        val runner = runOnAudioThread
        if (runner != null) runner(onRelease) else onRelease()
    }
}

/**
 * Plays raw signed 16-bit mono PCM returned by Sarvam Bulbul TTS (`output_audio_codec = "linear16"`),
 * with Android AudioFocus, optional `MODE_IN_COMMUNICATION` AEC routing, streaming playback, and
 * instant interruption support.
 */
class AudioPlayer(context: Context) : AudioPlaybackController {
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    private val stopRequested = AtomicBoolean(false)

    // Dedicated urgent-audio single thread so UI scrolling/recomposition never starves AudioTrack writes.
    private val audioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
            runnable.run()
        }, "dristi-tts-audio").apply {
            isDaemon = true
        }
    }
    private val audioDispatcher = audioExecutor.asCoroutineDispatcher()

    @Volatile
    private var audioThreadRef: Thread? = null

    private fun runOnAudioThreadBlocking(block: () -> Unit) {
        if (Thread.currentThread() === audioThreadRef) {
            block()
            return
        }
        audioExecutor.submit {
            audioThreadRef = Thread.currentThread()
            block()
        }.get()
    }

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var activeFocusRequest: AudioFocusRequest? = null

    @Volatile
    private var communicationModeActive = false

    private var savedAudioMode: Int = AudioManager.MODE_NORMAL
    private var savedSpeakerphoneOn: Boolean = false

    override fun setCommunicationMode(enabled: Boolean) {
        val manager = audioManager ?: return
        synchronized(this) {
            if (enabled == communicationModeActive) return
            if (enabled) {
                runCatching {
                    savedAudioMode = manager.mode
                    @Suppress("DEPRECATION")
                    savedSpeakerphoneOn = manager.isSpeakerphoneOn
                    manager.mode = AudioManager.MODE_IN_COMMUNICATION
                    routeToSpeakerIfNoHeadset(manager)
                    communicationModeActive = true
                    Log.d(TAG, "Audio mode set to MODE_IN_COMMUNICATION (saved=$savedAudioMode)")
                }.onFailure { e ->
                    Log.w(TAG, "Failed to enter MODE_IN_COMMUNICATION: ${e.message}")
                }
            } else {
                runCatching {
                    restoreAudioRouting(manager)
                    manager.mode = savedAudioMode
                    communicationModeActive = false
                    Log.d(TAG, "Audio mode restored to $savedAudioMode")
                }.onFailure { e ->
                    communicationModeActive = false
                    Log.w(TAG, "Failed to restore audio mode: ${e.message}")
                }
            }
        }
    }

    override suspend fun playPcm(
        pcmBytes: ByteArray,
        sampleRate: Int,
        onInterrupted: () -> Unit,
    ): AudioPlaybackResult = playPcmInternal(
        pcmBytes = pcmBytes,
        sampleRate = sampleRate,
        interruptPrevious = true,
        onInterrupted = onInterrupted,
    )

    override suspend fun playPcmQueued(
        pcmBytes: ByteArray,
        sampleRate: Int,
        onInterrupted: () -> Unit,
    ): AudioPlaybackResult = playPcmInternal(
        pcmBytes = pcmBytes,
        sampleRate = sampleRate,
        interruptPrevious = false,
        onInterrupted = onInterrupted,
    )

    private suspend fun playPcmInternal(
        pcmBytes: ByteArray,
        sampleRate: Int,
        interruptPrevious: Boolean,
        onInterrupted: () -> Unit,
    ): AudioPlaybackResult = withContext(audioDispatcher) {
        audioThreadRef = Thread.currentThread()
        if (pcmBytes.isEmpty()) return@withContext AudioPlaybackResult.Completed

        if (interruptPrevious) {
            stopImmediately()
            stopRequested.set(false)
        } else if (stopRequested.get()) {
            return@withContext AudioPlaybackResult.Interrupted
        }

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
        synchronized(this@AudioPlayer) { activeTrack = track }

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

    override fun openPlaybackStream(
        sampleRate: Int,
        onInterrupted: () -> Unit,
    ): StreamingAudioSink? = openStream(sampleRate, onInterrupted)

    /**
     * Opens a streaming PCM playback handle for incremental TTS playback.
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
        var track: AudioTrack? = null
        var started = false
        runCatching {
            runOnAudioThreadBlocking {
                val created = createTrack(sampleRate) ?: return@runOnAudioThreadBlocking
                synchronized(this@AudioPlayer) { activeTrack = created }
                track = created
                runCatching {
                    created.play()
                    started = true
                }.onFailure {
                    releaseIfActive(created)
                    track = null
                }
            }
        }
        val readyTrack = track ?: run {
            abandonFocus()
            return null
        }
        if (!started) {
            abandonFocus()
            return null
        }
        return PcmPlaybackStream(
            track = readyTrack,
            sampleRate = sampleRate,
            stopFlag = stopRequested,
            onRelease = {
                releaseIfActive(readyTrack)
                abandonFocus()
            },
            runOnAudioThread = ::runOnAudioThreadBlocking,
        )
    }

    override fun resetStopFlag() {
        stopRequested.set(false)
    }

    override fun stopImmediately() {
        stopRequested.set(true)
        val track = synchronized(this) { activeTrack }
        if (track != null) {
            // Pause and flush immediately to unblock any active WRITE_BLOCKING call.
            // Final release() is performed once by the owning playPcm/PcmPlaybackStream path.
            runCatching { track.pause() }
            runCatching { track.flush() }
        }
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

    private fun buildAudioAttributes(): AudioAttributes {
        val usage = if (communicationModeActive) {
            AudioAttributes.USAGE_VOICE_COMMUNICATION
        } else {
            AudioAttributes.USAGE_ASSISTANT
        }
        return AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    private fun createTrack(sampleRate: Int): AudioTrack? {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) return null
        val bufferSize = maxOf(minBuffer * 4, 16384)
        val attributes = buildAudioAttributes()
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

    private fun routeToSpeakerIfNoHeadset(manager: AudioManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = manager.availableCommunicationDevices
            val hasExternalHeadset = devices.any { device ->
                device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    device.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
            if (!hasExternalHeadset) {
                val speaker = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (speaker != null) {
                    val ok = manager.setCommunicationDevice(speaker)
                    Log.d(TAG, "Speaker communication device selected=$ok")
                }
            }
        } else {
            val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val hasExternalHeadset = outputs.any { device ->
                device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    device.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
            if (!hasExternalHeadset) {
                @Suppress("DEPRECATION")
                manager.isSpeakerphoneOn = true
            }
        }
    }

    private fun restoreAudioRouting(manager: AudioManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            manager.clearCommunicationDevice()
        } else {
            @Suppress("DEPRECATION")
            manager.isSpeakerphoneOn = savedSpeakerphoneOn
        }
    }

    private fun requestFocus(onFocusLost: () -> Unit): Boolean {
        val manager = audioManager ?: return true
        val attributes = buildAudioAttributes()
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
