package com.dristi.app.platform.audio

import android.Manifest
import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import com.dristi.app.core.error.AppError
import com.dristi.app.core.log.Log
import com.dristi.app.data.voice.SarvamVoiceConfig
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

interface AudioCaptureController {
    val isCapturing: Boolean
    fun setMuted(muted: Boolean)
    fun start(
        scope: CoroutineScope,
        useEchoCancellation: Boolean,
        onChunk: suspend (ByteArray) -> Unit,
        onError: (AppError) -> Unit,
    ): Boolean
    fun stop()
}

/**
 * Native Android [AudioRecord] wrapper capturing 16 kHz mono 16-bit PCM in ~20 ms chunks (640 bytes).
 * Guarantees at most one active recording session and releases native resources in a finally block.
 */
class AudioRecorder(
    private val sampleRate: Int = SarvamVoiceConfig.STT_SAMPLE_RATE,
    private val chunkBytes: Int = SarvamVoiceConfig.STT_CHUNK_BYTES,
) : AudioCaptureController {

    private val running = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private var captureJob: Job? = null

    @Volatile
    private var activeRecord: AudioRecord? = null

    @Volatile
    private var echoCanceler: AcousticEchoCanceler? = null

    override val isCapturing: Boolean
        get() = running.get()

    override fun setMuted(muted: Boolean) {
        this.muted.set(muted)
    }

    @SuppressLint("MissingPermission")
    override fun start(
        scope: CoroutineScope,
        useEchoCancellation: Boolean,
        onChunk: suspend (ByteArray) -> Unit,
        onError: (AppError) -> Unit,
    ): Boolean {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "Ignoring start(): microphone capture already active")
            return false
        }
        muted.set(false)

        val job = scope.launch(Dispatchers.IO) {
            var recorder: AudioRecord? = null
            var aec: AcousticEchoCanceler? = null
            try {
                val minBuffer = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
                if (minBuffer == AudioRecord.ERROR_BAD_VALUE || minBuffer == AudioRecord.ERROR || minBuffer <= 0) {
                    onError(AppError.AudioRecordError("Unsupported audio format (${sampleRate}Hz PCM16)"))
                    return@launch
                }

                val bufferSize = maxOf(minBuffer, chunkBytes * 4)
                val audioSource = if (useEchoCancellation) {
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION
                } else {
                    MediaRecorder.AudioSource.VOICE_RECOGNITION
                }

                recorder = AudioRecord(
                    audioSource,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize,
                )
                activeRecord = recorder

                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    onError(AppError.AudioRecordError("AudioRecord failed to initialize"))
                    return@launch
                }

                val aecAvailable = AcousticEchoCanceler.isAvailable()
                if (useEchoCancellation && aecAvailable) {
                    aec = runCatching {
                        AcousticEchoCanceler.create(recorder.audioSessionId)?.apply {
                            enabled = true
                        }
                    }.getOrNull()
                    echoCanceler = aec
                }
                Log.d(
                    TAG,
                    "AudioRecord initialized (source=$audioSource, sampleRate=$sampleRate, chunkBytes=$chunkBytes, bufferSize=$bufferSize, aecRequested=$useEchoCancellation, aecAvailable=$aecAvailable, aecEnabled=${aec?.enabled == true})",
                )

                recorder.startRecording()
                if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    onError(AppError.AudioRecordError("AudioRecord failed to start recording"))
                    return@launch
                }

                val readBuffer = ByteArray(chunkBytes)
                var loggedFirstChunk = false
                while (isActive && running.get()) {
                    val readCount = recorder.read(readBuffer, 0, readBuffer.size)
                    when {
                        readCount > 0 -> {
                            if (!loggedFirstChunk) {
                                loggedFirstChunk = true
                                Log.d(TAG, "First PCM chunk captured (bytes=$readCount, muted=${muted.get()})")
                            }
                            if (!muted.get()) {
                                // Only copy and emit the exact bytes returned by AudioRecord.read().
                                onChunk(readBuffer.copyOf(readCount))
                            }
                        }
                        readCount == AudioRecord.ERROR_INVALID_OPERATION ||
                            readCount == AudioRecord.ERROR_BAD_VALUE ||
                            readCount == AudioRecord.ERROR_DEAD_OBJECT ||
                            readCount == AudioRecord.ERROR -> {
                            if (isActive && running.get()) {
                                onError(AppError.AudioRecordError("Read failed with code $readCount"))
                            }
                            break
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Normal shutdown path.
            } catch (_: SecurityException) {
                onError(AppError.PermissionDenied(Manifest.permission.RECORD_AUDIO))
            } catch (e: Exception) {
                Log.e(TAG, "AudioRecord error: ${e.message}", e)
                if (running.get()) {
                    onError(AppError.AudioRecordError(e.message ?: e.javaClass.simpleName))
                }
            } finally {
                running.set(false)
                releaseIfActive(recorder, aec)
            }
        }
        captureJob = job
        return true
    }

    override fun stop() {
        running.set(false)
        captureJob?.cancel()
        captureJob = null
        val recorder: AudioRecord?
        val aec: AcousticEchoCanceler?
        synchronized(this) {
            recorder = activeRecord
            aec = echoCanceler
            activeRecord = null
            echoCanceler = null
        }
        safeRelease(recorder, aec)
    }

    private fun releaseIfActive(recorder: AudioRecord?, aec: AcousticEchoCanceler?) {
        val shouldReleaseRecorder: Boolean
        val shouldReleaseAec: Boolean
        synchronized(this) {
            shouldReleaseRecorder = recorder != null && activeRecord === recorder
            if (shouldReleaseRecorder) activeRecord = null
            shouldReleaseAec = aec != null && echoCanceler === aec
            if (shouldReleaseAec) echoCanceler = null
        }
        safeRelease(
            if (shouldReleaseRecorder) recorder else null,
            if (shouldReleaseAec) aec else null,
        )
    }

    private fun safeRelease(recorder: AudioRecord?, aec: AcousticEchoCanceler?) {
        runCatching { aec?.release() }
        if (recorder != null) {
            runCatching {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    recorder.stop()
                }
            }
            runCatching { recorder.release() }
        }
    }

    companion object {
        private const val TAG = "AudioRecorder"
    }
}
