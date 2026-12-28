package com.dristi.app

import com.dristi.app.core.error.AppResult
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.chat.MessageStatus
import com.dristi.app.data.chat.Role
import com.dristi.app.data.settings.VoiceSettings
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.TtsSynthesizer
import com.dristi.app.data.voice.TtsVoiceOptions
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.di.AppContainer
import com.dristi.app.domain.routing.RouteDecision
import com.dristi.app.domain.routing.TurnPlan
import com.dristi.app.domain.tools.ToolPermissionGate
import com.dristi.app.domain.tools.ToolRegistry
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.vision.VisionContextHolder
import com.dristi.app.domain.vision.VisualSource
import com.dristi.app.domain.voice.SpeakPlaybackController
import com.dristi.app.platform.audio.AudioPlaybackController
import com.dristi.app.platform.audio.AudioPlaybackResult
import com.dristi.app.platform.tools.ReadTextTool
import com.dristi.app.platform.tools.SeeTool
import com.dristi.app.platform.tools.SpeakTool
import com.dristi.app.ui.chat.ChatViewModel
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportLFixesTest {

    private fun fakeTts(onSynth: suspend (String) -> ByteArray = { ByteArray(64) }) = object : TtsSynthesizer {
        override fun synthesizeStream(
            text: String,
            apiKey: String,
            languageCode: String,
            options: TtsVoiceOptions,
        ): Flow<AppResult<ByteArray>> = emptyFlow()

        override suspend fun synthesizeFull(
            text: String,
            apiKey: String,
            languageCode: String,
            options: TtsVoiceOptions,
        ): AppResult<ByteArray> = AppResult.Success(onSynth(text))

        override fun cancel() = Unit
    }

    @Test
    fun l1_l3_speakToolReturnsConciseOkOrSpeakingWithoutVerboseStats() = runTest {
        val player = object : AudioPlaybackController {
            override suspend fun playPcm(
                pcmBytes: ByteArray,
                sampleRate: Int,
                onInterrupted: () -> Unit,
            ): AudioPlaybackResult = AudioPlaybackResult.Completed

            override fun stopImmediately() = Unit
        }
        val tool = SpeakTool(
            ttsSynthesizer = fakeTts(),
            audioPlayer = player,
            apiKeyProvider = { "test-key" },
            voiceSettingsProvider = { VoiceSettings(languageCode = "kn-IN", ttsSpeaker = "shreya") },
        )

        val result = tool.execute(buildJsonObject { put("text", "Hello world") })
        assertTrue(result is ToolResult.Success)
        val output = (result as ToolResult.Success).text
        assertEquals("ok", output)
        assertFalse(output.contains("chars aloud"))
        assertFalse(output.contains("kn-IN"))
        assertFalse(output.contains("shreya"))
    }

    @Test
    fun l1_speakToolAsyncReturnsImmediatelyAndStopsBetweenChunks() = kotlinx.coroutines.runBlocking {
        val synthesizedChunks = mutableListOf<String>()
        val firstChunkPlaying = CompletableDeferred<Unit>()
        val releaseFirstChunk = CompletableDeferred<Unit>()
        val stopCalledCount = AtomicInteger(0)

        val controller = SpeakPlaybackController(
            onStopAudio = {
                stopCalledCount.incrementAndGet()
                releaseFirstChunk.complete(Unit)
            },
        )
        val player = object : AudioPlaybackController {
            override suspend fun playPcm(
                pcmBytes: ByteArray,
                sampleRate: Int,
                onInterrupted: () -> Unit,
            ): AudioPlaybackResult {
                firstChunkPlaying.complete(Unit)
                releaseFirstChunk.await()
                return if (controller.stopRequested.get()) {
                    AudioPlaybackResult.Interrupted
                } else {
                    AudioPlaybackResult.Completed
                }
            }

            override fun stopImmediately() {
                stopCalledCount.incrementAndGet()
                releaseFirstChunk.complete(Unit)
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val longText = buildString {
                repeat(4) { i ->
                    append("Sentence number $i is long enough to force separate speech chunks for stopping cleanly. ")
                }
            }
            val tool = SpeakTool(
                ttsSynthesizer = fakeTts { chunk ->
                    synchronized(synthesizedChunks) { synthesizedChunks.add(chunk) }
                    ByteArray(64)
                },
                audioPlayer = player,
                apiKeyProvider = { "test-key" },
                voiceSettingsProvider = { VoiceSettings(languageCode = "en-IN", ttsSpeaker = "ratan") },
                playbackController = controller,
                playbackScope = scope,
                chunkChars = 90,
            )

            val result = withTimeout(1_000L) {
                tool.execute(buildJsonObject { put("text", longText) })
            }
            assertTrue(result is ToolResult.Success)
            assertEquals("speaking", (result as ToolResult.Success).text)
            assertTrue(controller.isSpeaking.value)

            withTimeout(1_000L) { firstChunkPlaying.await() }
            controller.stop()
            delay(100L)

            assertFalse(controller.isSpeaking.value)
            assertTrue(stopCalledCount.get() >= 1)
            val count = synchronized(synthesizedChunks) { synthesizedChunks.size }
            assertEquals("Only first chunk should have synthesized before stop", 1, count)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun l2_speakToolCapsAndChunksLongText() {
        val veryLong = (1..30).joinToString(" ") {
            "This is sentence number $it with plenty of words to exceed the maximum cap."
        }
        val capped = SpeakTool.capTextForSpeech(veryLong, maxChars = 300)
        assertTrue(capped.length <= 300)
        assertTrue(capped.endsWith("."))

        val chunks = SpeakTool.chunkTextForSpeech(veryLong.take(500), maxChunkChars = 140)
        assertTrue(chunks.size >= 3)
        assertTrue(chunks.all { it.length <= 140 })
    }

    @Test
    fun l3_promptsForbidToolNarrationEchoingAndRawErrors() {
        val chatPrompt = AppContainer.TASK_DISTINCTION_SYSTEM_PROMPT
        assertTrue(chatPrompt.contains("Speak only what the user asked for"))
        assertTrue(chatPrompt.contains("Never narrate your tool calls"))
        assertTrue(chatPrompt.contains("never quote raw tool errors"))
        assertTrue(chatPrompt.contains("Do not restate or echo the user's message"))
        assertTrue(chatPrompt.contains("never call them in plain text chat"))

        val voicePrompt = SarvamVoiceConfig.buildVoiceSystemPrompt(
            outputMode = VoiceOutputMode.NATIVE,
            detectedLanguageCode = "en-IN",
            visualSource = VisualSource.NONE,
        )
        assertTrue(voicePrompt.contains("Never narrate your tool calls"))
        assertTrue(voicePrompt.contains("never quote raw tool errors"))
        assertTrue(voicePrompt.contains("Do not restate or echo the user's message"))
    }

    @Test
    fun l4_textChatNeverGetsVisionToolsWhenVisualSourceUnavailable() {
        val visionContext = VisionContextHolder()
        visionContext.updateSource(VisualSource.CAMERA)
        val registry = ToolRegistry(
            tools = listOf(
                SeeTool(
                    visionClient = com.dristi.app.data.vision.SarvamVisionClient(),
                    visionContext = visionContext,
                    apiKeyProvider = { "k" },
                ),
                ReadTextTool(
                    visionClient = com.dristi.app.data.vision.SarvamVisionClient(),
                    visionContext = visionContext,
                    apiKeyProvider = { "k" },
                ),
            ),
            permissionGate = object : ToolPermissionGate {
                override suspend fun isEnabled(permissionId: String) = true
            },
        )
        val fallbackPlan = TurnPlan(RouteDecision.FALLBACK)
        val namesWhenUnavailable = registry.allowedToolNamesForPlan(
            plan = fallbackPlan,
            alwaysIncludeVoiceTools = true,
            visualSourceAvailable = false,
        )
        assertFalse(namesWhenUnavailable.contains("see"))
        assertFalse(namesWhenUnavailable.contains("read_text"))
    }

    @Test
    fun replyToFormatterQuotesTruncatedTarget() {
        val target = ChatMessage(
            id = "m1",
            role = Role.ASSISTANT,
            text = "First line\nsecond line   with extra spaces.",
            timestamp = 1L,
            status = MessageStatus.COMPLETE,
        )
        assertEquals(
            "> \"First line second line with extra spaces.\"\n\nExplain that simply",
            ChatViewModel.formatMessageWithReply(target, "Explain that simply"),
        )
        assertEquals("Plain", ChatViewModel.formatMessageWithReply(null, "  Plain  "))
    }
}
