package com.dristi.app.platform.audio

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.dristi.app.R
import com.dristi.app.core.error.toUserMessage
import com.dristi.app.core.log.Log
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.SttEvent
import com.dristi.app.data.voice.SttSession
import com.dristi.app.data.voice.SttSessionFactory
import com.dristi.app.domain.lively.SttEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * One-shot dictation controller for the Chat composer mic button.
 *
 * - [SttEngine.ANDROID_ON_DEVICE]: prefers `SpeechRecognizer.createOnDeviceSpeechRecognizer` (API 31+),
 *   falling back to the default system recognizer when on-device recognition is unavailable.
 * - [SttEngine.GOOGLE]: uses the default Android / Google `SpeechRecognizer`.
 * - [SttEngine.SARVAM]: opt-in single-utterance capture via Saaras v4 realtime WebSocket.
 */
class OneShotDictation(
    context: Context,
    private val sttSessionFactory: SttSessionFactory? = null,
    private val apiKeyProvider: (suspend () -> String)? = null,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var speechRecognizer: SpeechRecognizer? = null
    private var sarvamJob: Job? = null
    private var sarvamSession: SttSession? = null
    private var sarvamRecorder: AudioRecorder? = null

    fun start(
        engine: SttEngine,
        languageCode: String,
        onResult: (String) -> Unit,
        onError: (String) -> Unit,
        onFinished: () -> Unit,
    ) {
        stop()
        when (engine) {
            SttEngine.ANDROID_ON_DEVICE -> startAndroidRecognizer(
                preferOnDevice = true,
                languageCode = languageCode,
                onResult = onResult,
                onError = onError,
                onFinished = onFinished,
            )
            SttEngine.GOOGLE -> startAndroidRecognizer(
                preferOnDevice = false,
                languageCode = languageCode,
                onResult = onResult,
                onError = onError,
                onFinished = onFinished,
            )
            SttEngine.SARVAM -> startSarvamOneShot(
                languageCode = languageCode,
                onResult = onResult,
                onError = onError,
                onFinished = onFinished,
            )
        }
    }

    fun stop() {
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            runCatching { speechRecognizer?.cancel() }
            runCatching { speechRecognizer?.destroy() }
            speechRecognizer = null
        }
        stopSarvam()
    }

    fun release() {
        stop()
    }

    private fun startAndroidRecognizer(
        preferOnDevice: Boolean,
        languageCode: String,
        onResult: (String) -> Unit,
        onError: (String) -> Unit,
        onFinished: () -> Unit,
    ) {
        mainHandler.post {
            val recognizer = createRecognizer(preferOnDevice)
            if (recognizer == null) {
                onError(appContext.getString(R.string.dictation_unavailable))
                onFinished()
                return@post
            }
            speechRecognizer = recognizer

            recognizer.setRecognitionListener(
                object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit

                    override fun onError(error: Int) {
                        Log.w(TAG, "SpeechRecognizer error=$error")
                        val message = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH,
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                            -> appContext.getString(R.string.dictation_no_speech)
                            else -> appContext.getString(R.string.dictation_error, error)
                        }
                        destroyRecognizer()
                        onError(message)
                        onFinished()
                    }

                    override fun onResults(results: Bundle?) {
                        val text = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .orEmpty()
                        destroyRecognizer()
                        if (text.isNotEmpty()) {
                            onResult(text)
                        } else {
                            onError(appContext.getString(R.string.dictation_no_speech))
                        }
                        onFinished()
                    }

                    override fun onPartialResults(partialResults: Bundle?) = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                },
            )

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageCode.ifBlank { "en-IN" })
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                if (preferOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
            }

            runCatching { recognizer.startListening(intent) }
                .onFailure { e ->
                    Log.w(TAG, "Failed to start SpeechRecognizer: ${e.message}")
                    destroyRecognizer()
                    onError(appContext.getString(R.string.dictation_unavailable))
                    onFinished()
                }
        }
    }

    private fun createRecognizer(preferOnDevice: Boolean): SpeechRecognizer? {
        if (preferOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)) {
                runCatching { return SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext) }
            }
        }
        return if (SpeechRecognizer.isRecognitionAvailable(appContext)) {
            runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }.getOrNull()
        } else {
            null
        }
    }

    private fun destroyRecognizer() {
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
    }

    private fun startSarvamOneShot(
        languageCode: String,
        onResult: (String) -> Unit,
        onError: (String) -> Unit,
        onFinished: () -> Unit,
    ) {
        val factory = sttSessionFactory
        val keyProvider = apiKeyProvider
        if (factory == null || keyProvider == null) {
            mainHandler.post {
                onError(appContext.getString(R.string.dictation_unavailable))
                onFinished()
            }
            return
        }

        sarvamJob = scope.launch {
            var completed = false
            try {
                val apiKey = keyProvider().trim()
                if (apiKey.isEmpty()) {
                    mainHandler.post {
                        onError(appContext.getString(R.string.err_missing_key))
                        onFinished()
                    }
                    return@launch
                }

                val session = factory.create(
                    apiKey = apiKey,
                    languageCode = SarvamVoiceConfig.toSttLanguageCode(languageCode),
                )
                sarvamSession = session
                val openError = session.awaitOpen()
                if (openError != null) {
                    mainHandler.post {
                        onError(openError.toUserMessage(appContext))
                        onFinished()
                    }
                    return@launch
                }

                val recorder = AudioRecorder()
                sarvamRecorder = recorder
                val started = recorder.start(
                    scope = this,
                    useEchoCancellation = false,
                    onChunk = { chunk -> session.sendAudioChunk(chunk) },
                    onError = { err ->
                        stopSarvam()
                        mainHandler.post {
                            onError(err.toUserMessage(appContext))
                            onFinished()
                        }
                    },
                )
                if (!started) {
                    mainHandler.post {
                        onError(appContext.getString(R.string.err_audio_record_generic))
                        onFinished()
                    }
                    return@launch
                }

                session.events.collect { event ->
                    when (event) {
                        is SttEvent.FinalTranscript -> {
                            val text = event.text.trim()
                            completed = true
                            stopSarvam()
                            mainHandler.post {
                                if (text.isNotEmpty()) {
                                    onResult(text)
                                } else {
                                    onError(appContext.getString(R.string.dictation_no_speech))
                                }
                                onFinished()
                            }
                            return@collect
                        }
                        is SttEvent.Error -> {
                            if (event.isFatal && !completed) {
                                completed = true
                                stopSarvam()
                                mainHandler.post {
                                    onError(event.error.toUserMessage(appContext))
                                    onFinished()
                                }
                                return@collect
                            }
                        }
                        is SttEvent.Closed -> {
                            if (!completed) {
                                completed = true
                                stopSarvam()
                                mainHandler.post { onFinished() }
                                return@collect
                            }
                        }
                        else -> Unit
                    }
                }
            } catch (_: CancellationException) {
                // Stopped by user.
            } catch (e: Exception) {
                Log.w(TAG, "Sarvam one-shot dictation failed: ${e.message}")
                if (!completed) {
                    mainHandler.post {
                        onError(e.message ?: appContext.getString(R.string.dictation_unavailable))
                        onFinished()
                    }
                }
            } finally {
                stopSarvamResources()
            }
        }
    }

    private fun stopSarvam() {
        sarvamJob?.cancel()
        sarvamJob = null
        stopSarvamResources()
    }

    private fun stopSarvamResources() {
        sarvamRecorder?.stop()
        sarvamRecorder = null
        sarvamSession?.close()
        sarvamSession = null
    }

    companion object {
        private const val TAG = "OneShotDictation"
    }
}
