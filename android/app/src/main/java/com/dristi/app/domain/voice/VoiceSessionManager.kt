package com.dristi.app.domain.voice

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.core.log.Log
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.chat.ToolCallRecord
import com.dristi.app.data.settings.VoiceSettings
import com.dristi.app.data.voice.DualVoiceResponseParser
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.SpeechTextSanitizer
import com.dristi.app.data.voice.SttEvent
import com.dristi.app.data.voice.SttSession
import com.dristi.app.data.voice.SttSessionFactory
import com.dristi.app.data.voice.TtsSynthesizer
import com.dristi.app.data.voice.TtsVoiceOptions
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.domain.chat.ChatEvent
import com.dristi.app.domain.chat.ChatService
import com.dristi.app.platform.audio.AudioCaptureController
import com.dristi.app.platform.audio.AudioPlaybackController
import com.dristi.app.platform.audio.AudioPlaybackResult
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Coordinates the continuous Gemini Live-style voice conversation loop:
 *
 * `IDLE → CONNECTING → LISTENING → PROCESSING → SPEAKING → LISTENING`
 *
 * Guarantees:
 * - Only one active recording session and STT WebSocket at a time.
 * - Generation counter (`turnId`) ensures stale LLM/TTS responses never overwrite or play after newer turns.
 * - Clean resource teardown (corountines, AudioRecord, AudioTrack, STT/TTS WebSockets) on stop or error.
 * - Built-in barge-in support: when enabled, `SttEvent.SpeechStart` interrupts playback, cancels TTS/LLM,
 *   and starts listening for the new turn immediately.
 */
