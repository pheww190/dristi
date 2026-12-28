package com.dristi.app

import com.dristi.app.core.error.AppResult
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.di.AppContainer
import com.dristi.app.domain.routing.RouteDecision
import com.dristi.app.domain.routing.RouteIntent
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissionGate
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolRegistry
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.translate.TranslateMode
import com.dristi.app.domain.translate.TranslationProvider
import com.dristi.app.domain.translate.TranslationResult
import com.dristi.app.domain.vision.VisualSource
import com.dristi.app.platform.tools.TranslateTextTool
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PainReportFixesTest {

    @Test
    fun p1_p4_voicePromptIncludesExactActiveVisualSourceAndStrictAnswerRule() {
        val camPrompt = SarvamVoiceConfig.buildVoiceSystemPrompt(
            outputMode = VoiceOutputMode.NATIVE,
            detectedLanguageCode = "en-IN",
            visualSource = VisualSource.CAMERA,
        )
        assertTrue(camPrompt.contains("Active visual source: CAMERA"))
        assertTrue(camPrompt.contains("Never call it a 'screenshot of Dristi'"))
        assertTrue(camPrompt.contains("Answer ONLY what the user asked"))
        assertTrue(camPrompt.contains("NEVER call this to detect what language"))

        val screenPrompt = SarvamVoiceConfig.buildVoiceSystemPrompt(
            outputMode = VoiceOutputMode.NATIVE,
            detectedLanguageCode = "en-IN",
            visualSource = VisualSource.SCREEN,
        )
        assertTrue(screenPrompt.contains("Active visual source: SCREEN"))

        val photoPrompt = SarvamVoiceConfig.buildVoiceSystemPrompt(
            outputMode = VoiceOutputMode.NATIVE,
            detectedLanguageCode = "en-IN",
            visualSource = VisualSource.PHOTO,
        )
        assertTrue(photoPrompt.contains("Active visual source: PHOTO"))

        val nonePrompt = SarvamVoiceConfig.buildVoiceSystemPrompt(
            outputMode = VoiceOutputMode.NATIVE,
            detectedLanguageCode = "en-IN",
            visualSource = VisualSource.NONE,
        )
        assertTrue(nonePrompt.contains("Active visual source: NONE"))
        assertTrue(nonePrompt.contains("CANNOT see the camera, screen, or any photo"))
    }

    @Test
    fun p4_p5_p6_chatSystemPromptIncludesLanguageConcisenessAndTranslateRules() {
        val prompt = AppContainer.TASK_DISTINCTION_SYSTEM_PROMPT
        assertTrue(prompt.contains("LATEST message"))
        assertTrue(prompt.contains("voice language lock applies ONLY to spoken TTS audio"))
        assertTrue(prompt.contains("Never call `get_voice_state` to detect what language"))
        assertTrue(prompt.contains("Answer ONLY what the user asked"))
        assertTrue(prompt.contains("without calling `see` or `read_text`"))
        assertTrue(prompt.contains("AT MOST ONCE per text"))
    }

    @Test
    fun p6_translateTextToolFlagsMalayalamTransliterationAndUnchangedScript() = runTest {
        val malayalamSource = "കുട്ടീറ്റീ ആട്ടക്കലായക്കല സിയക്കപ്പക്ക ലക്കയീക്കയക്ക മാമദി"
        val translitOutput = "Kuttiyeti Atakkalayakkal Siakappakka Lakayikkayakka Mamadi"

        val translitProvider = object : TranslationProvider {
            override suspend fun translate(
                apiKey: String,
                text: String,
                targetLanguageCode: String,
                sourceLanguageCode: String,
                mode: TranslateMode,
                roman: Boolean,
            ): AppResult<TranslationResult> = AppResult.Success(
                TranslationResult(
                    translatedText = translitOutput,
                    sourceLanguageCode = "ml-IN",
                    targetLanguageCode = "en-IN",
                    modelUsed = "mayura:v1",
                ),
            )
        }
        val tool = TranslateTextTool(translitProvider) { "test-key" }
        val res = tool.execute(
            buildJsonObject {
                put("text", malayalamSource)
                put("source_language", "ml-IN")
                put("target_language", "en-IN")
            },
        )
        assertTrue(res is ToolResult.Success)
        val out = (res as ToolResult.Success).text
        assertTrue(out.contains(translitOutput))
        assertTrue(out.contains("phonetic transliteration"))
        assertTrue(out.contains("Do NOT retry translate_text"))

        // Real English translation should NOT trigger transliteration note
        assertNull(
            TranslateTextTool.detectQualityNote(
                sourceText = "നമസ്കാരം സുഹൃത്തേ",
                outputText = "Hello my friend, how are you today?",
                targetLanguage = "en-IN",
                romanRequested = false,
            ),
        )

        // Roman requested explicitly should NOT warn
        assertNull(
            TranslateTextTool.detectQualityNote(
                sourceText = malayalamSource,
                outputText = translitOutput,
                targetLanguage = "en-IN",
                romanRequested = true,
            ),
        )

        // Unchanged Indic output returned for English target should warn
        val unchangedNote = TranslateTextTool.detectQualityNote(
            sourceText = malayalamSource,
            outputText = malayalamSource,
            targetLanguage = "en-IN",
            romanRequested = false,
        )
        assertTrue(unchangedNote != null && unchangedNote.contains("original script unchanged"))
    }

    @Test
    fun p7_toolRegistryMapsVisionAndAudioIntentsWithoutKeywords() {
        val registry = ToolRegistry(
            tools = listOf(
                fakeTool("see"),
                fakeTool("read_text"),
                fakeTool("translate_text"),
                fakeTool("speak"),
                fakeTool("transcribe"),
                fakeTool("get_device_time"),
                fakeTool("set_alarm"),
            ),
            permissionGate = object : ToolPermissionGate {
                override suspend fun isEnabled(permissionId: String) = true
            },
        )
        val visionNames = registry.schemasForDecision(
            RouteDecision(RouteIntent.VISION, 0.95),
            alwaysIncludeVoiceTools = false,
        ).map { it["function"]!!.jsonObject["name"]!!.jsonPrimitive.content }.toSet()
        assertTrue(visionNames.containsAll(setOf("see", "read_text", "translate_text", "get_device_time")))
        assertFalse("set_alarm" in visionNames)

        val audioNames = registry.schemasForDecision(
            RouteDecision(RouteIntent.AUDIO, 0.94),
            alwaysIncludeVoiceTools = false,
        ).map { it["function"]!!.jsonObject["name"]!!.jsonPrimitive.content }.toSet()
        assertTrue(audioNames.containsAll(setOf("speak", "transcribe", "get_device_time")))
        assertFalse("set_alarm" in audioNames)
    }

    private fun fakeTool(toolName: String): Tool = object : Tool {
        override val name = toolName
        override val description = "Fake $toolName"
        override val params = JsonObject(emptyMap())
        override val permissionId = ToolPermissions.NONE
        override val permission: String? = null
        override val specialAccess = com.dristi.app.domain.tools.SpecialAccess.NONE
        override val stateChanging = false
        override suspend fun execute(args: JsonObject) = ToolResult.Success("ok")
    }
}
