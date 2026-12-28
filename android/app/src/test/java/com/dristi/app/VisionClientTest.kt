package com.dristi.app

import com.dristi.app.core.error.AppError
import com.dristi.app.data.vision.SarvamVisionClient
import com.dristi.app.data.vision.VisionModel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionClientTest {

    private val client = SarvamVisionClient()
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun buildRequestJson_encodesMultimodalPayloadCorrectly() {
        val raw = client.buildRequestJson(
            imageDataUrl = "data:image/jpeg;base64,AAAA",
            prompt = "What is on this screen?",
            model = VisionModel.GEMMA4.modelId,
        )
        val root = json.parseToJsonElement(raw).jsonObject
        assertEquals("gemma4", root["model"]?.jsonPrimitive?.content)
        assertEquals("300", root["max_tokens"]?.jsonPrimitive?.content)
        assertEquals("0.3", root["temperature"]?.jsonPrimitive?.content)

        val messages = root["messages"]!!.jsonArray
        assertEquals(2, messages.size)
        assertEquals("system", messages[0].jsonObject["role"]?.jsonPrimitive?.content)
        assertEquals(SarvamVisionClient.SYSTEM_PROMPT, messages[0].jsonObject["content"]?.jsonPrimitive?.content)

        val userContent = messages[1].jsonObject["content"]!!.jsonArray
        assertEquals("text", userContent[0].jsonObject["type"]?.jsonPrimitive?.content)
        val promptText = userContent[0].jsonObject["text"]?.jsonPrimitive?.content.orEmpty()
        assertTrue(promptText.contains("What is on this screen?"))
        assertEquals("image_url", userContent[1].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals(
            "data:image/jpeg;base64,AAAA",
            userContent[1].jsonObject["image_url"]!!.jsonObject["url"]?.jsonPrimitive?.content,
        )
    }

    @Test
    fun systemPrompt_enforcesTargetedAnswersAndOmitsStalePreviousAnswer() {
        assertTrue(SarvamVisionClient.SYSTEM_PROMPT.contains("ONLY"))
        assertTrue(SarvamVisionClient.SYSTEM_PROMPT.contains("Never describe the whole image"))
        val raw = client.buildRequestJson(
            imageDataUrl = "data:image/jpeg;base64,AAAA",
            prompt = "Read the heading",
            model = VisionModel.GEMMA4.modelId,
            recentContext = listOf("User: Look at this flyer"),
            lastVisionAnswer = "Event starts at 5 PM.",
            mode = SarvamVisionClient.MODE_READ,
        )
        val root = json.parseToJsonElement(raw).jsonObject
        val text = root["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertTrue(text.contains("Look at this flyer"))
        org.junit.Assert.assertFalse("P2: Must not inject stale previous vision answer", text.contains("Previous visual answer"))
        assertTrue(text.contains("read_text"))
        assertTrue(text.contains("Read the heading"))
    }

    @Test
    fun validateInputs_rejectsBlankPromptAndInvalidDataUrl() {
        assertNotNull(client.validateInputs("", "data:image/jpeg;base64,AAAA"))
        assertNotNull(client.validateInputs("Describe", "https://example.com/img.png"))
        assertNull(client.validateInputs("Describe this", "data:image/jpeg;base64,AAAA"))
    }

    @Test
    fun mapHttpError_handlesCommonSarvamStatuses() {
        assertEquals(AppError.InvalidKey, client.mapHttpError(401, "", null))
        assertEquals(AppError.InsufficientCredits, client.mapHttpError(402, "", null))
        assertTrue(client.mapHttpError(429, "", null) is AppError.RateLimited)
        val bad = client.mapHttpError(400, """{"error":{"message":"Image not supported"}}""", null)
        assertTrue(bad is AppError.BadRequest)
        assertEquals("Image not supported", (bad as AppError.BadRequest).requestId)
    }

    @Test
    fun parseAnswer_extractsChoiceMessageContent() {
        val sample = """{"choices":[{"message":{"role":"assistant","content":"A laptop showing Kotlin code."}}]}"""
        assertEquals("A laptop showing Kotlin code.", client.parseAnswer(sample))
    }

    @Test
    fun buildRequestJson_setsLowReasoningEffortAndHigherBudgetForGlm5Flash() {
        val raw = client.buildRequestJson(
            imageDataUrl = "data:image/jpeg;base64,AAAA",
            prompt = "Read this code",
            model = VisionModel.GLM5_FLASH.modelId,
        )
        val root = json.parseToJsonElement(raw).jsonObject
        assertEquals("glm5.3-flash", root["model"]?.jsonPrimitive?.content)
        assertEquals("low", root["reasoning_effort"]?.jsonPrimitive?.content)
        assertEquals("1024", root["max_tokens"]?.jsonPrimitive?.content)
    }

    @Test
    fun parseAnswer_handlesNullAndArrayContentSafely() {
        val nullContent = """{"choices":[{"finish_reason":"length","message":{"role":"assistant","content":null}}]}"""
        assertNull(client.parseAnswer(nullContent))

        val arrayContent = """{"choices":[{"message":{"role":"assistant","content":[{"type":"text","text":"First line"},{"type":"text","text":"Second line"}]}}]}"""
        assertEquals("First line\nSecond line", client.parseAnswer(arrayContent))
    }

    @Test
    fun frameEncoder_scalingHelpersRespectAspectAndBounds() {
        val (w1, h1) = com.dristi.app.platform.vision.VisionFrameEncoder.computeScaledDimensions(1440, 1920, 1024)
        assertEquals(768, w1)
        assertEquals(1024, h1)

        val (w2, h2) = com.dristi.app.platform.vision.VisionFrameEncoder.computeScaledDimensions(200, 150, 240)
        assertEquals(200, w2)
        assertEquals(150, h2)

        assertEquals(1, com.dristi.app.platform.vision.VisionFrameEncoder.computeInSampleSize(1440, 1920, 1024))
        assertEquals(2, com.dristi.app.platform.vision.VisionFrameEncoder.computeInSampleSize(4096, 3072, 1024))
    }
}
