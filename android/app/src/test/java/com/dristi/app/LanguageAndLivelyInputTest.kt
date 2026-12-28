package com.dristi.app

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.chat.ConversationVoiceSettingsEntity
import com.dristi.app.data.chat.ToolCallRecord
import com.dristi.app.data.routing.PrismRouter
import com.dristi.app.data.settings.VoiceSettings
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.SttEvent
import com.dristi.app.data.voice.SttSession
import com.dristi.app.data.voice.SttSessionFactory
import com.dristi.app.data.voice.TtsSynthesizer
import com.dristi.app.data.voice.TtsVoiceOptions
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.domain.chat.ChatEvent
import com.dristi.app.domain.chat.ChatService
import com.dristi.app.domain.routing.RouteDecision
import com.dristi.app.domain.routing.RouteIntent
import com.dristi.app.domain.routing.TurnContext
import com.dristi.app.domain.routing.TurnModality
import com.dristi.app.domain.tools.ActiveConversationElement
import com.dristi.app.domain.tools.ToolOrigin
import com.dristi.app.domain.tools.ToolPermissionGate
import com.dristi.app.domain.tools.ToolRegistry
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.voice.ExplicitLanguageCommand
import com.dristi.app.domain.voice.LanguageSwitchDetector
import com.dristi.app.domain.voice.VoiceController
import com.dristi.app.domain.voice.VoiceSessionManager
import com.dristi.app.domain.voice.VoiceSessionState
import com.dristi.app.domain.voice.VoiceSettingsResolver
import com.dristi.app.domain.voice.VoiceStateSnapshot
import com.dristi.app.platform.audio.AudioCaptureController
import com.dristi.app.platform.audio.AudioPlaybackController
import com.dristi.app.platform.audio.AudioPlaybackResult
import com.dristi.app.platform.tools.SetVoiceLanguageTool
import com.dristi.app.platform.tools.VoiceToolStore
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
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LanguageAndLivelyInputTest {

    private class FakeSttSession(val lang: String) : SttSession {
        val channel = Channel<SttEvent>(Channel.UNLIMITED)
        override val events: Flow<SttEvent> = channel.receiveAsFlow()
        override suspend fun awaitOpen(): AppError? = null
        override fun sendAudioChunk(pcmBytes: ByteArray): Boolean = true
        override fun sendPing(): Boolean = true
        override fun sendEnd() {}
        override fun close() {
            channel.close()
        }
    }

    private class FakeCapture : AudioCaptureController {
        override var isCapturing: Boolean = false
        override fun setMuted(muted: Boolean) {}
        override fun start(
            scope: CoroutineScope,
            useEchoCancellation: Boolean,
            onChunk: suspend (ByteArray) -> Unit,
            onError: (AppError) -> Unit,
        ): Boolean {
            isCapturing = true
            return true
        }
        override fun stop() {
            isCapturing = false
        }
    }

    private class FakePlayer : AudioPlaybackController {
        var playCalls = 0
        override suspend fun playPcm(
            pcmBytes: ByteArray,
            sampleRate: Int,
            onInterrupted: () -> Unit,
        ): AudioPlaybackResult {
            playCalls++
            return AudioPlaybackResult.Completed
        }
        override fun stopImmediately() {}
    }

    private class FakeTts : TtsSynthesizer {
        val calls = mutableListOf<Triple<String, String, TtsVoiceOptions>>()
        override fun synthesizeStream(
            text: String,
            apiKey: String,
            languageCode: String,
            options: TtsVoiceOptions,
        ): Flow<AppResult<ByteArray>> = flow {
            calls += Triple(text, languageCode, options)
            emit(AppResult.Success(ByteArray(64)))
        }
        override suspend fun synthesizeFull(
            text: String,
            apiKey: String,
            languageCode: String,
            options: TtsVoiceOptions,
        ): AppResult<ByteArray> {
            calls += Triple(text, languageCode, options)
            return AppResult.Success(ByteArray(64))
        }
        override fun cancel() {}
    }

    private class FakeStore(var global: VoiceSettings = VoiceSettings()) : VoiceToolStore {
        val overrides = mutableMapOf<String, ConversationVoiceSettingsEntity>()
        override suspend fun resolveSettings(conversationId: String?): VoiceSettings =
            VoiceSettingsResolver.merge(global, conversationId?.let { overrides[it] })
        override suspend fun saveLanguageOverride(conversationId: String?, languageCode: String?, lock: Boolean?) {
            if (conversationId.isNullOrBlank()) {
                global = global.copy(
                    languageCode = languageCode ?: global.languageCode,
                    languageLocked = lock ?: global.languageLocked,
                    autoDetectLanguage = !(lock ?: global.languageLocked),
                )
            } else {
                val cur = overrides[conversationId] ?: ConversationVoiceSettingsEntity(conversationId)
                overrides[conversationId] = cur.copy(
                    languageCode = languageCode ?: cur.languageCode,
                    languageLocked = lock ?: cur.languageLocked,
                )
            }
        }
        override suspend fun saveModelOverride(conversationId: String?, modelId: String, speakerId: String, saveAsDefault: Boolean) {}
        override suspend fun saveSpeakerOverride(conversationId: String?, speakerId: String) {}
    }

    private class FakeController : VoiceController {
        var lastLanguage: Pair<String, Boolean?>? = null
        var snap = VoiceController.defaultSnapshot(activeConversationId = "chat-1", sessionActive = true)
        override fun voiceState(): VoiceStateSnapshot = snap
        override fun setLanguage(code: String, lock: Boolean?) {
            lastLanguage = code to lock
            snap = snap.copy(
                language = SarvamVoiceConfig.normalizeLanguageCode(code),
                locked = lock ?: snap.locked,
            )
        }
        override fun setModel(modelId: String, speakerId: String?) {}
        override fun setSpeaker(speakerId: String) {}
    }

    // --- F1 / F2: Language detection ---

    @Test
    fun detector_romanizedTeluguWithEnInSttResolvesToTelugu() {
        val lang = LanguageSwitchDetector.inferLanguageFromUtterance(
            text = "Telugulo matladu.",
            sttLanguageCode = "en-IN",
            fallback = "kn-IN",
        )
        assertEquals("te-IN", lang)
    }

    @Test
    fun detector_indicScriptOverridesWrongSttLanguage() {
        assertEquals(
            "te-IN",
            LanguageSwitchDetector.inferLanguageFromUtterance("నమస్కారం ఎలా ఉన్నారు", "en-IN", "kn-IN"),
        )
        assertEquals(
            "kn-IN",
            LanguageSwitchDetector.inferLanguageFromUtterance("ನಮಸ್ಕಾರ ಹೇಗಿದ್ದೀರಾ", "hi-IN", "en-IN"),
        )
        assertEquals(
            "mr-IN",
            LanguageSwitchDetector.inferLanguageFromUtterance("मराठीत बोला नाही मला सांगा", "en-IN", "hi-IN"),
        )
    }

    @Test
    fun detector_ambiguousLatinWithEnInFallsBackToConversationLanguage() {
        val lang = LanguageSwitchDetector.inferLanguageFromUtterance(
            text = "Haan accha",
            sttLanguageCode = "en-IN",
            fallback = "kn-IN",
        )
        assertEquals("kn-IN", lang)
    }

    @Test
    fun detector_explicitEnglishAndIndicSwitchAndAutoCommands() {
        assertEquals(
            ExplicitLanguageCommand.Switch("kn-IN"),
            LanguageSwitchDetector.detectExplicitSwitch("speak in Kannada"),
        )
        assertEquals(
            ExplicitLanguageCommand.Switch("te-IN"),
            LanguageSwitchDetector.detectExplicitSwitch("Telugulo matladu."),
        )
        assertEquals(
            ExplicitLanguageCommand.Switch("ml-IN"),
            LanguageSwitchDetector.detectExplicitSwitch("Switch to Malayalam"),
        )
        assertEquals(
            ExplicitLanguageCommand.Switch("hi-IN"),
            LanguageSwitchDetector.detectExplicitSwitch("हिंदी में बोलो"),
        )
        assertEquals(
            ExplicitLanguageCommand.Switch("kn-IN"),
            LanguageSwitchDetector.detectExplicitSwitch("ಕನ್ನಡದಲ್ಲಿ ಮಾತನಾಡು"),
        )
        assertEquals(
            ExplicitLanguageCommand.Auto,
            LanguageSwitchDetector.detectExplicitSwitch("auto"),
        )
        assertEquals(
            ExplicitLanguageCommand.Auto,
            LanguageSwitchDetector.detectExplicitSwitch("switch to auto detect"),
        )
    }

    // --- F3 / H3: System prompt ---

    @Test
    fun systemPrompt_enforcesCurrentUtteranceAndSameTurnSwitch() {
        val autoPrompt = SarvamVoiceConfig.buildVoiceSystemPrompt(
            outputMode = VoiceOutputMode.NATIVE,
            detectedLanguageCode = "te-IN",
            languageLocked = false,
        )
        assertTrue(autoPrompt.contains("CURRENT utterance"))
        assertTrue(autoPrompt.contains("Ignore the language of previous turns"))
        assertTrue(autoPrompt.contains("NEVER mix scripts"))
        assertTrue(autoPrompt.contains("SAME turn"))
    }

    // --- H1: SetVoiceLanguageTool default lock = true ---

    @Test
    fun setVoiceLanguageTool_locksByDefaultWhenOmittedAndUnlocksOnAuto() = runTest {
        val store = FakeStore()
        val controller = FakeController()
        val registry = ToolRegistry(
            tools = listOf(SetVoiceLanguageTool(store, controller)),
            permissionGate = object : ToolPermissionGate {
                override suspend fun isEnabled(permissionId: String) = true
            },
        )

        val switchRes = withContext(ActiveConversationElement("chat-1")) {
            registry.execute(
                "set_voice_language",
                buildJsonObject { put("language_code", "kn-IN") },
                origin = ToolOrigin.INTERACTIVE,
            )
        }
        assertTrue(switchRes is ToolResult.Success)
        val obj = Json.parseToJsonElement((switchRes as ToolResult.Success).text).jsonObject
        assertEquals("kn-IN", obj["language"]!!.jsonPrimitive.content)
        assertTrue(obj["locked"]!!.jsonPrimitive.boolean)
        assertEquals(true, store.overrides["chat-1"]?.languageLocked)
        assertEquals("kn-IN" to true, controller.lastLanguage)

        val autoRes = withContext(ActiveConversationElement("chat-1")) {
            registry.execute(
                "set_voice_language",
                buildJsonObject { put("language_code", "auto") },
                origin = ToolOrigin.INTERACTIVE,
            )
        }
        assertTrue(autoRes is ToolResult.Success)
        val autoObj = Json.parseToJsonElement((autoRes as ToolResult.Success).text).jsonObject
        assertFalse(autoObj["locked"]!!.jsonPrimitive.boolean)
        assertEquals(false, store.overrides["chat-1"]?.languageLocked)
    }

    // --- H4: PrismRouter deterministic LANGUAGE_SWITCH intent ---

    @Test
    fun prismRouter_planDetectsLanguageSwitchWithoutNetwork() = runTest {
        val router = PrismRouter(
            apiKeyProvider = { "" }, // Forces no network call
            enabledProvider = { true },
        )
        val plan = router.plan(
            TurnContext(text = "speak in Kannada", modality = TurnModality.VOICE),
        )
        assertEquals(RouteIntent.LANGUAGE_SWITCH, plan.decision.intent)
        assertFalse(plan.decision.usedFallback)
        assertEquals(1.0, plan.decision.probability, 0.001)

        val registry = ToolRegistry(
            tools = listOf(SetVoiceLanguageTool(FakeStore(), FakeController())),
            permissionGate = object : ToolPermissionGate {
                override suspend fun isEnabled(permissionId: String) = true
            },
        )
        val schemas = registry.schemasForDecision(
            RouteDecision(RouteIntent.LANGUAGE_SWITCH, 1.0),
            alwaysIncludeVoiceTools = false,
        )
        assertEquals(1, schemas.size)
    }

    // --- H2 / H4 / F4: VoiceSessionManager pre-routes switch & replies in new language same turn ---

    @Test
    fun sessionManager_explicitSwitchLocksRebuildsPromptAndUsesNewLanguageSameTurn() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val sttSessions = mutableListOf<FakeSttSession>()
        val prompts = mutableListOf<String>()
        val persistedSwitches = mutableListOf<Pair<String, Boolean>>()
        val fakeTts = FakeTts()

        val fakeChat = object : ChatService {
            override fun send(history: List<ChatMessage>): Flow<ChatEvent> = flow {
                // Simulate LLM even returning English JSON tag; session manager must still use kn-IN TTS.
                emit(
                    ChatEvent.Completed(
                        """{"language_code":"en-IN","voice_text":"ಸರಿ, ಈಗ ಕನ್ನಡದಲ್ಲಿ ಮಾತನಾಡುತ್ತೇನೆ.","display_text":"ಸರಿ, ಈಗ ಕನ್ನಡದಲ್ಲಿ ಮಾತನಾಡುತ್ತೇನೆ."}""",
                    ),
                )
            }
        }
        val manager = VoiceSessionManager(
            apiKeyProvider = { "key" },
            voiceSettingsProvider = { VoiceSettings(languageCode = "en-IN", languageLocked = false) },
            sttSessionFactory = SttSessionFactory { _, lang -> FakeSttSession(lang).also { sttSessions += it } },
            voiceChatService = fakeChat,
            ttsSynthesizer = fakeTts,
            audioCapture = FakeCapture(),
            audioPlayer = FakePlayer(),
            onSystemPromptUpdate = { prompts += it },
            dispatcher = dispatcher,
            externalScope = backgroundScope,
        )
        val callbacks = object : VoiceSessionManager.TurnCallbacks {
            override suspend fun onUserTurnFinalized(turnId: Long, text: String, languageCode: String?) = emptyList<ChatMessage>()
            override suspend fun onAssistantReplyCompleted(turnId: Long, text: String, reasoning: String?, toolCalls: List<ToolCallRecord>) {}
            override suspend fun onAssistantReplyFailed(turnId: Long, error: AppError) {}
            override fun onLanguageChanged(code: String, locked: Boolean) {
                persistedSwitches += code to locked
            }
        }

        manager.start(callbacks)
        runCurrent()
        advanceUntilIdle()

        sttSessions[0].channel.trySend(SttEvent.FinalTranscript("speak in Kannada", languageCode = "en-IN"))
        runCurrent()
        advanceUntilIdle()

        assertTrue(manager.state.value.languageLocked)
        assertEquals("kn-IN", manager.state.value.effectiveLanguageCode)
        assertEquals("kn-IN", fakeTts.calls.last().second)
        assertTrue(prompts.last().contains("Kannada (kn-IN)"))
        assertTrue(prompts.last().contains("Language LOCK is ON"))
        assertEquals(listOf("kn-IN" to true), persistedSwitches)
    }

    // --- G1: Lively text input speaks via LLM + TTS even when STT is inactive ---

    @Test
    fun sessionManager_submitTextTurnSpeaksViaTtsWithoutActiveSttSession() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var sttCreated = false
        val fakeTts = FakeTts()
        val fakePlayer = FakePlayer()
        var repliedText: String? = null

        val fakeChat = object : ChatService {
            override fun send(history: List<ChatMessage>): Flow<ChatEvent> = flow {
                emit(
                    ChatEvent.Completed(
                        """{"language_code":"te-IN","voice_text":"నమస్కారం! ఎలా సహాయం చేయగలను?","display_text":"నమస్కారం! ఎలా సహాయం చేయగలను?"}""",
                    ),
                )
            }
        }
        val manager = VoiceSessionManager(
            apiKeyProvider = { "key" },
            voiceSettingsProvider = { VoiceSettings(languageCode = "kn-IN", languageLocked = false) },
            sttSessionFactory = SttSessionFactory { _, lang ->
                sttCreated = true
                FakeSttSession(lang)
            },
            voiceChatService = fakeChat,
            ttsSynthesizer = fakeTts,
            audioCapture = FakeCapture(),
            audioPlayer = fakePlayer,
            dispatcher = dispatcher,
            externalScope = backgroundScope,
        )
        val callbacks = object : VoiceSessionManager.TurnCallbacks {
            override suspend fun onUserTurnFinalized(turnId: Long, text: String, languageCode: String?) = emptyList<ChatMessage>()
            override suspend fun onAssistantReplyCompleted(turnId: Long, text: String, reasoning: String?, toolCalls: List<ToolCallRecord>) {
                repliedText = text
            }
            override suspend fun onAssistantReplyFailed(turnId: Long, error: AppError) {}
        }

        manager.submitTextTurn("Telugulo matladu.", callbacks)
        runCurrent()
        advanceUntilIdle()

        assertFalse("Standalone text turn must not start STT/mic", sttCreated)
        assertEquals(1, fakeTts.calls.size)
        assertEquals("te-IN", fakeTts.calls.first().second)
        assertEquals(1, fakePlayer.playCalls)
        assertEquals("నమస్కారం! ఎలా సహాయం చేయగలను?", repliedText)
        assertEquals(VoiceSessionState.IDLE, manager.state.value.state)
        assertEquals("te-IN", manager.state.value.detectedLanguageCode)
        assertTrue(manager.state.value.languageLocked)
    }
}
