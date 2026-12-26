package com.dristi.app

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.chat.MessageStatus
import com.dristi.app.data.chat.Role
import com.dristi.app.data.chat.ToolCallRecord
import com.dristi.app.data.settings.VoiceSettings
import com.dristi.app.data.voice.SttEvent
import com.dristi.app.data.voice.SttSession
import com.dristi.app.data.voice.SttSessionFactory
import com.dristi.app.data.voice.TtsSynthesizer
import com.dristi.app.data.voice.TtsVoiceOptions
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.domain.chat.ChatEvent
import com.dristi.app.domain.chat.ChatService
import com.dristi.app.domain.voice.VoiceSessionManager
import com.dristi.app.domain.voice.VoiceSessionState
import com.dristi.app.platform.audio.AudioCaptureController
import com.dristi.app.platform.audio.AudioPlaybackController
import com.dristi.app.platform.audio.AudioPlaybackResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceSessionManagerTest {

    private class FakeSttSession(
        private val openError: AppError? = null,
    ) : SttSession {
        val channel = Channel<SttEvent>(Channel.UNLIMITED)
        var closed = false
        val sentChunks = mutableListOf<ByteArray>()

        override val events: Flow<SttEvent> = channel.receiveAsFlow()
        override suspend fun awaitOpen(): AppError? = openError
        override fun sendAudioChunk(pcmBytes: ByteArray): Boolean {
            sentChunks += pcmBytes
            return !closed
        }
        override fun sendPing(): Boolean = !closed
        override fun sendEnd() {}
        override fun close() {
            closed = true
            channel.close()
        }
    }

    private class FakeCapture : AudioCaptureController {
        override var isCapturing: Boolean = false
        var micMuted = false
        var stopped = false

        override fun setMuted(muted: Boolean) {
            micMuted = muted
        }

        override fun start(
            scope: CoroutineScope,
            useEchoCancellation: Boolean,
            onChunk: suspend (ByteArray) -> Unit,
            onError: (AppError) -> Unit,
        ): Boolean {
            isCapturing = true
            stopped = false
            return true
        }

        override fun stop() {
            isCapturing = false
            stopped = true
        }
    }

    private class FakePlayer(
        private val gate: CompletableDeferred<Unit>? = null,
    ) : AudioPlaybackController {
        var playedCount = 0
        var stoppedImmediately = false

        override suspend fun playPcm(
            pcmBytes: ByteArray,
            sampleRate: Int,
            onInterrupted: () -> Unit,
        ): AudioPlaybackResult {
            playedCount++
            gate?.await()
            return if (stoppedImmediately) {
                AudioPlaybackResult.Interrupted
            } else {
                AudioPlaybackResult.Completed
            }
        }

        override fun stopImmediately() {
            stoppedImmediately = true
        }
    }

    private class FakeTts(
        private val gate: CompletableDeferred<Unit>? = null,
    ) : TtsSynthesizer {
        var cancelled = false
        var lastText: String? = null
        var lastLanguage: String? = null
        var lastOptions: TtsVoiceOptions? = null

        override suspend fun synthesizeFull(
            text: String,
            apiKey: String,
            languageCode: String,
            options: TtsVoiceOptions,
        ): AppResult<ByteArray> {
            lastText = text
            lastLanguage = languageCode
            lastOptions = options
            gate?.await()
            return AppResult.Success(byteArrayOf(0, 1, 2, 3))
        }

        override fun synthesizeStream(
            text: String,
            apiKey: String,
            languageCode: String,
            options: TtsVoiceOptions,
        ): Flow<AppResult<ByteArray>> = flow {
            emit(synthesizeFull(text, apiKey, languageCode, options))
        }

        override fun cancel() {
            cancelled = true
        }
    }

    private class RecordingCallbacks : VoiceSessionManager.TurnCallbacks {
        val userTurns = mutableListOf<String>()
        val assistantReplies = mutableListOf<String>()
        val assistantErrors = mutableListOf<AppError>()

        override suspend fun onUserTurnFinalized(
            turnId: Long,
            text: String,
            languageCode: String?,
        ): List<ChatMessage> {
            userTurns += text
            return listOf(ChatMessage("$turnId", Role.USER, text, 1L, MessageStatus.COMPLETE))
        }

        override suspend fun onAssistantReplyCompleted(
            turnId: Long,
            text: String,
            reasoning: String?,
            toolCalls: List<ToolCallRecord>,
        ) {
            assistantReplies += text
        }

        override suspend fun onAssistantReplyFailed(turnId: Long, error: AppError) {
            assistantErrors += error
        }
    }

    @Test
    fun missingApiKeyTransitionsToError() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val manager = VoiceSessionManager(
            apiKeyProvider = { "" },
            voiceSettingsProvider = { VoiceSettings() },
            sttSessionFactory = SttSessionFactory { _, _ -> FakeSttSession() },
            voiceChatService = object : ChatService {
                override fun send(history: List<ChatMessage>): Flow<ChatEvent> = flow {}
            },
            ttsSynthesizer = FakeTts(),
            audioCapture = FakeCapture(),
            audioPlayer = FakePlayer(),
            dispatcher = dispatcher,
            externalScope = backgroundScope,
        )

        manager.start(RecordingCallbacks())
        runCurrent()
        advanceUntilIdle()

        assertEquals(VoiceSessionState.ERROR, manager.state.value.state)
        assertEquals(AppError.MissingKey, manager.state.value.error)
    }

    @Test
    fun completesFullTurnAndResumesListening() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val stt = FakeSttSession()
        val capture = FakeCapture()
        val player = FakePlayer()
        val tts = FakeTts()
        val callbacks = RecordingCallbacks()

        val manager = VoiceSessionManager(
            apiKeyProvider = { "test-key" },
            voiceSettingsProvider = { VoiceSettings(bargeInEnabled = false) },
            sttSessionFactory = SttSessionFactory { _, _ -> stt },
            voiceChatService = object : ChatService {
                override fun send(history: List<ChatMessage>): Flow<ChatEvent> = flow {
                    emit(ChatEvent.Started)
                    emit(ChatEvent.Completed("Namaste! How can I help?"))
                }
            },
            ttsSynthesizer = tts,
            audioCapture = capture,
            audioPlayer = player,
            dispatcher = dispatcher,
            externalScope = backgroundScope,
        )

        manager.start(callbacks)
        runCurrent()
        advanceUntilIdle()
        assertEquals(VoiceSessionState.LISTENING, manager.state.value.state)

        stt.channel.send(SttEvent.PartialTranscript("hello"))
        runCurrent()
        advanceUntilIdle()
        assertEquals("hello", manager.state.value.partialTranscript)

        stt.channel.send(SttEvent.FinalTranscript("hello dristi", "en-IN"))
        runCurrent()
        advanceUntilIdle()

        assertEquals(listOf("hello dristi"), callbacks.userTurns)
        assertEquals(listOf("Namaste! How can I help?"), callbacks.assistantReplies)
        assertEquals("Namaste! How can I help?", tts.lastText)
        assertEquals(1, player.playedCount)
        assertFalse(capture.micMuted)
        assertEquals(VoiceSessionState.LISTENING, manager.state.value.state)
        assertEquals("", manager.state.value.partialTranscript)

        manager.stop()
        assertEquals(VoiceSessionState.STOPPED, manager.state.value.state)
        assertTrue(capture.stopped)
        assertTrue(stt.closed)
    }

    @Test
    fun bargeInSpeechStartCancelsOldPlaybackAndReturnsToListening() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val stt = FakeSttSession()
        val capture = FakeCapture()
        val playbackGate = CompletableDeferred<Unit>()
        val player = FakePlayer(gate = playbackGate)
        val tts = FakeTts()
        val callbacks = RecordingCallbacks()

        val manager = VoiceSessionManager(
            apiKeyProvider = { "test-key" },
            voiceSettingsProvider = { VoiceSettings(bargeInEnabled = true) },
            sttSessionFactory = SttSessionFactory { _, _ -> stt },
            voiceChatService = object : ChatService {
                override fun send(history: List<ChatMessage>): Flow<ChatEvent> = flow {
                    emit(ChatEvent.Completed("First long answer that gets interrupted."))
                }
            },
            ttsSynthesizer = tts,
            audioCapture = capture,
            audioPlayer = player,
            dispatcher = dispatcher,
            externalScope = backgroundScope,
        )

        manager.start(callbacks)
        runCurrent()
        advanceUntilIdle()
        assertEquals(VoiceSessionState.LISTENING, manager.state.value.state)

        stt.channel.send(SttEvent.FinalTranscript("tell me a story", "en-IN"))
        runCurrent()
        advanceUntilIdle()
        assertEquals(VoiceSessionState.SPEAKING, manager.state.value.state)

        stt.channel.send(SttEvent.SpeechStart)
        runCurrent()
        advanceUntilIdle()

        assertTrue(player.stoppedImmediately)
        assertTrue(tts.cancelled)
        assertEquals(VoiceSessionState.LISTENING, manager.state.value.state)

        playbackGate.complete(Unit)
        manager.stop()
    }

    @Test
    fun sttSocketDropSurfacesErrorAndReleasesResources() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val stt = FakeSttSession()
        val capture = FakeCapture()

        val manager = VoiceSessionManager(
            apiKeyProvider = { "test-key" },
            voiceSettingsProvider = { VoiceSettings() },
            sttSessionFactory = SttSessionFactory { _, _ -> stt },
            voiceChatService = object : ChatService {
                override fun send(history: List<ChatMessage>): Flow<ChatEvent> = flow {}
            },
            ttsSynthesizer = FakeTts(),
            audioCapture = capture,
            audioPlayer = FakePlayer(),
            dispatcher = dispatcher,
            externalScope = backgroundScope,
        )

        manager.start(RecordingCallbacks())
        runCurrent()
        advanceUntilIdle()
        assertEquals(VoiceSessionState.LISTENING, manager.state.value.state)

        stt.channel.send(SttEvent.Closed(1006, "network drop"))
        runCurrent()
        advanceUntilIdle()

        assertEquals(VoiceSessionState.ERROR, manager.state.value.state)
        assertEquals(AppError.SocketDropped(1006), manager.state.value.error)
        assertTrue(capture.stopped)
        assertTrue(stt.closed)
    }

    @Test
    fun caseOneSendsNativeVoiceToTtsAndEnglishDisplayToChat() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val stt = FakeSttSession()
        val tts = FakeTts()
        val callbacks = RecordingCallbacks()
        var lastPrompt = ""

        val manager = VoiceSessionManager(
            apiKeyProvider = { "test-key" },
            voiceSettingsProvider = {
                VoiceSettings(
                    autoDetectLanguage = true,
                    outputMode = VoiceOutputMode.ENGLISH_TRANSLITERATED,
                    ttsPace = 1.25f,
                    ttsPitch = 0.1f,
                    ttsLoudness = 1.3f,
                    ttsTemperature = 0.4f,
                )
            },
            sttSessionFactory = SttSessionFactory { _, lang ->
                assertEquals("auto", lang)
                stt
            },
            voiceChatService = object : ChatService {
                override fun send(history: List<ChatMessage>): Flow<ChatEvent> = flow {
                    emit(
                        ChatEvent.Completed(
                            """{"language_code":"hi-IN","voice_text":"नमस्ते, मैं मदद करने के लिए तैयार हूँ।","display_text":"Namaste, I am ready to help you. (Extra info in English)"}""",
                        ),
                    )
                }
            },
            ttsSynthesizer = tts,
            audioCapture = FakeCapture(),
            audioPlayer = FakePlayer(),
            onSystemPromptUpdate = { lastPrompt = it },
            dispatcher = dispatcher,
            externalScope = backgroundScope,
        )

        manager.start(callbacks)
        runCurrent()
        advanceUntilIdle()

        stt.channel.send(SttEvent.FinalTranscript("नमस्ते", "hi-IN"))
        runCurrent()
        advanceUntilIdle()

        assertTrue(lastPrompt.contains("CASE I"))
        assertTrue(lastPrompt.contains("hi-IN"))
        assertEquals("hi-IN", tts.lastLanguage)
        assertEquals("नमस्ते, मैं मदद करने के लिए तैयार हूँ।", tts.lastText)
        assertEquals(1.25f, tts.lastOptions?.pace)
        assertEquals(0.1f, tts.lastOptions?.pitch)
        assertEquals(1.3f, tts.lastOptions?.loudness)
        assertEquals(0.4f, tts.lastOptions?.temperature)
        assertEquals(
            listOf("Namaste, I am ready to help you. (Extra info in English)"),
            callbacks.assistantReplies,
        )
        assertEquals("hi-IN", manager.state.value.detectedLanguageCode)

        manager.stop()
    }
}
