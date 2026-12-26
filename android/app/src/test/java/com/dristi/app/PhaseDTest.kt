package com.dristi.app

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.documents.DocumentDatabase
import com.dristi.app.data.notes.NoteDatabase
import com.dristi.app.data.scheduler.TaskDatabase
import com.dristi.app.data.settings.VoiceSettings
import com.dristi.app.data.voice.SarvamSttClient
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.SttEvent
import com.dristi.app.data.voice.SttMode
import com.dristi.app.data.voice.SttSession
import com.dristi.app.data.voice.SttSessionFactory
import com.dristi.app.data.voice.TtsSynthesizer
import com.dristi.app.data.voice.TtsVoiceOptions
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.domain.chat.ChatEvent
import com.dristi.app.domain.chat.ChatService
import com.dristi.app.domain.scheduler.OfflineToolAllowlist
import com.dristi.app.domain.tools.ActiveConversationElement
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolOrigin
import com.dristi.app.domain.tools.ToolPermissionGate
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolRegistry
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.currentConversationId
import com.dristi.app.domain.tools.schema.JsonSchema
import com.dristi.app.domain.voice.VoiceSessionManager
import com.dristi.app.platform.audio.AudioCaptureController
import com.dristi.app.platform.audio.AudioPlaybackController
import com.dristi.app.platform.audio.AudioPlaybackResult
import com.dristi.app.platform.tools.AlarmTool
import com.dristi.app.platform.tools.GetDeviceTimeTool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class PhaseDTest {

    private val denyAllGate = object : ToolPermissionGate {
        override suspend fun isEnabled(permissionId: String): Boolean = false
    }

    @Test
    fun permissionNone_isExcludedFromPermissionsScreenAndSkipsAgentGate() = runTest {
        assertFalse(ToolPermissions.all.any { it.id == ToolPermissions.NONE })

        val tool = object : Tool {
            override val name = "always_on"
            override val description = "Always available."
            override val params: JsonObject = JsonSchema.objectSchema(emptyMap())
            override val permissionId = ToolPermissions.NONE
            override val permission: String? = null
            override val specialAccess = SpecialAccess.NONE
            override val stateChanging = false
            override suspend fun execute(args: JsonObject) = ToolResult.Success("ok")
        }

        val registry = ToolRegistry(listOf(tool), denyAllGate)
        assertEquals(ToolResult.Success("ok"), registry.execute("always_on", JsonObject(emptyMap()), ToolOrigin.AGENT))
        assertEquals(ToolResult.Success("ok"), registry.execute("always_on", JsonObject(emptyMap()), ToolOrigin.INTERACTIVE))
    }

    @Test
    fun getDeviceTimeTool_returnsCurrentFieldsAndIsOfflineAllowed() = runTest {
        assertTrue(OfflineToolAllowlist.isAllowed("get_device_time"))
        val fixedMs = 1_766_754_000_000L // deterministic epoch
        val tool = GetDeviceTimeTool(
            context = null,
            clock = { fixedMs },
            timeZoneProvider = { TimeZone.getTimeZone("Asia/Kolkata") },
            localeProvider = { Locale.forLanguageTag("en-IN") },
            is24HourProvider = { true },
        )

        val result = tool.execute(JsonObject(emptyMap()))
        assertTrue(result is ToolResult.Success)
        val obj = Json.parseToJsonElement((result as ToolResult.Success).text).jsonObject
        assertEquals(fixedMs, obj["epoch_ms"]?.jsonPrimitive?.long)
        assertEquals("Asia/Kolkata", obj["timezone_id"]?.jsonPrimitive?.content)
        assertEquals("en-IN", obj["locale"]?.jsonPrimitive?.content)
        assertTrue(obj["is_24_hour"]?.jsonPrimitive?.boolean == true)
        assertNotNull(obj["iso"]?.jsonPrimitive?.content)
        assertNotNull(obj["date"]?.jsonPrimitive?.content)
        assertNotNull(obj["day_of_week"]?.jsonPrimitive?.content)
        assertFalse(obj.containsKey("last_known_active_window"))
    }

    @Test
    fun activeConversationElement_propagatesInsideCoroutines() = runTest {
        assertEquals(null, currentConversationId())
        val inside = withContext(ActiveConversationElement("chat-123")) {
            currentConversationId()
        }
        assertEquals("chat-123", inside)
        assertEquals(null, currentConversationId())
    }

    @Test
    fun alarmTool_nextAlarmEpochMs_rollsPastTimeToTomorrow() {
        val base = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 26, 10, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val laterToday = AlarmTool.nextAlarmEpochMs(11, 0, nowMs = base)
        val calLater = Calendar.getInstance().apply { timeInMillis = laterToday }
        assertEquals(26, calLater.get(Calendar.DAY_OF_MONTH))
        assertEquals(11, calLater.get(Calendar.HOUR_OF_DAY))

        val earlierTomorrow = AlarmTool.nextAlarmEpochMs(9, 15, nowMs = base)
        val calTomorrow = Calendar.getInstance().apply { timeInMillis = earlierTomorrow }
        assertEquals(27, calTomorrow.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, calTomorrow.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun sttMode_andWebSocketUrl_supportCodemix() {
        assertEquals(SttMode.TRANSCRIBE, SttMode.parse(null))
        assertEquals(SttMode.TRANSCRIBE, SttMode.parse("transcribe"))
        assertEquals(SttMode.CODEMIX, SttMode.parse("codemix"))
        assertEquals(SttMode.CODEMIX, SttMode.parse("CODEMIX"))

        val defaultUrl = SarvamSttClient.buildSttWebSocketUrl("auto")
        assertTrue(defaultUrl.contains("mode=transcribe"))

        val codemixUrl = SarvamSttClient.buildSttWebSocketUrl("auto", SttMode.CODEMIX.wireValue)
        assertTrue(codemixUrl.contains("mode=codemix"))
    }

    @Test
    fun buildVoiceSystemPrompt_enforcesNativeScriptCodeMixAndChatInternals() {
        val nativePrompt = SarvamVoiceConfig.buildVoiceSystemPrompt(
            outputMode = VoiceOutputMode.NATIVE,
            detectedLanguageCode = "hi-IN",
            sttMode = SttMode.TRANSCRIBE,
        )
        assertTrue(nativePrompt.contains("hi-IN"))
        assertTrue(nativePrompt.contains("native script"))
        assertTrue(nativePrompt.contains("do NOT transliterate"))
        assertTrue(nativePrompt.contains("chat_internals"))

        val codemixPrompt = SarvamVoiceConfig.buildVoiceSystemPrompt(
            outputMode = VoiceOutputMode.NATIVE,
            detectedLanguageCode = "hi-IN",
            sttMode = SttMode.CODEMIX,
        )
        assertTrue(codemixPrompt.contains("code-mixed"))
        assertTrue(codemixPrompt.contains("chat_internals"))
    }

    @Test
    fun roomMigrations_areDefinedForAllPhaseDDatabases() {
        assertNotNull(DocumentDatabase.MIGRATION_1_2)
        assertEquals(1, DocumentDatabase.MIGRATION_1_2.startVersion)
        assertEquals(2, DocumentDatabase.MIGRATION_1_2.endVersion)

        assertNotNull(NoteDatabase.MIGRATION_2_3)
        assertEquals(2, NoteDatabase.MIGRATION_2_3.startVersion)
        assertEquals(3, NoteDatabase.MIGRATION_2_3.endVersion)

        assertNotNull(TaskDatabase.MIGRATION_2_3)
        assertEquals(2, TaskDatabase.MIGRATION_2_3.startVersion)
        assertEquals(3, TaskDatabase.MIGRATION_2_3.endVersion)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun voiceSessionManager_carriesForwardPartialLanguageWhenFinalOmitsIt() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val events = MutableSharedFlow<SttEvent>(extraBufferCapacity = 8)
        var capturedPrompt = ""
        var capturedMode = ""
        var capturedConversationId: String? = null

        val fakeStt = object : SttSession {
            override val events: Flow<SttEvent> = events
            override suspend fun awaitOpen(): AppError? = null
            override fun sendAudioChunk(pcmBytes: ByteArray): Boolean = true
            override fun sendPing(): Boolean = true
            override fun sendEnd() {}
            override fun close() {}
        }

        val fakeChat = object : ChatService {
            override fun send(history: List<ChatMessage>): Flow<ChatEvent> = flow {
                capturedConversationId = currentConversationId()
                emit(
                    ChatEvent.Completed(
                        text = """{"language_code":"hi-IN","voice_text":"नमस्ते","display_text":"नमस्ते"}""",
                    ),
                )
            }
        }

        val fakeTts = object : TtsSynthesizer {
            override fun synthesizeStream(
                text: String,
                apiKey: String,
                languageCode: String,
                options: TtsVoiceOptions,
            ): Flow<AppResult<ByteArray>> = flowOf(AppResult.Success(ByteArray(320)))

            override suspend fun synthesizeFull(
                text: String,
                apiKey: String,
                languageCode: String,
                options: TtsVoiceOptions,
            ): AppResult<ByteArray> = AppResult.Success(ByteArray(320))

            override fun cancel() {}
        }

        val fakeCapture = object : AudioCaptureController {
            override var isCapturing: Boolean = false
            override fun start(
                scope: CoroutineScope,
                useEchoCancellation: Boolean,
                onChunk: suspend (ByteArray) -> Unit,
                onError: (AppError) -> Unit,
            ): Boolean {
                isCapturing = true
                return true
            }
            override fun setMuted(muted: Boolean) {}
            override fun stop() {
                isCapturing = false
            }
        }

        val fakePlayer = object : AudioPlaybackController {
            override suspend fun playPcm(
                pcmBytes: ByteArray,
                sampleRate: Int,
                onInterrupted: () -> Unit,
            ): AudioPlaybackResult = AudioPlaybackResult.Completed

            override fun stopImmediately() {}
        }

        val factory = object : SttSessionFactory {
            override fun create(apiKey: String, languageCode: String): SttSession = fakeStt
            override fun create(apiKey: String, languageCode: String, sttMode: String): SttSession {
                capturedMode = sttMode
                return fakeStt
            }
        }

        val manager = VoiceSessionManager(
            apiKeyProvider = { "sk-test-key" },
            voiceSettingsProvider = {
                VoiceSettings(
                    autoDetectLanguage = true,
                    languageCode = "en-IN",
                    outputMode = VoiceOutputMode.NATIVE,
                    sttMode = SttMode.CODEMIX,
                )
            },
            sttSessionFactory = factory,
            voiceChatService = fakeChat,
            ttsSynthesizer = fakeTts,
            audioCapture = fakeCapture,
            audioPlayer = fakePlayer,
            onSystemPromptUpdate = { capturedPrompt = it },
            dispatcher = testDispatcher,
            externalScope = backgroundScope,
        )

        manager.start(
            object : VoiceSessionManager.TurnCallbacks {
                override suspend fun onUserTurnFinalized(turnId: Long, text: String, languageCode: String?): List<ChatMessage> =
                    emptyList()
                override suspend fun onAssistantReplyCompleted(
                    turnId: Long,
                    text: String,
                    reasoning: String?,
                    toolCalls: List<com.dristi.app.data.chat.ToolCallRecord>,
                ) {}
                override suspend fun onAssistantReplyFailed(turnId: Long, error: AppError) {}
                override fun currentConversationId(): String = "conv-phase-d"
            },
        )
        runCurrent()
        advanceUntilIdle()
        assertEquals(
            "Expected LISTENING, got ${manager.state.value}",
            com.dristi.app.domain.voice.VoiceSessionState.LISTENING,
            manager.state.value.state,
        )

        events.tryEmit(SttEvent.PartialTranscript("namaste", languageCode = "hi-IN"))
        runCurrent()
        advanceUntilIdle()
        events.tryEmit(SttEvent.FinalTranscript("namaste", languageCode = null))
        runCurrent()
        advanceUntilIdle()

        assertEquals("codemix", capturedMode)
        assertEquals("conv-phase-d", capturedConversationId)
        assertTrue("Expected prompt to preserve hi-IN from partial STT, got: $capturedPrompt", capturedPrompt.contains("detected spoken language code is: hi-IN"))
        manager.stop()
    }

    @Test
    fun openAiChatService_defaultJson_alwaysEncodesEmptyToolArgumentsAndType() {
        val msg = com.dristi.app.data.chat.ChatCompletionMessage(
            role = "assistant",
            toolCalls = listOf(
                com.dristi.app.data.chat.ChatToolCall(
                    id = "call_123",
                    type = "function",
                    function = com.dristi.app.data.chat.ChatToolCallFunction(
                        name = "get_device_time",
                        arguments = "{}",
                    ),
                ),
            ),
        )
        val encoded = com.dristi.app.data.chat.OpenAiChatService.defaultJson.encodeToString(
            com.dristi.app.data.chat.ChatCompletionMessage.serializer(),
            msg,
        )
        assertTrue("Expected encoded JSON to contain '\"arguments\":\"{}\"' but got: $encoded", encoded.contains("\"arguments\":\"{}\""))
        assertTrue("Expected encoded JSON to contain '\"type\":\"function\"' but got: $encoded", encoded.contains("\"type\":\"function\""))
        assertTrue("Expected encoded JSON to contain '\"id\":\"call_123\"' but got: $encoded", encoded.contains("\"id\":\"call_123\""))
    }
}
