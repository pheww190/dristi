package com.dristi.app

import com.dristi.app.core.error.AppResult
import com.dristi.app.data.settings.VoiceSettings
import com.dristi.app.data.vision.SarvamVisionClient
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.TtsSynthesizer
import com.dristi.app.data.voice.TtsVoiceOptions
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.vision.VisionContextHolder
import com.dristi.app.domain.vision.VisualSource
import com.dristi.app.domain.voice.SpeakPlaybackController
import com.dristi.app.platform.audio.AudioPlaybackController
import com.dristi.app.platform.audio.AudioPlaybackResult
import com.dristi.app.platform.tools.SeeTool
import com.dristi.app.platform.tools.SpeakTool
import com.dristi.app.ui.components.MarkdownParser
import com.dristi.app.ui.lively.LivelyViewModel
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportMFixesTest {

    private fun echoTts() = object : TtsSynthesizer {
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
        ): AppResult<ByteArray> = AppResult.Success(text.toByteArray(StandardCharsets.UTF_8))

        override fun cancel() = Unit
    }

    @Test
    fun m2_multipleSpeakCallsQueueAndPlayInOrder() = runBlocking {
        val played = Collections.synchronizedList(mutableListOf<String>())
        val stopCalls = AtomicInteger(0)
        val queuedCalls = AtomicInteger(0)
        val allDone = CompletableDeferred<Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val controller = SpeakPlaybackController(
            onStopAudio = { stopCalls.incrementAndGet() },
        )
        val player = object : AudioPlaybackController {
            override suspend fun playPcm(
                pcmBytes: ByteArray,
                sampleRate: Int,
                onInterrupted: () -> Unit,
            ): AudioPlaybackResult {
                error("Queued speak should use playPcmQueued instead of interrupting playPcm")
            }

            override suspend fun playPcmQueued(
                pcmBytes: ByteArray,
                sampleRate: Int,
                onInterrupted: () -> Unit,
            ): AudioPlaybackResult {
                queuedCalls.incrementAndGet()
                delay(20L)
                played.add(String(pcmBytes, StandardCharsets.UTF_8))
                if (played.size == 3) allDone.complete(Unit)
                return AudioPlaybackResult.Completed
            }

            override fun stopImmediately() {
                stopCalls.incrementAndGet()
            }
        }
        try {
            val tool = SpeakTool(
                ttsSynthesizer = echoTts(),
                audioPlayer = player,
                apiKeyProvider = { "test-key" },
                voiceSettingsProvider = { VoiceSettings(languageCode = "hi-IN", ttsSpeaker = "shreya") },
                playbackController = controller,
                playbackScope = scope,
            )

            val r1 = tool.execute(buildJsonObject { put("text", "Namaste") })
            val r2 = tool.execute(buildJsonObject { put("text", "Vanakkam") })
            val r3 = tool.execute(buildJsonObject { put("text", "Namaskara") })

            assertEquals("speaking", (r1 as ToolResult.Success).text)
            assertEquals("queued", (r2 as ToolResult.Success).text)
            assertEquals("queued", (r3 as ToolResult.Success).text)

            withTimeout(2_000L) { allDone.await() }
            delay(40L)

            assertEquals(listOf("Namaste", "Vanakkam", "Namaskara"), played.toList())
            assertEquals(3, queuedCalls.get())
            assertEquals("No stopImmediately between queued items", 0, stopCalls.get())
            assertFalse(controller.isSpeaking.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun m2_stopClearsQueuedItemsAndHaltsCurrent() = runBlocking {
        val started = Collections.synchronizedList(mutableListOf<String>())
        val firstPlaying = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val controller = SpeakPlaybackController(
            onStopAudio = { releaseFirst.complete(Unit) },
        )
        val player = object : AudioPlaybackController {
            override suspend fun playPcm(
                pcmBytes: ByteArray,
                sampleRate: Int,
                onInterrupted: () -> Unit,
            ): AudioPlaybackResult = AudioPlaybackResult.Completed

            override suspend fun playPcmQueued(
                pcmBytes: ByteArray,
                sampleRate: Int,
                onInterrupted: () -> Unit,
            ): AudioPlaybackResult {
                started.add(String(pcmBytes, StandardCharsets.UTF_8))
                firstPlaying.complete(Unit)
                releaseFirst.await()
                return if (controller.stopRequested.get()) {
                    AudioPlaybackResult.Interrupted
                } else {
                    AudioPlaybackResult.Completed
                }
            }

            override fun stopImmediately() {
                releaseFirst.complete(Unit)
            }
        }
        try {
            val tool = SpeakTool(
                ttsSynthesizer = echoTts(),
                audioPlayer = player,
                apiKeyProvider = { "test-key" },
                voiceSettingsProvider = { VoiceSettings(languageCode = "en-IN", ttsSpeaker = "shreya") },
                playbackController = controller,
                playbackScope = scope,
            )

            tool.execute(buildJsonObject { put("text", "First") })
            tool.execute(buildJsonObject { put("text", "Second") })
            tool.execute(buildJsonObject { put("text", "Third") })

            withTimeout(1_000L) { firstPlaying.await() }
            controller.stop()
            delay(80L)

            assertEquals(listOf("First"), started.toList())
            assertEquals(0, controller.pendingCount())
            assertFalse(controller.isSpeaking.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun m3_markdownParserCachesParsedBlocks() {
        val sample = "# Title\n\nParagraph with **bold** and `code`."
        val first = MarkdownParser.parseCached(sample)
        val second = MarkdownParser.parseCached(sample)
        assertSame(first, second)
    }

    @Test
    fun m4_m5_promptForcesFreshLookAndNeverUsesStaleSummaryAsAnswer() {
        val prompt = SarvamVoiceConfig.buildVoiceSystemPrompt(
            outputMode = VoiceOutputMode.NATIVE,
            detectedLanguageCode = "en-IN",
            visualSource = VisualSource.CAMERA,
            liveSceneSummary = "Old coffee mug",
        )
        assertFalse(prompt.contains("citing the passive scene observation above"))
        assertTrue(prompt.contains("Never ask the user to confirm"))
        assertTrue(prompt.contains("never say 'take a photo'"))
        assertTrue(prompt.contains("Never repeat a previous answer"))
        assertTrue(prompt.contains("hint from an earlier moment"))

        val seeTool = SeeTool(
            visionClient = SarvamVisionClient(),
            visionContext = VisionContextHolder(),
            apiKeyProvider = { "k" },
        )
        assertTrue(seeTool.description.contains("no confirmation needed"))
    }

    @Test
    fun m5_visionContextExpiresSceneSummaryAndClearsOnSourceChange() {
        var now = 1_000L
        val holder = VisionContextHolder(clock = { now })
        holder.updateSource(VisualSource.CAMERA)
        holder.updateLiveScene("Blue bottle")
        assertEquals("Blue bottle", holder.freshLiveSceneSummary())

        now += 14_000L
        assertEquals("Blue bottle", holder.freshLiveSceneSummary())

        now += 2_000L
        assertNull(holder.freshLiveSceneSummary())
        assertNull(holder.liveSceneSummary.value)

        // Switching source clears summary immediately even if fresh.
        holder.updateLiveScene("Red notebook")
        assertNotNull(holder.freshLiveSceneSummary())
        holder.updateSource(VisualSource.SCREEN)
        assertNull(holder.freshLiveSceneSummary())
        assertNull(holder.liveSceneSummary.value)
    }

    @Test
    fun m6_livelyConversationTitleIncludesPrefixAndTimestamp() {
        val title = LivelyViewModel.formatLivelyConversationTitle(1_735_468_200_000L)
        assertTrue(title.startsWith("Lively · "))
        assertTrue(title.length > "Lively · ".length)
    }
}
