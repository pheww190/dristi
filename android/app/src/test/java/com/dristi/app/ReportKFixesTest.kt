package com.dristi.app

import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.domain.routing.RouteDecision
import com.dristi.app.domain.routing.RouteIntent
import com.dristi.app.domain.routing.TurnPlan
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissionGate
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolRegistry
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.vision.LivePerceptionGate
import com.dristi.app.domain.vision.VisualSource
import com.dristi.app.platform.tools.trimReadTextOutput
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportKFixesTest {

    @Test
    fun k1_k2_promptOnlyDescribesActuallyAttachedToolsAndIncludesLiveSceneContext() {
        val noVisionPrompt = SarvamVoiceConfig.buildVoiceSystemPrompt(
            outputMode = VoiceOutputMode.NATIVE,
            detectedLanguageCode = "en-IN",
            visualSource = VisualSource.NONE,
            attachedToolNames = setOf("get_device_time", "set_alarm"),
        )
        assertFalse(noVisionPrompt.contains("`see(question, mode?)`"))
        assertFalse(noVisionPrompt.contains("`read_text(hint?)`"))
        assertFalse(noVisionPrompt.contains("`speak(text, language?, voice?)`"))
        assertFalse(noVisionPrompt.contains("`transcribe(audio?, language?, mode?)`"))
        assertTrue(noVisionPrompt.contains("get_device_time, set_alarm"))
        assertTrue(noVisionPrompt.contains("NEVER read or dump the whole screen aloud"))

        val cameraTranslatePrompt = SarvamVoiceConfig.buildVoiceSystemPrompt(
            outputMode = VoiceOutputMode.NATIVE,
            detectedLanguageCode = "te-IN",
            visualSource = VisualSource.CAMERA,
            attachedToolNames = setOf("see", "read_text", "translate_text"),
            liveSceneSummary = "Metro direction sign in Hindi",
        )
        assertTrue(cameraTranslatePrompt.contains("`see(question, mode?)`"))
        assertTrue(cameraTranslatePrompt.contains("`read_text(hint?)`"))
        assertTrue(cameraTranslatePrompt.contains("translate_text(...)` (Mayura)"))
        assertTrue(cameraTranslatePrompt.contains("NEVER ask the user to read or describe"))
        assertTrue(cameraTranslatePrompt.contains("Metro direction sign in Hindi"))
        assertTrue(cameraTranslatePrompt.contains("DO NOT narrate unprompted"))
        assertFalse(cameraTranslatePrompt.contains("`speak(text, language?, voice?)`"))
    }

    @Test
    fun k1_toolRegistryOmitsVisionToolsWhenNoVisualSourceActive() {
        val registry = ToolRegistry(
            tools = listOf(
                fakeTool("see"),
                fakeTool("read_text"),
                fakeTool("translate_text"),
                fakeTool("get_device_time"),
                fakeTool("speak"),
            ),
            permissionGate = object : ToolPermissionGate {
                override suspend fun isEnabled(permissionId: String) = true
            },
        )

        val fallbackNoSource = registry.allowedToolNamesForPlan(
            plan = TurnPlan(RouteDecision.FALLBACK),
            alwaysIncludeVoiceTools = true,
            visualSourceAvailable = false,
        )
        assertFalse("see" in fallbackNoSource)
        assertFalse("read_text" in fallbackNoSource)
        assertTrue("get_device_time" in fallbackNoSource)

        val visionNoSource = registry.allowedToolNamesForPlan(
            plan = TurnPlan(RouteDecision(RouteIntent.VISION, 0.95)),
            alwaysIncludeVoiceTools = true,
            visualSourceAvailable = false,
        )
        assertFalse("see" in visionNoSource)
        assertFalse("read_text" in visionNoSource)

        val visionWithSource = registry.allowedToolNamesForPlan(
            plan = TurnPlan(
                decision = RouteDecision(RouteIntent.TRANSLATE, 0.92),
                extraToolNames = setOf("see", "read_text", "translate_text"),
            ),
            alwaysIncludeVoiceTools = true,
            visualSourceAvailable = true,
        )
        assertTrue(visionWithSource.containsAll(setOf("see", "read_text", "translate_text")))
    }

    @Test
    fun k3_trimReadTextOutputKeepsMainContentAndBoundsLength() {
        val shortText = "  Total: ₹420  \n\n  Due: Tomorrow  "
        assertEquals("Total: ₹420\nDue: Tomorrow", trimReadTextOutput(shortText, maxChars = 600))

        val longText = buildString {
            repeat(20) { idx ->
                append("Sentence number $idx with extra UI chrome and download badge text. ")
            }
        }
        val trimmed = trimReadTextOutput(longText, maxChars = 160)
        assertTrue(trimmed.length <= 165)
        assertTrue(trimmed.endsWith("…"))
    }

    @Test
    fun k4_livePerceptionGateDebouncesAndIgnoresStaticOrBusyFrames() {
        val gate = LivePerceptionGate(minIntervalMs = 2_000L, changeThreshold = 0.14f)
        val darkFrame = IntArray(16) { 20 }
        val slightJitter = IntArray(16) { 26 }
        val newScene = IntArray(16) { 180 }

        // Never runs when disabled, in VOICE/PHOTO mode, or when busy speaking/processing.
        assertFalse(gate.shouldObserve(false, VisualSource.CAMERA, false, 1_000L, darkFrame))
        assertFalse(gate.shouldObserve(true, VisualSource.NONE, false, 1_000L, darkFrame))
        assertFalse(gate.shouldObserve(true, VisualSource.PHOTO, false, 1_000L, darkFrame))
        assertFalse(gate.shouldObserve(true, VisualSource.CAMERA, true, 1_000L, darkFrame))

        // First frame on active camera warms context immediately.
        assertTrue(gate.shouldObserve(true, VisualSource.CAMERA, false, 1_000L, darkFrame))
        gate.markObserved(darkFrame, 1_000L)

        // Within debounce window, even a big change is skipped.
        assertFalse(gate.shouldObserve(true, VisualSource.CAMERA, false, 2_200L, newScene))

        // After debounce window, slight jitter is ignored.
        assertFalse(gate.shouldObserve(true, VisualSource.CAMERA, false, 3_500L, slightJitter))

        // After debounce window, meaningful scene change triggers observation.
        assertTrue(gate.shouldObserve(true, VisualSource.CAMERA, false, 3_500L, newScene))
        gate.markObserved(newScene, 3_500L)

        // Reset lets next frame warm context again immediately.
        gate.reset()
        assertTrue(gate.shouldObserve(true, VisualSource.SCREEN, false, 3_600L, darkFrame))
    }

    private fun fakeTool(toolName: String): Tool = object : Tool {
        override val name = toolName
        override val description = "Fake $toolName"
        override val params = JsonObject(emptyMap())
        override val permissionId = ToolPermissions.NONE
        override val permission: String? = null
        override val specialAccess = SpecialAccess.NONE
        override val stateChanging = false
        override suspend fun execute(args: JsonObject) = ToolResult.Success("ok")
    }
}
