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
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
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

/**
 * Coordinates the continuous Gemini Live-style voice conversation loop:
 *
 * `IDLE → CONNECTING → LISTENING → PROCESSING → SPEAKING → LISTENING`
 *
 * Guarantees:
 * - Only one active recording session and STT WebSocket at a time.
 * - Generation counter (`turnId`) ensures stale LLM/TTS responses never overwrite or play after newer turns.
 * - Clean resource teardown (coroutines, AudioRecord, AudioTrack, audio mode, STT/TTS WebSockets) on stop or error.
 * - Built-in barge-in support: when enabled, `SttEvent.SpeechStart`, early `SttEvent.PartialTranscript`,
 *   or `SttEvent.FinalTranscript` interrupts playback, cancels TTS/LLM, and starts listening immediately.
 * - Incremental TTS playback via [AudioPlaybackController.openPlaybackStream] (with `synthesizeFull` fallback).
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
        fun currentConversationId(): String? = null
    }

    private val ownScope = externalScope ?: CoroutineScope(SupervisorJob() + dispatcher)
    private val turnIdGenerator = AtomicLong(0L)
    private val activeTurnId = AtomicLong(0L)
    private val sessionActive = AtomicBoolean(false)
    private val sttBytesStreamed = AtomicLong(0L)
    private val sttBytesFlushed = AtomicLong(0L)
    private val sttDurationReported = AtomicBoolean(false)

    private var sessionJob: Job? = null
    private var turnJob: Job? = null
    private var activeSttSession: SttSession? = null
    private var activeCallbacks: TurnCallbacks? = null
    private var currentApiKey: String = ""
    private var currentSettings: VoiceSettings = VoiceSettings()
    private var sendFailureCount = 0
    @Volatile
    private var lastPartialLanguageCode: String? = null

    private val _state = MutableStateFlow(VoiceSessionSnapshot())
    val state: StateFlow<VoiceSessionSnapshot> = _state.asStateFlow()

    fun start(callbacks: TurnCallbacks) {
        // Ensure any prior session is completely released before starting a new one.
        tearDownResources(finalState = null)

        sessionActive.set(true)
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
                        if (sessionActive.get() && activeSttSession === sttSession) {
                            val ok = sttSession.sendAudioChunk(pcmChunk)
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

                audioCapture.setMuted(false)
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

    fun setTtsSpeakerLive(speakerId: String) {
        val cleaned = speakerId.trim()
        if (cleaned.isEmpty()) return
        currentSettings = currentSettings.copy(ttsSpeaker = cleaned)
    }

    fun resetToIdle() {
        if (!sessionActive.get()) {
            _state.value = VoiceSessionSnapshot(state = VoiceSessionState.IDLE)
        }
    }

    private suspend fun handleSttEvent(event: SttEvent, callbacks: TurnCallbacks) {
        when (event) {
            is SttEvent.SessionBegin -> {
                Log.d(TAG, "STT session started (bargeIn=${currentSettings.bargeInEnabled})")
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
                val detectedLang = cleanLanguageCode(event.languageCode)
                if (detectedLang != null) {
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

                // Prefer final STT language code; carry forward partial STT code before script fallback.
                val resolvedFromStt = cleanLanguageCode(event.languageCode) ?: lastPartialLanguageCode
                lastPartialLanguageCode = null
                startTurn(
                    utterance = text,
                    languageCode = resolvedFromStt,
                    callbacks = callbacks,
                )
            }
            is SttEvent.SessionEnd -> {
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

    private fun interruptForBargeIn(
        reason: String,
        partialText: String,
        detectedLang: String?,
    ) {
        Log.d(TAG, "Barge-in triggered ($reason): interrupting active turn")
        cancelCurrentTurn()
        audioCapture.setMuted(false)
        _state.update {
            it.copy(
                state = VoiceSessionState.LISTENING,
                partialTranscript = partialText,
                detectedLanguageCode = detectedLang ?: it.detectedLanguageCode,
                error = null,
                activeTurnId = activeTurnId.get(),
            )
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
        } else {
            audioCapture.setMuted(false)
        }

        val resolvedSpokenLanguage = cleanLanguageCode(languageCode)
            ?: SarvamVoiceConfig.inferLanguageFromScript(utterance, currentSettings.languageCode)

        val activeOutputMode = currentSettings.outputMode
        onSystemPromptUpdate(
            SarvamVoiceConfig.buildVoiceSystemPrompt(
                outputMode = activeOutputMode,
                detectedLanguageCode = resolvedSpokenLanguage,
                sttMode = currentSettings.sttMode,
            ),
        )

        _state.update {
            it.copy(
                state = VoiceSessionState.PROCESSING,
                partialTranscript = "",
                detectedLanguageCode = resolvedSpokenLanguage,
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
                val history = callbacks.onUserTurnFinalized(turnId, utterance, resolvedSpokenLanguage)
                if (!isCurrentTurn(turnId)) return@launch

                var replyText: String? = null
                var replyReasoning: String? = null
                var replyToolCalls: List<ToolCallRecord> = emptyList()
                var llmError: AppError? = null

                withContext(ActiveConversationElement(callbacks.currentConversationId())) {
                    voiceChatService.send(history).collect { event ->
                    if (!isCurrentTurn(turnId)) return@collect
                    when (event) {
                        is ChatEvent.Thinking -> {
                            replyReasoning = (replyReasoning.orEmpty() + event.text).takeIf { it.isNotBlank() }
                            _state.update { it.copy(assistantReasoning = replyReasoning) }
                        }
                        is ChatEvent.ToolCallStarted -> {
                            val running = com.dristi.app.data.chat.ToolCallRecord(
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

                val parsed = DualVoiceResponseParser.parse(
                    rawContent = assistantRaw,
                    fallbackLanguageCode = resolvedSpokenLanguage,
                )
                onUsageTurnCompleted()
                flushStreamedSttSeconds()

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
                        assistantFullText = parsed.displayText,
                        assistantSpokenProgress = 0f,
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

                val playbackOutcome = speakWithStreamingFallback(
                    turnId = turnId,
                    spokenText = spokenText,
                    ttsLanguage = ttsLanguage,
                    ttsOptions = ttsOptions,
                ) ?: return@launch

                if (!isCurrentTurn(turnId)) return@launch

                when (playbackOutcome) {
                    AudioPlaybackResult.Completed, AudioPlaybackResult.Interrupted -> {
                        audioCapture.setMuted(false)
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

                // Wait briefly for the remaining AudioTrack buffer to finish draining so the last
                // spoken words and on-screen caption finish together before resuming LISTENING.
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
        cancelCurrentTurn()
        sessionJob?.cancel()
        sessionJob = null
        audioCapture.stop()
        audioPlayer.setCommunicationMode(false)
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
        internal const val MIN_BARGE_IN_PARTIAL_CHARS = 2
        private const val PLAYBACK_SYNC_POLL_MS = 50L
        private const val STT_BYTES_PER_SECOND =
            (SarvamVoiceConfig.STT_SAMPLE_RATE * SarvamVoiceConfig.STT_CHANNELS * SarvamVoiceConfig.STT_BYTES_PER_SAMPLE).toDouble()
    }
}
