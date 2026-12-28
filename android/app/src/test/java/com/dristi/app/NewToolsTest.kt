package com.dristi.app

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.data.settings.VoiceSettings
import com.dristi.app.data.vision.SarvamVisionClient
import com.dristi.app.data.vision.VisionModel
import com.dristi.app.data.voice.TtsSynthesizer
import com.dristi.app.data.voice.TtsVoiceOptions
import com.dristi.app.domain.scheduler.OfflineToolAllowlist
import com.dristi.app.domain.vision.CapturedVisualFrame
import com.dristi.app.domain.vision.VisionContextHolder
import com.dristi.app.domain.vision.VisualSource
import com.dristi.app.domain.voice.DictateMode
import com.dristi.app.domain.voice.DictationEngine
import com.dristi.app.domain.voice.DictationResult
import com.dristi.app.platform.audio.AudioPlaybackController
import com.dristi.app.platform.audio.AudioPlaybackResult
import com.dristi.app.platform.tools.ReadTextTool
import com.dristi.app.platform.tools.SeeTool
import com.dristi.app.platform.tools.SpeakTool
import com.dristi.app.platform.tools.TranscribeTool
import com.dristi.app.domain.tools.ToolResult
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.Base64
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewToolsTest {

    @Test
    fun seeAndReadTextToolsForwardContextAndRecordVisionMemory() = runTest {
        var lastBody = ""
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val endpoint = "http://127.0.0.1:${server.address.port}/v2/chat/completions"
        server.createContext("/v2/chat/completions") { ex ->
            lastBody = ex.requestBody.bufferedReader().readText()
            val resp = """{"choices":[{"message":{"role":"assistant","content":"Total due: ₹450"}}]}"""
            val bytes = resp.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            val holder = VisionContextHolder()
            holder.updateSource(VisualSource.CAMERA)
            holder.recordTurn("User", "Look at this receipt")
            holder.registerFrameProvider {
                CapturedVisualFrame(
                    source = VisualSource.CAMERA,
                    dataUrl = "data:image/jpeg;base64,AAAA",
                    model = VisionModel.GEMMA4,
                )
            }
            val visionClient = SarvamVisionClient(endpointUrl = endpoint)
            val seeTool = SeeTool(visionClient, holder, apiKeyProvider = { "test-key" })
            val readTool = ReadTextTool(visionClient, holder, apiKeyProvider = { "test-key" })

            val readResult = readTool.execute(buildJsonObject {})
            assertTrue(readResult is ToolResult.Success)
            assertEquals("Total due: ₹450", (readResult as ToolResult.Success).text)
            assertTrue(lastBody.contains("read_text"))
            assertTrue(lastBody.contains("Look at this receipt"))
            assertNotNull(holder.lastVisionEntry)

            val followUp = seeTool.execute(buildJsonObject { put("question", "What is the total now?") })
            assertTrue(followUp is ToolResult.Success)
            assertFalse("P2: Must not inject stale previous visual answer", lastBody.contains("Previous visual answer"))

            // Online-only tools stay outside OfflineToolAllowlist.
            assertFalse(OfflineToolAllowlist.isAllowed("see"))
            assertFalse(OfflineToolAllowlist.isAllowed("read_text"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun speakToolSynthesizesAndPlaysPcmViaSharedClients() = runTest {
        var synthesizedText = ""
        var synthesizedLang = ""
        var playedBytes = 0
        var charsRecorded = 0

        val fakeTts = object : TtsSynthesizer {
            override suspend fun synthesizeFull(
                text: String,
                apiKey: String,
                languageCode: String,
                options: TtsVoiceOptions,
            ): AppResult<ByteArray> {
                synthesizedText = text
                synthesizedLang = languageCode
                return AppResult.Success(ByteArray(320))
            }

            override fun synthesizeStream(
                text: String,
                apiKey: String,
                languageCode: String,
                options: TtsVoiceOptions,
            ): Flow<AppResult<ByteArray>> = emptyFlow()

            override fun cancel() = Unit
        }
        val fakePlayer = object : AudioPlaybackController {
            override suspend fun playPcm(
                pcmBytes: ByteArray,
                sampleRate: Int,
                onInterrupted: () -> Unit,
            ): AudioPlaybackResult {
                playedBytes = pcmBytes.size
                return AudioPlaybackResult.Completed
            }

            override fun stopImmediately() = Unit
        }

        val tool = SpeakTool(
            ttsSynthesizer = fakeTts,
            audioPlayer = fakePlayer,
            apiKeyProvider = { "test-key" },
            voiceSettingsProvider = { VoiceSettings(languageCode = "hi-IN", ttsSpeaker = "shubh") },
            onTtsCharsUsed = { charsRecorded += it },
        )

        val result = tool.execute(buildJsonObject { put("text", "कर्मण्येवाधिकारस्ते") })
        assertTrue(result is ToolResult.Success)
        assertEquals("कर्मण्येवाधिकारस्ते", synthesizedText)
        assertEquals("hi-IN", synthesizedLang)
        assertEquals(320, playedBytes)
        assertTrue(charsRecorded > 0)
        assertFalse(OfflineToolAllowlist.isAllowed("speak"))
    }

    @Test
    fun transcribeToolDecodesAudioAndCallsDictateEngine() = runTest {
        var seenBytes = 0
        var seenLang = ""
        val fakeDictate = object : DictationEngine {
            override suspend fun transcribeClip(
                apiKey: String,
                audioBytes: ByteArray,
                fileName: String,
                mimeType: String,
                languageCode: String,
                mode: DictateMode,
                outputRules: String?,
            ): AppResult<DictationResult> {
                seenBytes = audioBytes.size
                seenLang = languageCode
                return AppResult.Success(
                    DictationResult(text = "Hello Dristi", rawTranscript = "Hello Dristi", languageCode = languageCode),
                )
            }
        }

        val tool = TranscribeTool(
            dictationEngine = fakeDictate,
            apiKeyProvider = { "test-key" },
        )

        val empty = tool.execute(buildJsonObject {})
        assertTrue(empty is ToolResult.Failure && empty.error is AppError.BadRequest)

        val b64 = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3, 4, 5))
        val ok = tool.execute(
            buildJsonObject {
                put("audio", "data:audio/wav;base64,$b64")
                put("language", "en-IN")
            },
        )
        assertTrue(ok is ToolResult.Success)
        assertEquals("Hello Dristi", (ok as ToolResult.Success).text)
        assertEquals(5, seenBytes)
        assertEquals("en-IN", seenLang)
        assertFalse(OfflineToolAllowlist.isAllowed("transcribe"))
    }
}
