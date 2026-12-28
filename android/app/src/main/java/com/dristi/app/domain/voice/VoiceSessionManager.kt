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
import com.dristi.app.domain.tools.ActiveConversationElement
import com.dristi.app.platform.audio.AudioCaptureController
import com.dristi.app.platform.audio.AudioPlaybackController
import com.dristi.app.platform.audio.AudioPlaybackResult
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Coordinates the continuous Gemini Live-style voice conversation loop:
 *
 * `IDLE → CONNECTING → LISTENING → PROCESSING → SPEAKING → LISTENING`
 *
 * Phase E guarantees:
 * - Supports `AUTO` vs `LOCKED(code)` language state.
 * - Resolves per-conversation overrides via [VoiceSettingsResolver] when provided.
 * - Implements [VoiceController] so LLM tools and UI can inspect/change language, model, and speaker.
 * - Language/STT reconnects and speaker/model swaps apply cleanly **between turns** (never mid-turn).
 * - Only one active recording session and STT WebSocket at a time; generation counter (`turnId`)
 *   prevents stale LLM/TTS responses from leaking across turns.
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
    private val voiceSettingsResolver: VoiceSettingsResolver? = null,
    private val mayuraTranslator: com.dristi.app.domain.translate.TranslationProvider? = null,
    private val voiceCloneSynthesizer: (suspend (apiKey: String, text: String, languageCode: String, voiceId: String) -> AppResult<ByteArray>)? = null,
    private val visualSourceProvider: () -> com.dristi.app.domain.vision.VisualSource = { com.dristi.app.domain.vision.VisualSource.NONE },
    private val liveSceneProvider: () -> String? = { null },
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val externalScope: CoroutineScope? = null,
) : VoiceController {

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
        fun onLanguageChanged(code: String, locked: Boolean) {}
        fun currentConversationId(): String? = null
    }

    private val ownScope = externalScope ?: CoroutineScope(SupervisorJob() + dispatcher)
    private val turnIdGenerator = AtomicLong(0L)
    private val activeTurnId = AtomicLong(0L)
    private val sessionActive = AtomicBoolean(false)
    private val standaloneTextTurnActive = AtomicBoolean(false)
    private val sttBytesStreamed = AtomicLong(0L)
    private val sttBytesFlushed = AtomicLong(0L)
    private val sttDurationReported = AtomicBoolean(false)
    private val pendingSttReconnectLanguage = AtomicReference<String?>(null)
    private val pausedForAudioFocus = AtomicBoolean(false)
    private val userMicMuted = AtomicBoolean(false)
    private val userSpeakerMuted = AtomicBoolean(false)

    private var sessionJob: Job? = null
    private var sttCollectJob: Job? = null
    private var reconnectJob: Job? = null
    private var turnJob: Job? = null

    @Volatile
    private var activeSttSession: SttSession? = null

    @Volatile
    private var connectedSttLanguage: String = SarvamVoiceConfig.STT_LANGUAGE_AUTO

    @Volatile
    private var activeCallbacks: TurnCallbacks? = null

    @Volatile
    private var currentApiKey: String = ""

    @Volatile
    private var currentSettings: VoiceSettings = VoiceSettings()

    @Volatile
    private var lastPartialLanguageCode: String? = null

    @Volatile
    private var sendFailureCount = 0

    private val _state = MutableStateFlow(VoiceSessionSnapshot())
    val state: StateFlow<VoiceSessionSnapshot> = _state.asStateFlow()

    override fun voiceState(): VoiceStateSnapshot {
        val snap = _state.value
        val settings = currentSettings
        val activeLang = if (settings.languageLocked) {
            SarvamVoiceConfig.normalizeLanguageCode(settings.languageCode)
        } else {
            SarvamVoiceConfig.normalizeLanguageCode(
                snap.detectedLanguageCode ?: settings.languageCode,
            )
        }
        return VoiceController.defaultSnapshot(
            language = activeLang,
            locked = settings.languageLocked,
            ttsModel = settings.ttsModel,
            ttsSpeaker = settings.ttsSpeaker,
            sttMode = settings.sttMode.wireValue,
            outputMode = settings.outputMode.name,
            sessionActive = sessionActive.get(),
            activeConversationId = activeCallbacks?.currentConversationId(),
        )
    }

    override fun setLanguage(code: String, lock: Boolean?) {
        val isAutoRequest = code.trim().equals(SarvamVoiceConfig.STT_LANGUAGE_AUTO, ignoreCase = true)
        val newLocked = when {
            isAutoRequest -> false
            lock != null -> lock
            else -> currentSettings.languageLocked
        }
        val canonical = if (isAutoRequest) {
            SarvamVoiceConfig.normalizeLanguageCode(currentSettings.languageCode)
        } else {
            SarvamVoiceConfig.normalizeLanguageCode(code)
        }
        if (!SarvamVoiceConfig.isSupportedLanguageCode(canonical)) {
            Log.w(TAG, "Ignoring unsupported language code: $code")
            return
        }

        val pickedSpeaker = SarvamVoiceConfig.pickSpeakerForLanguage(
            modelId = currentSettings.ttsModel,
            languageCode = canonical,
            currentSpeakerId = currentSettings.ttsSpeaker,
        ).id

        currentSettings = currentSettings.copy(
            languageCode = canonical,
            languageLocked = newLocked,
            autoDetectLanguage = !newLocked,
            ttsSpeaker = pickedSpeaker,
        )

        onSystemPromptUpdate(
            SarvamVoiceConfig.buildVoiceSystemPrompt(
                outputMode = currentSettings.outputMode,
                detectedLanguageCode = canonical,
                sttMode = currentSettings.sttMode,
                languageLocked = newLocked,
                visualSource = visualSourceProvider(),
                liveSceneSummary = liveSceneProvider(),
            ),
        )

        _state.update {
            it.copy(
                effectiveLanguageCode = canonical,
                detectedLanguageCode = canonical,
                languageLocked = newLocked,
                autoDetectLanguage = !newLocked,
                ttsSpeaker = pickedSpeaker,
            )
        }

        val targetSttLang = if (newLocked) {
            SarvamVoiceConfig.toSttLanguageCode(canonical)
        } else {
            SarvamVoiceConfig.STT_LANGUAGE_AUTO
        }

        if (sessionActive.get() && targetSttLang != connectedSttLanguage) {
            val snapshot = _state.value
            val isBetweenTurns = snapshot.state == VoiceSessionState.LISTENING &&
                snapshot.partialTranscript.isBlank()
            if (isBetweenTurns) {
                pendingSttReconnectLanguage.set(null)
                scheduleSttReconnect(targetSttLang)
            } else {
                // Defer STT reconnect until the current turn finishes so no partial audio/text is lost.
                pendingSttReconnectLanguage.set(targetSttLang)
                Log.d(TAG, "Queued STT reconnect to lang=$targetSttLang for between turns")
            }
        }
    }

    override fun setModel(modelId: String, speakerId: String?) {
        val model = SarvamVoiceConfig.SUPPORTED_TTS_MODELS.firstOrNull { it.id == modelId } ?: return
        val resolvedSpeaker = when {
            !speakerId.isNullOrBlank() &&
                SarvamVoiceConfig.isSpeakerCompatibleWithModel(model.id, speakerId) -> speakerId.trim()
            else -> SarvamVoiceConfig.pickSpeakerForLanguage(
                modelId = model.id,
                languageCode = voiceState().language,
                currentSpeakerId = null,
            ).id
        }
        currentSettings = currentSettings.copy(
            ttsModel = model.id,
            ttsSpeaker = resolvedSpeaker,
        )
        _state.update {
            it.copy(
                ttsModel = model.id,
                ttsSpeaker = resolvedSpeaker,
            )
        }
    }

    override fun setSpeaker(speakerId: String) {
        val cleaned = speakerId.trim()
        if (cleaned.isEmpty()) return
        if (!SarvamVoiceConfig.isSpeakerCompatibleWithModel(currentSettings.ttsModel, cleaned)) {
            Log.w(TAG, "Speaker '$cleaned' is incompatible with model '${currentSettings.ttsModel}'")
            return
        }
        currentSettings = currentSettings.copy(ttsSpeaker = cleaned)
        _state.update { it.copy(ttsSpeaker = cleaned) }
    }

    fun start(callbacks: TurnCallbacks) {
        // Ensure any prior session is completely released before starting a new one.
        tearDownResources(finalState = null)

        sessionActive.set(true)
        pausedForAudioFocus.set(false)
        pendingSttReconnectLanguage.set(null)
        sttBytesStreamed.set(0L)
        sttBytesFlushed.set(0L)
        sttDurationReported.set(false)
        sendFailureCount = 0
        lastPartialLanguageCode = null
        activeCallbacks = callbacks
        _state.value = VoiceSessionSnapshot(state = VoiceSessionState.CONNECTING)

        sessionJob = ownScope.launch(dispatcher) {
            try {
                val apiKey = apiKeyProvider().trim()
                if (apiKey.isEmpty()) {
                    failSession(AppError.MissingKey)
                    return@launch
                }
                val convId = callbacks.currentConversationId()
                val settings = voiceSettingsResolver?.resolve(convId) ?: voiceSettingsProvider()
                val effectiveLang = SarvamVoiceConfig.normalizeLanguageCode(settings.languageCode)
                val initialSttLang = if (settings.languageLocked || !settings.autoDetectLanguage) {
                    SarvamVoiceConfig.toSttLanguageCode(effectiveLang)
                } else {
                    SarvamVoiceConfig.STT_LANGUAGE_AUTO
                }

                currentApiKey = apiKey
                currentSettings = settings.copy(languageCode = effectiveLang)
                connectedSttLanguage = initialSttLang

                _state.update {
                    it.copy(
                        bargeInEnabled = settings.bargeInEnabled,
                        autoDetectLanguage = settings.autoDetectLanguage && !settings.languageLocked,
                        languageLocked = settings.languageLocked,
                        outputMode = settings.outputMode,
                        sttMode = settings.sttMode,
                        ttsModel = settings.ttsModel,
                        ttsSpeaker = settings.ttsSpeaker,
                        effectiveLanguageCode = effectiveLang,
                        detectedLanguageCode = if (settings.languageLocked) effectiveLang else null,
                    )
                }

                onSystemPromptUpdate(
                    SarvamVoiceConfig.buildVoiceSystemPrompt(
                        outputMode = settings.outputMode,
                        detectedLanguageCode = effectiveLang,
                        sttMode = settings.sttMode,
                        languageLocked = settings.languageLocked,
                        visualSource = visualSourceProvider(),
                        liveSceneSummary = liveSceneProvider(),
                    ),
                )

                val sttSession = sttSessionFactory.create(
                    apiKey = apiKey,
                    languageCode = initialSttLang,
                    sttMode = settings.sttMode.wireValue,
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

                // Enter MODE_IN_COMMUNICATION before creating AudioRecord so Android AEC links
                // against the active playback stream during full-duplex voice barge-in.
                audioPlayer.setCommunicationMode(settings.bargeInEnabled)

                val captureStarted = audioCapture.start(
                    scope = this,
                    useEchoCancellation = settings.bargeInEnabled,
                    onChunk = { pcmChunk ->
                        val currentStt = activeSttSession
                        if (sessionActive.get() && !pausedForAudioFocus.get() && currentStt != null) {
                            val ok = currentStt.sendAudioChunk(pcmChunk)
                            if (ok) {
                                sttBytesStreamed.addAndGet(pcmChunk.size.toLong())
                            } else {
                                sendFailureCount++
                                if (sendFailureCount == 1 || sendFailureCount % 50 == 0) {
                                    Log.w(TAG, "Failed to forward PCM chunk to STT (count=$sendFailureCount)")
                                }
                            }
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

                audioCapture.setMuted(userMicMuted.get())
                _state.update {
                    it.copy(
                        state = VoiceSessionState.LISTENING,
                        partialTranscript = "",
                        error = null,
                        isMicMuted = userMicMuted.get(),
                        isSpeakerMuted = userSpeakerMuted.get(),
                    )
                }

                startCollectingStt(sttSession, callbacks)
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

    /**
     * Feeds a typed message from Lively into the exact same LLM -> tools -> DualVoiceResponseParser
     * -> Bulbul TTS -> playback pipeline used for live speech turns. Works both while a live mic
     * session is active and standalone (without starting STT/mic capture).
     */
    fun submitTextTurn(text: String, callbacks: TurnCallbacks) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return

        activeCallbacks = callbacks
        if (sessionActive.get()) {
            startTurn(
                utterance = cleaned,
                languageCode = null,
                callbacks = callbacks,
                isStandaloneTextTurn = false,
            )
            return
        }

        // Cancel any previous standalone turn and resolve API key + voice settings lazily.
        cancelCurrentTurn()
        standaloneTextTurnActive.set(true)
        _state.update {
            it.copy(
                state = VoiceSessionState.PROCESSING,
                partialTranscript = "",
                error = null,
                assistantFullText = "",
                assistantSpokenProgress = 0f,
                activeToolName = null,
                assistantReasoning = null,
                toolCalls = emptyList(),
            )
        }
        ownScope.launch(dispatcher) {
            try {
                val apiKey = apiKeyProvider().trim()
                if (apiKey.isEmpty()) {
                    failSession(AppError.MissingKey)
                    return@launch
                }
                val convId = callbacks.currentConversationId()
                val settings = voiceSettingsResolver?.resolve(convId) ?: voiceSettingsProvider()
                val effectiveLang = SarvamVoiceConfig.normalizeLanguageCode(settings.languageCode)
                currentApiKey = apiKey
                currentSettings = settings.copy(languageCode = effectiveLang)
                _state.update {
                    it.copy(
                        bargeInEnabled = settings.bargeInEnabled,
                        autoDetectLanguage = settings.autoDetectLanguage && !settings.languageLocked,
                        languageLocked = settings.languageLocked,
                        outputMode = settings.outputMode,
                        sttMode = settings.sttMode,
                        ttsModel = settings.ttsModel,
                        ttsSpeaker = settings.ttsSpeaker,
                        effectiveLanguageCode = effectiveLang,
                        detectedLanguageCode = if (settings.languageLocked) effectiveLang else it.detectedLanguageCode,
                    )
                }
                startTurn(
                    utterance = cleaned,
                    languageCode = null,
                    callbacks = callbacks,
                    isStandaloneTextTurn = true,
                )
            } catch (_: CancellationException) {
                standaloneTextTurnActive.set(false)
            } catch (e: Exception) {
                Log.e(TAG, "Standalone text turn setup failed: ${e.message}", e)
                failSession(AppError.VoiceServiceError("Voice", e.message ?: "Unexpected error"))
            }
        }
    }

    fun pauseForAudioFocus() {
        if (!sessionActive.get()) return
        pausedForAudioFocus.set(true)
        audioCapture.setMuted(true)
        audioPlayer.stopImmediately()
        Log.d(TAG, "Voice session paused due to transient audio focus loss")
    }

    fun resumeFromAudioFocus() {
        if (!sessionActive.get()) return
        pausedForAudioFocus.set(false)
        if (!userMicMuted.get() && (_state.value.state == VoiceSessionState.LISTENING || currentSettings.bargeInEnabled)) {
            audioCapture.setMuted(false)
        }
        Log.d(TAG, "Voice session resumed after audio focus gain")
    }

    fun setMicMuted(muted: Boolean) {
        userMicMuted.set(muted)
        if (sessionActive.get()) {
            audioCapture.setMuted(muted || pausedForAudioFocus.get())
        }
        _state.update { it.copy(isMicMuted = muted) }
    }

    fun setSpeakerMuted(muted: Boolean) {
        userSpeakerMuted.set(muted)
        if (muted) {
            audioPlayer.stopImmediately()
        }
        _state.update { it.copy(isSpeakerMuted = muted) }
    }

    fun stop() {
        Log.d(TAG, "Stopping voice session")
        tearDownResources(finalState = VoiceSessionState.STOPPED)
    }

    fun setOutputModeLive(mode: VoiceOutputMode) {
        currentSettings = currentSettings.copy(outputMode = mode)
        _state.update { it.copy(outputMode = mode) }
    }

    fun setTtsSpeakerLive(speakerId: String) {
        setSpeaker(speakerId)
    }

    fun refreshSystemPrompt() {
        val snap = _state.value
        val activeLang = if (currentSettings.languageLocked) {
            SarvamVoiceConfig.normalizeLanguageCode(currentSettings.languageCode)
        } else {
            SarvamVoiceConfig.normalizeLanguageCode(snap.detectedLanguageCode ?: currentSettings.languageCode)
        }
        onSystemPromptUpdate(
            SarvamVoiceConfig.buildVoiceSystemPrompt(
                outputMode = currentSettings.outputMode,
                detectedLanguageCode = activeLang,
                sttMode = currentSettings.sttMode,
                languageLocked = currentSettings.languageLocked,
                visualSource = visualSourceProvider(),
                liveSceneSummary = liveSceneProvider(),
            ),
        )
    }

    fun resetToIdle() {
        if (!sessionActive.get()) {
            _state.value = VoiceSessionSnapshot(state = VoiceSessionState.IDLE)
        }
    }

    private fun startCollectingStt(sttSession: SttSession, callbacks: TurnCallbacks) {
        sttCollectJob?.cancel()
        sttCollectJob = ownScope.launch(dispatcher) {
            try {
                sttSession.events.collect { event ->
                    if (!sessionActive.get() || activeSttSession !== sttSession) return@collect
                    handleSttEvent(event, callbacks, sttSession)
                }
            } catch (_: CancellationException) {
                // Normal stop or seamless STT reconnect.
            }
        }
    }

    private fun scheduleSttReconnect(targetSttLang: String) {
        if (!sessionActive.get() || currentApiKey.isBlank()) return
        val callbacks = activeCallbacks ?: return
        reconnectJob?.cancel()
        reconnectJob = ownScope.launch(dispatcher) {
            try {
                Log.d(TAG, "Reconnecting STT WebSocket for lang=$targetSttLang")
                val newStt = sttSessionFactory.create(
                    apiKey = currentApiKey,
                    languageCode = targetSttLang,
                    sttMode = currentSettings.sttMode.wireValue,
                )
                val openError = newStt.awaitOpen()
                if (openError != null || !sessionActive.get()) {
                    newStt.close()
                    if (openError != null) {
                        Log.w(TAG, "STT reconnect failed ($openError); keeping existing session")
                    }
                    return@launch
                }
                val oldStt = activeSttSession
                activeSttSession = newStt
                connectedSttLanguage = targetSttLang
                lastPartialLanguageCode = null
                startCollectingStt(newStt, callbacks)
                oldStt?.close()
                Log.d(TAG, "STT WebSocket switched cleanly to lang=$targetSttLang")
            } catch (_: CancellationException) {
                // Cancelled by stop() or a newer reconnect request.
            } catch (e: Exception) {
                Log.w(TAG, "Unexpected STT reconnect error: ${e.message}")
            }
        }
    }

    private fun applyPendingSttReconnectIfAny() {
        val pending = pendingSttReconnectLanguage.getAndSet(null) ?: return
        if (pending != connectedSttLanguage && sessionActive.get()) {
            scheduleSttReconnect(pending)
        }
    }

    private suspend fun handleSttEvent(
        event: SttEvent,
        callbacks: TurnCallbacks,
        sourceSession: SttSession,
    ) {
        when (event) {
            is SttEvent.SessionBegin -> {
                Log.d(TAG, "STT session started (bargeIn=${currentSettings.bargeInEnabled}, lang=$connectedSttLanguage)")
            }
            SttEvent.SpeechStart -> {
                lastPartialLanguageCode = null
                val current = _state.value.state
                if (currentSettings.bargeInEnabled &&
                    (current == VoiceSessionState.SPEAKING || current == VoiceSessionState.PROCESSING)
                ) {
                    interruptForBargeIn(reason = "vad.speech_start", partialText = "", detectedLang = null)
                }
            }
            SttEvent.SpeechEnd -> Unit
            is SttEvent.PartialTranscript -> {
                val current = _state.value.state
                val trimmed = event.text.trim()
                val detectedLang = if (currentSettings.languageLocked) {
                    SarvamVoiceConfig.normalizeLanguageCode(currentSettings.languageCode)
                } else {
                    val fallback = _state.value.detectedLanguageCode ?: currentSettings.languageCode
                    LanguageSwitchDetector.inferLanguageFromUtterance(
                        text = event.text,
                        sttLanguageCode = event.languageCode,
                        fallback = fallback,
                    )
                }
                if (detectedLang != null && !currentSettings.languageLocked) {
                    lastPartialLanguageCode = detectedLang
                }

                if (currentSettings.bargeInEnabled &&
                    (current == VoiceSessionState.SPEAKING || current == VoiceSessionState.PROCESSING) &&
                    trimmed.length >= MIN_BARGE_IN_PARTIAL_CHARS
                ) {
                    interruptForBargeIn(
                        reason = "transcript.partial",
                        partialText = event.text,
                        detectedLang = detectedLang,
                    )
                } else if (current == VoiceSessionState.LISTENING) {
                    _state.update {
                        it.copy(
                            partialTranscript = event.text,
                            detectedLanguageCode = detectedLang ?: it.detectedLanguageCode,
                            effectiveLanguageCode = detectedLang ?: it.effectiveLanguageCode,
                        )
                    }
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

                // When locked, always ignore STT-reported language code and enforce the locked code.
                val resolvedFromStt = if (currentSettings.languageLocked) {
                    SarvamVoiceConfig.normalizeLanguageCode(currentSettings.languageCode)
                } else {
                    cleanLanguageCode(event.languageCode) ?: lastPartialLanguageCode
                }
                lastPartialLanguageCode = null
                startTurn(
                    utterance = text,
                    languageCode = resolvedFromStt,
                    callbacks = callbacks,
                )
            }
            is SttEvent.SessionEnd -> {
                if (activeSttSession !== sourceSession) return
                val reported = event.audioDurationSeconds
                if (reported != null && reported > 0.0) {
                    val alreadyFlushedSec = sttBytesFlushed.get().toDouble() / STT_BYTES_PER_SECOND
                    val remaining = reported - alreadyFlushedSec
                    sttDurationReported.set(true)
                    if (remaining > 0.05) {
                        ownScope.launch(dispatcher) { onUsageSttSeconds(remaining) }
                    }
                } else {
                    flushStreamedSttSeconds()
                }
                if (sessionActive.get()) {
                    tearDownResources(finalState = VoiceSessionState.STOPPED)
                }
            }
            is SttEvent.Error -> {
                if (activeSttSession !== sourceSession) return
                if (event.isFatal) {
                    failSession(event.error)
                } else {
                    Log.w(TAG, "Non-fatal STT error ignored")
                }
            }
            is SttEvent.Closed -> {
                if (activeSttSession !== sourceSession) return
                if (sessionActive.get()) {
                    failSession(AppError.SocketDropped(event.code))
                }
            }
        }
    }

    private fun interruptForBargeIn(
        reason: String,
        partialText: String,
        detectedLang: String?,
    ) {
        Log.d(TAG, "Barge-in triggered ($reason): interrupting active turn")
        cancelCurrentTurn()
        audioCapture.setMuted(userMicMuted.get() || pausedForAudioFocus.get())
        _state.update {
            it.copy(
                state = VoiceSessionState.LISTENING,
                partialTranscript = partialText,
                detectedLanguageCode = detectedLang ?: it.detectedLanguageCode,
                effectiveLanguageCode = detectedLang ?: it.effectiveLanguageCode,
                error = null,
                activeTurnId = activeTurnId.get(),
            )
        }
    }

    private fun startTurn(
        utterance: String,
        languageCode: String?,
        callbacks: TurnCallbacks,
        isStandaloneTextTurn: Boolean = false,
    ) {
        // Cancel any previous turn and bump turnId so stale results cannot leak into this turn.
        cancelCurrentTurn()
        if (isStandaloneTextTurn) {
            standaloneTextTurnActive.set(true)
        }
        val turnId = turnIdGenerator.incrementAndGet()
        activeTurnId.set(turnId)

        if (sessionActive.get()) {
            if (!currentSettings.bargeInEnabled || userMicMuted.get()) {
                audioCapture.setMuted(true)
            } else {
                audioCapture.setMuted(false)
            }
        }

        // H4: Deterministic pre-router for explicit language switch / auto requests before LLM turn.
        val explicitCommand = LanguageSwitchDetector.detectExplicitSwitch(utterance)
        val resolvedSpokenLanguage = when (explicitCommand) {
            is ExplicitLanguageCommand.Switch -> {
                val targetCode = SarvamVoiceConfig.normalizeLanguageCode(explicitCommand.languageCode)
                setLanguage(targetCode, lock = true)
                callbacks.onLanguageChanged(targetCode, true)
                targetCode
            }
            ExplicitLanguageCommand.Auto -> {
                setLanguage(SarvamVoiceConfig.STT_LANGUAGE_AUTO, lock = false)
                val unlockedLang = SarvamVoiceConfig.normalizeLanguageCode(currentSettings.languageCode)
                callbacks.onLanguageChanged(unlockedLang, false)
                unlockedLang
            }
            null -> {
                if (currentSettings.languageLocked) {
                    SarvamVoiceConfig.normalizeLanguageCode(currentSettings.languageCode)
                } else {
                    val detected = LanguageSwitchDetector.inferLanguageFromUtterance(
                        text = utterance,
                        sttLanguageCode = languageCode,
                        fallback = currentSettings.languageCode,
                    )
                    // F4: When auto-detected language changes, re-pick a compatible TTS speaker immediately.
                    if (!detected.equals(currentSettings.languageCode, ignoreCase = true)) {
                        val pickedSpeaker = SarvamVoiceConfig.pickSpeakerForLanguage(
                            modelId = currentSettings.ttsModel,
                            languageCode = detected,
                            currentSpeakerId = currentSettings.ttsSpeaker,
                        ).id
                        currentSettings = currentSettings.copy(
                            languageCode = detected,
                            ttsSpeaker = pickedSpeaker,
                        )
                    }
                    detected
                }
            }
        }

        val activeOutputMode = currentSettings.outputMode
        onSystemPromptUpdate(
            SarvamVoiceConfig.buildVoiceSystemPrompt(
                outputMode = activeOutputMode,
                detectedLanguageCode = resolvedSpokenLanguage,
                sttMode = currentSettings.sttMode,
                languageLocked = currentSettings.languageLocked,
                visualSource = visualSourceProvider(),
                liveSceneSummary = liveSceneProvider(),
            ),
        )

        _state.update {
            it.copy(
                state = VoiceSessionState.PROCESSING,
                partialTranscript = "",
                detectedLanguageCode = resolvedSpokenLanguage,
                effectiveLanguageCode = resolvedSpokenLanguage,
                languageLocked = currentSettings.languageLocked,
                autoDetectLanguage = currentSettings.autoDetectLanguage,
                ttsSpeaker = currentSettings.ttsSpeaker,
                error = null,
                activeTurnId = turnId,
                assistantFullText = "",
                assistantSpokenProgress = 0f,
                activeToolName = null,
                assistantReasoning = null,
                toolCalls = emptyList(),
            )
        }

        turnJob = ownScope.launch(dispatcher) {
            try {
                val langBeforeTurn = currentSettings.languageCode
                val lockBeforeTurn = currentSettings.languageLocked
                val history = callbacks.onUserTurnFinalized(turnId, utterance, resolvedSpokenLanguage)
                if (!isCurrentTurn(turnId)) return@launch

                var replyText: String? = null
                var replyReasoning: String? = null
                var replyToolCalls: List<ToolCallRecord> = emptyList()
                var llmError: AppError? = null

                // Every turn routes through voiceChatService so conversation history,
                // vision tools (`see`/`read_text`), Mayura (`translate_text`), and tool
                // traces always run uniformly.
                withContext(ActiveConversationElement(callbacks.currentConversationId())) {
                    voiceChatService.send(history).collect { event ->
                        if (!isCurrentTurn(turnId)) return@collect
                        when (event) {
                            is ChatEvent.Thinking -> {
                                replyReasoning = (replyReasoning.orEmpty() + event.text).takeIf { it.isNotBlank() }
                                _state.update { it.copy(assistantReasoning = replyReasoning) }
                            }
                            is ChatEvent.ToolCallStarted -> {
                                val running = ToolCallRecord(
                                    id = event.callId,
                                    callId = event.callId,
                                    toolName = event.toolName,
                                    argumentsJson = event.argumentsJson,
                                    resultText = "",
                                    status = com.dristi.app.data.chat.ToolCallStatus.RUNNING,
                                    orderIndex = replyToolCalls.size,
                                )
                                replyToolCalls = replyToolCalls.filterNot { it.callId == event.callId } + running
                                _state.update {
                                    it.copy(
                                        activeToolName = event.toolName,
                                        toolCalls = replyToolCalls,
                                    )
                                }
                            }
                            is ChatEvent.ToolCallCompleted -> {
                                replyToolCalls = replyToolCalls.filterNot { it.callId == event.record.callId } + event.record
                                _state.update {
                                    it.copy(
                                        activeToolName = null,
                                        toolCalls = replyToolCalls,
                                    )
                                }
                            }
                            is ChatEvent.Completed -> {
                                replyText = event.text
                                replyReasoning = event.reasoning ?: replyReasoning
                                if (event.toolCalls.isNotEmpty()) {
                                    replyToolCalls = event.toolCalls
                                }
                                _state.update {
                                    it.copy(
                                        activeToolName = null,
                                        assistantReasoning = replyReasoning,
                                        toolCalls = replyToolCalls,
                                    )
                                }
                            }
                            is ChatEvent.Failed -> {
                                llmError = event.error
                                if (!event.reasoning.isNullOrBlank()) replyReasoning = event.reasoning
                                if (event.toolCalls.isNotEmpty()) replyToolCalls = event.toolCalls
                                _state.update {
                                    it.copy(
                                        activeToolName = null,
                                        assistantReasoning = replyReasoning,
                                        toolCalls = replyToolCalls,
                                    )
                                }
                            }
                            else -> Unit
                        }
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

                // Re-read currentSettings after tool execution so set_voice_language/model/speaker
                // called by the LLM takes effect immediately for this reply's TTS!
                val settingsNow = currentSettings
                val languageChangedDuringTurn =
                    !settingsNow.languageCode.equals(langBeforeTurn, ignoreCase = true) ||
                        settingsNow.languageLocked != lockBeforeTurn
                val useSettingsLanguage = settingsNow.languageLocked || languageChangedDuringTurn
                val effectiveLangForReply = if (useSettingsLanguage) {
                    SarvamVoiceConfig.normalizeLanguageCode(settingsNow.languageCode)
                } else {
                    resolvedSpokenLanguage
                }

                val parsed = DualVoiceResponseParser.parse(
                    rawContent = assistantRaw,
                    fallbackLanguageCode = effectiveLangForReply,
                )
                val finalLanguage = if (useSettingsLanguage) {
                    SarvamVoiceConfig.normalizeLanguageCode(settingsNow.languageCode)
                } else {
                    SarvamVoiceConfig.normalizeLanguageCode(parsed.languageCode)
                }

                onUsageTurnCompleted()
                flushStreamedSttSeconds()

                // Opt-in Mayura display text when outputMode == ENGLISH_TRANSLITERATED.
                val displayText = if (
                    settingsNow.outputMode == VoiceOutputMode.ENGLISH_TRANSLITERATED &&
                    settingsNow.mayuraDisplayText &&
                    mayuraTranslator != null &&
                    parsed.voiceText.isNotBlank()
                ) {
                    val key = runCatching { apiKeyProvider().trim() }.getOrDefault("")
                    if (key.isNotEmpty()) {
                        val tr = runCatching {
                            mayuraTranslator.translate(
                                apiKey = key,
                                text = parsed.voiceText,
                                targetLanguageCode = "en-IN",
                                sourceLanguageCode = finalLanguage,
                                roman = true,
                            )
                        }.getOrNull()
                        (tr as? com.dristi.app.core.error.AppResult.Success)
                            ?.value?.translatedText?.takeIf { it.isNotBlank() }
                            ?: parsed.displayText
                    } else {
                        parsed.displayText
                    }
                } else {
                    parsed.displayText
                }

                // Store/show displayText (English/transliterated in Case I, native in Case II).
                callbacks.onAssistantReplyCompleted(
                    turnId = turnId,
                    text = displayText,
                    reasoning = replyReasoning,
                    toolCalls = replyToolCalls,
                )
                if (!isCurrentTurn(turnId)) return@launch

                // Auto-pick a compatible speaker matching the reply language if the current speaker doesn't match.
                val effectiveSpeaker = SarvamVoiceConfig.pickSpeakerForLanguage(
                    modelId = settingsNow.ttsModel,
                    languageCode = finalLanguage,
                    currentSpeakerId = settingsNow.ttsSpeaker,
                ).id

                _state.update {
                    it.copy(
                        state = VoiceSessionState.SPEAKING,
                        detectedLanguageCode = finalLanguage,
                        effectiveLanguageCode = finalLanguage,
                        languageLocked = settingsNow.languageLocked,
                        ttsModel = settingsNow.ttsModel,
                        ttsSpeaker = effectiveSpeaker,
                        partialTranscript = "",
                        assistantFullText = displayText,
                        assistantSpokenProgress = 0f,
                    )
                }

                // Always speak voiceText in the target spoken language.
                val spokenText = SpeechTextSanitizer.sanitizeForSpeech(parsed.voiceText)
                    .ifEmpty { parsed.voiceText }
                val ttsLanguage = SarvamVoiceConfig.toTtsLanguageCode(
                    code = if (useSettingsLanguage) settingsNow.languageCode else parsed.languageCode,
                    fallback = effectiveLangForReply,
                )
                val ttsOptions = TtsVoiceOptions(
                    model = settingsNow.ttsModel,
                    speaker = if (effectiveSpeaker == SarvamVoiceConfig.MY_VOICE_SPEAKER_ID) {
                        SarvamVoiceConfig.defaultSpeakerForModel(settingsNow.ttsModel)
                    } else {
                        effectiveSpeaker
                    },
                    sampleRate = SarvamVoiceConfig.TTS_SAMPLE_RATE,
                    pace = settingsNow.ttsPace,
                    pitch = settingsNow.ttsPitch,
                    loudness = settingsNow.ttsLoudness,
                    temperature = settingsNow.ttsTemperature,
                )

                Log.i(
                    TAG,
                    "TurnDebug | turnId=$turnId source=${visualSourceProvider()} lang=$finalLanguage ttsLang=$ttsLanguage speakerMuted=${userSpeakerMuted.get()} calls=${replyToolCalls.map { it.toolName }}",
                )

                val playbackOutcome = if (userSpeakerMuted.get()) {
                    AudioPlaybackResult.Completed
                } else if (
                    effectiveSpeaker == SarvamVoiceConfig.MY_VOICE_SPEAKER_ID &&
                    settingsNow.clonedVoiceId.isNotBlank() &&
                    voiceCloneSynthesizer != null
                ) {
                    val clonedRes = runCatching {
                        voiceCloneSynthesizer.invoke(
                            currentApiKey,
                            spokenText,
                            ttsLanguage,
                            settingsNow.clonedVoiceId,
                        )
                    }.getOrNull()
                    val clonedBytes = (clonedRes as? AppResult.Success)?.value
                        ?.let { com.dristi.app.data.voice.VoiceCloneClient.stripWavHeaderIfPresent(it) }
                    if (clonedBytes != null && clonedBytes.isNotEmpty() && isCurrentTurn(turnId)) {
                        onUsageTtsChars(spokenText.length)
                        audioPlayer.playPcm(
                            pcmBytes = clonedBytes,
                            sampleRate = SarvamVoiceConfig.TTS_SAMPLE_RATE,
                            onInterrupted = { Log.d(TAG, "Audio focus lost during cloned-voice playback") },
                        )
                    } else {
                        Log.w(TAG, "Cloned voice synthesis unavailable; falling back to Bulbul TTS")
                        speakWithStreamingFallback(
                            turnId = turnId,
                            spokenText = spokenText,
                            ttsLanguage = ttsLanguage,
                            ttsOptions = ttsOptions,
                        ) ?: return@launch
                    }
                } else {
                    speakWithStreamingFallback(
                        turnId = turnId,
                        spokenText = spokenText,
                        ttsLanguage = ttsLanguage,
                        ttsOptions = ttsOptions,
                    ) ?: return@launch
                }

                if (!isCurrentTurn(turnId)) return@launch

                when (playbackOutcome) {
                    AudioPlaybackResult.Completed, AudioPlaybackResult.Interrupted -> {
                        if (sessionActive.get()) {
                            if (!pausedForAudioFocus.get() && !userMicMuted.get()) {
                                audioCapture.setMuted(false)
                            }
                            _state.update {
                                it.copy(
                                    state = VoiceSessionState.LISTENING,
                                    partialTranscript = "",
                                    error = null,
                                    assistantSpokenProgress = if (playbackOutcome == AudioPlaybackResult.Completed) {
                                        1f
                                    } else {
                                        it.assistantSpokenProgress
                                    },
                                )
                            }
                            // Now that the turn has ended cleanly, execute any queued STT reconnect.
                            applyPendingSttReconnectIfAny()
                        } else {
                            standaloneTextTurnActive.set(false)
                            _state.update {
                                it.copy(
                                    state = VoiceSessionState.IDLE,
                                    partialTranscript = "",
                                    error = null,
                                    assistantSpokenProgress = if (playbackOutcome == AudioPlaybackResult.Completed) {
                                        1f
                                    } else {
                                        it.assistantSpokenProgress
                                    },
                                )
                            }
                        }
                    }
                    is AudioPlaybackResult.Failed -> {
                        failSession(playbackOutcome.error)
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

    /**
     * Pipes incremental TTS PCM chunks directly into [AudioPlaybackController.openPlaybackStream]
     * for minimal first-audio latency. Falls back to `synthesizeFull` + `playPcm` when a controller
     * does not supply a streaming sink.
     *
     * Returns `null` if the turn was cancelled or failed the session directly.
     */
    private suspend fun speakWithStreamingFallback(
        turnId: Long,
        spokenText: String,
        ttsLanguage: String,
        ttsOptions: TtsVoiceOptions,
    ): AudioPlaybackResult? {
        val stream = audioPlayer.openPlaybackStream(
            sampleRate = SarvamVoiceConfig.TTS_SAMPLE_RATE,
            onInterrupted = { Log.d(TAG, "Audio focus lost during streaming playback") },
        )
        if (stream != null) {
            var finishedCleanly = false
            var ttsFailure: AppError? = null
            var playbackFailure: AppError? = null
            var usageRecorded = false
            val streamFinished = AtomicBoolean(false)

            val syncJob = ownScope.launch(dispatcher) {
                while (isActive && isCurrentTurn(turnId)) {
                    val playedMs = stream.playbackPositionMs()
                    val writtenMs = stream.writtenDurationMs()
                    val progress = SpeechTextSync.computeProgress(
                        playedMs = playedMs,
                        writtenMs = writtenMs,
                        spokenCharCount = spokenText.length,
                        streamFinished = streamFinished.get(),
                    )
                    if (progress > _state.value.assistantSpokenProgress) {
                        _state.update { it.copy(assistantSpokenProgress = progress) }
                    }
                    delay(PLAYBACK_SYNC_POLL_MS)
                }
            }

            try {
                ttsSynthesizer.synthesizeStream(
                    text = spokenText,
                    apiKey = currentApiKey,
                    languageCode = ttsLanguage,
                    options = ttsOptions,
                ).collect { chunkResult ->
                    if (!isCurrentTurn(turnId)) return@collect
                    when (chunkResult) {
                        is AppResult.Success -> {
                            val bytes = chunkResult.value
                            if (bytes.isNotEmpty()) {
                                if (!usageRecorded) {
                                    usageRecorded = true
                                    onUsageTtsChars(spokenText.length)
                                }
                                val written = stream.write(bytes)
                                if (written < 0) {
                                    if (isCurrentTurn(turnId)) {
                                        playbackFailure = AppError.AudioPlaybackError(
                                            "Streaming playback write failed (code $written)",
                                        )
                                    }
                                }
                            }
                        }
                        is AppResult.Failure -> {
                            ttsFailure = chunkResult.error
                        }
                    }
                }

                streamFinished.set(true)
                if (!isCurrentTurn(turnId)) return null

                val tErr = ttsFailure
                if (tErr != null) {
                    if (tErr == AppError.InsufficientCredits) {
                        onQuotaExhausted()
                    }
                    failSession(tErr)
                    return null
                }

                val pErr = playbackFailure
                if (pErr != null) {
                    return AudioPlaybackResult.Failed(pErr)
                }

                val remainingMs = (stream.writtenDurationMs() - stream.playbackPositionMs()).coerceIn(0L, 4_000L)
                if (remainingMs > 60L && stream.playbackPositionMs() > 0L) {
                    var waited = 0L
                    while (waited < remainingMs && isCurrentTurn(turnId)) {
                        val playedMs = stream.playbackPositionMs()
                        val writtenMs = stream.writtenDurationMs()
                        val progress = SpeechTextSync.computeProgress(
                            playedMs = playedMs,
                            writtenMs = writtenMs,
                            spokenCharCount = spokenText.length,
                            streamFinished = true,
                        )
                        if (progress > _state.value.assistantSpokenProgress) {
                            _state.update { it.copy(assistantSpokenProgress = progress) }
                        }
                        if (writtenMs > 0L && playedMs >= writtenMs) break
                        delay(PLAYBACK_SYNC_POLL_MS)
                        waited += PLAYBACK_SYNC_POLL_MS
                    }
                }

                if (!isCurrentTurn(turnId)) return null
                _state.update { it.copy(assistantSpokenProgress = 1f) }
                finishedCleanly = true
                stream.finish()
                return AudioPlaybackResult.Completed
            } finally {
                syncJob.cancel()
                if (!finishedCleanly) {
                    stream.abort()
                }
            }
        }

        // Fallback path when no streaming sink is available.
        val audioResult = ttsSynthesizer.synthesizeFull(
            text = spokenText,
            apiKey = currentApiKey,
            languageCode = ttsLanguage,
            options = ttsOptions,
        )
        if (!isCurrentTurn(turnId)) return null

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
                return null
            }
        }

        val totalMs = (pcmBytes.size.toLong() / 2L) * 1000L / SarvamVoiceConfig.TTS_SAMPLE_RATE.toLong()
        val startMs = System.currentTimeMillis()
        val fallbackSyncJob = if (totalMs > 0L) {
            ownScope.launch(dispatcher) {
                while (isActive && isCurrentTurn(turnId)) {
                    val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                    val progress = (elapsed.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                    _state.update { it.copy(assistantSpokenProgress = progress) }
                    if (progress >= 1f) break
                    delay(PLAYBACK_SYNC_POLL_MS)
                }
            }
        } else {
            null
        }

        return try {
            audioPlayer.playPcm(
                pcmBytes = pcmBytes,
                sampleRate = SarvamVoiceConfig.TTS_SAMPLE_RATE,
                onInterrupted = { Log.d(TAG, "Audio focus lost during playback") },
            )
        } finally {
            fallbackSyncJob?.cancel()
        }
    }

    private fun cleanLanguageCode(raw: String?): String? = raw
        ?.trim()
        ?.takeIf {
            it.isNotEmpty() &&
                !it.equals(SarvamVoiceConfig.STT_LANGUAGE_AUTO, ignoreCase = true) &&
                !it.equals("unknown", ignoreCase = true)
        }

    private fun cancelCurrentTurn(): Long {
        val invalidated = turnIdGenerator.incrementAndGet()
        activeTurnId.set(invalidated)
        standaloneTextTurnActive.set(false)
        turnJob?.cancel()
        turnJob = null
        ttsSynthesizer.cancel()
        audioPlayer.stopImmediately()
        return invalidated
    }

    private fun isCurrentTurn(turnId: Long): Boolean =
        (sessionActive.get() || standaloneTextTurnActive.get()) && activeTurnId.get() == turnId

    private fun failSession(error: AppError) {
        if (error == AppError.InsufficientCredits) {
            ownScope.launch(dispatcher) { onQuotaExhausted() }
        }
        if (!sessionActive.get()) {
            standaloneTextTurnActive.set(false)
            val settings = currentSettings
            _state.update {
                it.copy(
                    state = VoiceSessionState.ERROR,
                    error = error,
                    partialTranscript = "",
                    effectiveLanguageCode = SarvamVoiceConfig.normalizeLanguageCode(settings.languageCode),
                    languageLocked = settings.languageLocked,
                    autoDetectLanguage = settings.autoDetectLanguage && !settings.languageLocked,
                    ttsModel = settings.ttsModel,
                    ttsSpeaker = settings.ttsSpeaker,
                )
            }
            return
        }
        tearDownResources(finalState = VoiceSessionState.ERROR, error = error)
    }

    private fun flushStreamedSttSeconds() {
        if (sttDurationReported.get()) return
        val total = sttBytesStreamed.get()
        val prev = sttBytesFlushed.getAndSet(total)
        val deltaBytes = total - prev
        if (deltaBytes > 0L) {
            val seconds = deltaBytes.toDouble() / STT_BYTES_PER_SECOND
            if (seconds > 0.0) {
                ownScope.launch(dispatcher) { onUsageSttSeconds(seconds) }
            }
        }
    }

    private fun tearDownResources(finalState: VoiceSessionState?, error: AppError? = null) {
        flushStreamedSttSeconds()
        sessionActive.set(false)
        standaloneTextTurnActive.set(false)
        pausedForAudioFocus.set(false)
        pendingSttReconnectLanguage.set(null)
        cancelCurrentTurn()
        reconnectJob?.cancel()
        reconnectJob = null
        sttCollectJob?.cancel()
        sttCollectJob = null
        sessionJob?.cancel()
        sessionJob = null
        audioCapture.stop()
        audioPlayer.setCommunicationMode(false)
        val stt = activeSttSession
        activeSttSession = null
        stt?.close()
        activeCallbacks = null

        if (finalState != null) {
            val settings = currentSettings
            _state.value = VoiceSessionSnapshot(
                state = finalState,
                partialTranscript = "",
                detectedLanguageCode = _state.value.detectedLanguageCode,
                effectiveLanguageCode = SarvamVoiceConfig.normalizeLanguageCode(settings.languageCode),
                autoDetectLanguage = settings.autoDetectLanguage && !settings.languageLocked,
                languageLocked = settings.languageLocked,
                outputMode = settings.outputMode,
                sttMode = settings.sttMode,
                ttsModel = settings.ttsModel,
                ttsSpeaker = settings.ttsSpeaker,
                error = error,
                bargeInEnabled = settings.bargeInEnabled,
                activeTurnId = activeTurnId.get(),
            )
        }
    }

    companion object {
        private const val TAG = "VoiceSessionManager"
        internal const val MIN_BARGE_IN_PARTIAL_CHARS = 2
        private const val PLAYBACK_SYNC_POLL_MS = 50L
        private const val STT_BYTES_PER_SECOND =
            (SarvamVoiceConfig.STT_SAMPLE_RATE * SarvamVoiceConfig.STT_CHANNELS * SarvamVoiceConfig.STT_BYTES_PER_SAMPLE).toDouble()
    }
}