class VoiceSessionManager(
    private val apiKeyProvider: suspend () -> String,
    private val voiceSettingsProvider: suspend () -> VoiceSettings,
    private val sttSessionFactory: SttSessionFactory,
    private val voiceChatService: ChatService,
    private val ttsSynthesizer: TtsSynthesizer,
    private val audioCapture: AudioCaptureController,
    private val audioPlayer: AudioPlaybackController,
    private val onSystemPromptUpdate: (String) -> Unit = {},
    private val onUsageTurnCompleted: suspend () -> Unit = {},
    private val onUsageSttSeconds: suspend (Double) -> Unit = {},
    private val onUsageTtsChars: suspend (Int) -> Unit = {},
    private val onQuotaExhausted: suspend () -> Unit = {},
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val externalScope: CoroutineScope? = null,
) {
    interface TurnCallbacks {
        /**
         * Persists the finalized user utterance and returns the updated conversation history
         * to send to the voice LLM.
         */
        suspend fun onUserTurnFinalized(turnId: Long, text: String, languageCode: String?): List<ChatMessage>
        suspend fun onAssistantReplyCompleted(
            turnId: Long,
            text: String,
            reasoning: String?,
            toolCalls: List<ToolCallRecord>,
        )
        suspend fun onAssistantReplyFailed(turnId: Long, error: AppError)
    }

    private val ownScope = externalScope ?: CoroutineScope(SupervisorJob() + dispatcher)
    private val turnIdGenerator = AtomicLong(0L)
    private val activeTurnId = AtomicLong(0L)
    private val sessionActive = AtomicBoolean(false)

    private var sessionJob: Job? = null
    private var turnJob: Job? = null
    private var activeSttSession: SttSession? = null
    private var activeCallbacks: TurnCallbacks? = null
    private var currentApiKey: String = ""
    private var currentSettings: VoiceSettings = VoiceSettings()

    private val _state = MutableStateFlow(VoiceSessionSnapshot())
    val state: StateFlow<VoiceSessionSnapshot> = _state.asStateFlow()

    fun start(callbacks: TurnCallbacks) {
        // Ensure any prior session is completely released before starting a new one.
        tearDownResources(finalState = null)

        sessionActive.set(true)
        activeCallbacks = callbacks
        _state.value = VoiceSessionSnapshot(state = VoiceSessionState.CONNECTING)

        sessionJob = ownScope.launch(dispatcher) {
            try {
                val apiKey = apiKeyProvider().trim()
                if (apiKey.isEmpty()) {
                    failSession(AppError.MissingKey)
                    return@launch
                }
                val settings = voiceSettingsProvider()
                currentApiKey = apiKey
                currentSettings = settings
                _state.update {
                    it.copy(
                        bargeInEnabled = settings.bargeInEnabled,
                        autoDetectLanguage = settings.autoDetectLanguage,
                        outputMode = settings.outputMode,
                        detectedLanguageCode = null,
                    )
                }

                val initialSttLang = if (settings.autoDetectLanguage) {
                    SarvamVoiceConfig.STT_LANGUAGE_AUTO
                } else {
                    settings.languageCode
                }

                val sttSession = sttSessionFactory.create(
                    apiKey = apiKey,
                    languageCode = initialSttLang,
                )
                activeSttSession = sttSession

                val openError = sttSession.awaitOpen()
                if (openError != null) {
                    if (sessionActive.get()) {
                        failSession(openError)
                    }
                    return@launch
                }

                if (!sessionActive.get()) {
                    sttSession.close()
                    return@launch
                }

                val captureStarted = audioCapture.start(
                    scope = this,
                    useEchoCancellation = settings.bargeInEnabled,
                    onChunk = { pcmChunk ->
                        if (sessionActive.get() && activeSttSession === sttSession) {
                            sttSession.sendAudioChunk(pcmChunk)
                        }
                    },
                    onError = { err ->
                        ownScope.launch(dispatcher) {
                            if (sessionActive.get()) {
                                failSession(err)
                            }
                        }
                    },
                )
                if (!captureStarted) {
                    failSession(AppError.AudioRecordError("Microphone capture is already running"))
                    return@launch
                }

                _state.update {
                    it.copy(
                        state = VoiceSessionState.LISTENING,
                        partialTranscript = "",
                        error = null,
                    )
                }

                sttSession.events.collect { event ->
                    if (!sessionActive.get()) return@collect
                    handleSttEvent(event, callbacks)
                }
            } catch (_: CancellationException) {
                // Normal session stop.
            } catch (e: Exception) {
                Log.e(TAG, "Voice session error: ${e.message}", e)
                if (sessionActive.get()) {
                    failSession(AppError.VoiceServiceError("Voice", e.message ?: "Unexpected error"))
                }
            }
        }
    }

    fun stop() {
        Log.d(TAG, "Stopping voice session")
        tearDownResources(finalState = VoiceSessionState.STOPPED)
    }

    fun setOutputModeLive(mode: VoiceOutputMode) {
        currentSettings = currentSettings.copy(outputMode = mode)
        _state.update { it.copy(outputMode = mode) }
    }

    fun resetToIdle() {
        if (!sessionActive.get()) {
            _state.value = VoiceSessionSnapshot(state = VoiceSessionState.IDLE)
        }
    }

    private suspend fun handleSttEvent(event: SttEvent, callbacks: TurnCallbacks) {
        when (event) {
            is SttEvent.SessionBegin -> {
                Log.d(TAG, "STT session started")
            }
            SttEvent.SpeechStart -> {
                val current = _state.value.state
                if (currentSettings.bargeInEnabled &&
                    (current == VoiceSessionState.SPEAKING || current == VoiceSessionState.PROCESSING)
                ) {
                    Log.d(TAG, "Barge-in detected: interrupting active turn")
                    cancelCurrentTurn()
                    audioCapture.setMuted(false)
                    _state.update {
                        it.copy(
                            state = VoiceSessionState.LISTENING,
                            partialTranscript = "",
                            error = null,
                            activeTurnId = activeTurnId.get(),
                        )
                    }
                }
            }
            SttEvent.SpeechEnd -> Unit
            is SttEvent.PartialTranscript -> {
                val current = _state.value.state
                if (current == VoiceSessionState.LISTENING || currentSettings.bargeInEnabled) {
                    _state.update { it.copy(partialTranscript = event.text) }
                }
            }
            is SttEvent.FinalTranscript -> {
                val text = event.text.trim()
                if (text.isEmpty()) return

                // Ignore echo transcripts if mic was gated while speaking without barge-in.
                if (!currentSettings.bargeInEnabled && _state.value.state != VoiceSessionState.LISTENING) {
                    Log.d(TAG, "Ignoring final transcript received outside LISTENING state")
                    return
                }

                startTurn(
                    utterance = text,
                    languageCode = event.languageCode,
                    callbacks = callbacks,
                )
            }
            is SttEvent.SessionEnd -> {
                event.audioDurationSeconds?.let { seconds ->
                    if (seconds > 0.0) {
                        ownScope.launch(dispatcher) { onUsageSttSeconds(seconds) }
                    }
                }
                if (sessionActive.get()) {
                    tearDownResources(finalState = VoiceSessionState.STOPPED)
                }
            }
            is SttEvent.Error -> {
                if (event.isFatal) {
                    failSession(event.error)
                } else {
                    Log.w(TAG, "Non-fatal STT error ignored")
                }
            }
            is SttEvent.Closed -> {
                if (sessionActive.get()) {
                    failSession(AppError.SocketDropped(event.code))
                }
            }
        }
    }

    private fun startTurn(
        utterance: String,
        languageCode: String?,
        callbacks: TurnCallbacks,
    ) {
        // Cancel any previous turn and bump turnId so stale results cannot leak into this turn.
        cancelCurrentTurn()
        val turnId = turnIdGenerator.incrementAndGet()
        activeTurnId.set(turnId)

        if (!currentSettings.bargeInEnabled) {
            audioCapture.setMuted(true)
        }

        val resolvedSpokenLanguage = languageCode
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals(SarvamVoiceConfig.STT_LANGUAGE_AUTO, ignoreCase = true) }
            ?: SarvamVoiceConfig.inferLanguageFromScript(utterance, currentSettings.languageCode)

        val activeOutputMode = currentSettings.outputMode
        onSystemPromptUpdate(
            SarvamVoiceConfig.buildVoiceSystemPrompt(
                outputMode = activeOutputMode,
                detectedLanguageCode = resolvedSpokenLanguage,
            ),
        )

        _state.update {
            it.copy(
                state = VoiceSessionState.PROCESSING,
                partialTranscript = "",
                detectedLanguageCode = resolvedSpokenLanguage,
                error = null,
                activeTurnId = turnId,
            )
        }

        turnJob = ownScope.launch(dispatcher) {
            try {
                val history = callbacks.onUserTurnFinalized(turnId, utterance, resolvedSpokenLanguage)
                if (!isCurrentTurn(turnId)) return@launch

                var replyText: String? = null
                var replyReasoning: String? = null
                var replyToolCalls: List<ToolCallRecord> = emptyList()
                var llmError: AppError? = null

                voiceChatService.send(history).collect { event ->
                    if (!isCurrentTurn(turnId)) return@collect
                    when (event) {
                        is ChatEvent.ToolCallCompleted -> {
                            replyToolCalls = replyToolCalls + event.record
                        }
                        is ChatEvent.Completed -> {
                            replyText = event.text
                            replyReasoning = event.reasoning
                            if (event.toolCalls.isNotEmpty()) {
                                replyToolCalls = event.toolCalls
                            }
                        }
                        is ChatEvent.Failed -> {
                            llmError = event.error
                        }
                        else -> Unit
                    }
                }

                if (!isCurrentTurn(turnId)) return@launch

                val err = llmError
                if (err != null) {
                    if (err == AppError.InsufficientCredits) {
                        onQuotaExhausted()
                    }
                    callbacks.onAssistantReplyFailed(turnId, err)
                    failSession(err)
                    return@launch
                }

                val assistantRaw = replyText?.trim().orEmpty()
                if (assistantRaw.isEmpty()) {
                    val emptyErr = AppError.MalformedResponse("Assistant returned an empty reply")
                    callbacks.onAssistantReplyFailed(turnId, emptyErr)
                    failSession(emptyErr)
                    return@launch
                }

                val parsed = DualVoiceResponseParser.parse(
                    rawContent = assistantRaw,
                    fallbackLanguageCode = resolvedSpokenLanguage,
                )
                onUsageTurnCompleted()

                // Store/show displayText (English/transliterated in Case I, native in Case II).
                callbacks.onAssistantReplyCompleted(
                    turnId = turnId,
                    text = parsed.displayText,
                    reasoning = replyReasoning,
                    toolCalls = replyToolCalls,
                )
                if (!isCurrentTurn(turnId)) return@launch

                _state.update {
                    it.copy(
                        state = VoiceSessionState.SPEAKING,
                        detectedLanguageCode = parsed.languageCode,
                        partialTranscript = "",
                    )
                }

                // Always speak voiceText in the user's detected spoken language.
                val spokenText = SpeechTextSanitizer.sanitizeForSpeech(parsed.voiceText)
                    .ifEmpty { parsed.voiceText }
                val ttsLanguage = SarvamVoiceConfig.toTtsLanguageCode(
                    code = parsed.languageCode,
                    fallback = resolvedSpokenLanguage,
                )
                val ttsOptions = TtsVoiceOptions(
                    model = currentSettings.ttsModel,
                    speaker = currentSettings.ttsSpeaker,
                    sampleRate = SarvamVoiceConfig.TTS_SAMPLE_RATE,
                    pace = currentSettings.ttsPace,
                    pitch = currentSettings.ttsPitch,
                    loudness = currentSettings.ttsLoudness,
                    temperature = currentSettings.ttsTemperature,
                )

                val audioResult = ttsSynthesizer.synthesizeFull(
                    text = spokenText,
                    apiKey = currentApiKey,
                    languageCode = ttsLanguage,
                    options = ttsOptions,
                )

                if (!isCurrentTurn(turnId)) return@launch

                val pcmBytes = when (audioResult) {
                    is AppResult.Success -> {
                        onUsageTtsChars(spokenText.length)
                        audioResult.value
                    }
                    is AppResult.Failure -> {
                        if (audioResult.error == AppError.InsufficientCredits) {
                            onQuotaExhausted()
                        }
                        failSession(audioResult.error)
                        return@launch
                    }
                }

                val playbackResult = audioPlayer.playPcm(
                    pcmBytes = pcmBytes,
                    sampleRate = SarvamVoiceConfig.TTS_SAMPLE_RATE,
                    onInterrupted = {
                        Log.d(TAG, "Audio focus lost during playback")
                    },
                )

                if (!isCurrentTurn(turnId)) return@launch

                when (playbackResult) {
                    AudioPlaybackResult.Completed, AudioPlaybackResult.Interrupted -> {
                        audioCapture.setMuted(false)
                        _state.update {
                            it.copy(
                                state = VoiceSessionState.LISTENING,
                                partialTranscript = "",
                                error = null,
                            )
                        }
                    }
                    is AudioPlaybackResult.Failed -> {
                        failSession(playbackResult.error)
                    }
                }
            } catch (_: CancellationException) {
                // Cancelled by stop() or barge-in turn switch.
            } catch (e: Exception) {
                Log.e(TAG, "Voice turn failed: ${e.message}", e)
                if (isCurrentTurn(turnId)) {
                    failSession(AppError.VoiceServiceError("Voice", e.message ?: "Turn failed"))
                }
            }
        }
    }

    private fun cancelCurrentTurn(): Long {
        val invalidated = turnIdGenerator.incrementAndGet()
        activeTurnId.set(invalidated)
        turnJob?.cancel()
        turnJob = null
        ttsSynthesizer.cancel()
        audioPlayer.stopImmediately()
        return invalidated
    }

    private fun isCurrentTurn(turnId: Long): Boolean =
        sessionActive.get() && activeTurnId.get() == turnId

    private fun failSession(error: AppError) {
        if (error == AppError.InsufficientCredits) {
            ownScope.launch(dispatcher) { onQuotaExhausted() }
        }
        tearDownResources(finalState = VoiceSessionState.ERROR, error = error)
    }

    private fun tearDownResources(finalState: VoiceSessionState?, error: AppError? = null) {
        sessionActive.set(false)
        cancelCurrentTurn()
        sessionJob?.cancel()
        sessionJob = null
        audioCapture.stop()
        val stt = activeSttSession
        activeSttSession = null
        stt?.close()
        activeCallbacks = null

        if (finalState != null) {
            _state.value = VoiceSessionSnapshot(
                state = finalState,
                partialTranscript = "",
                detectedLanguageCode = _state.value.detectedLanguageCode,
                autoDetectLanguage = currentSettings.autoDetectLanguage,
                outputMode = currentSettings.outputMode,
                error = error,
                bargeInEnabled = currentSettings.bargeInEnabled,
                activeTurnId = activeTurnId.get(),
            )
        }
    }

    companion object {
        private const val TAG = "VoiceSessionManager"
    }
}
