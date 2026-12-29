package com.dristi.app

import com.dristi.app.data.chat.AttachmentRouteDecision
import com.dristi.app.data.chat.AttachmentRouteMode
import com.dristi.app.data.chat.AttachmentRouter
import com.dristi.app.data.chat.ChatCompletionMessage
import com.dristi.app.data.chat.ChatCompletionRequest
import com.dristi.app.data.chat.ChatDatabase
import com.dristi.app.data.chat.ChatModelCatalog
import com.dristi.app.data.chat.ChatModelProviderGroup
import com.dristi.app.data.chat.ConversationVoiceSettingsEntity
import com.dristi.app.data.chat.MessageAttachment
import com.dristi.app.data.chat.OpenAiChatService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatModelAndAttachmentTest {

    @Test
    fun modelCatalog_includesSarvamAndTokenFactoryModels() {
        val merged = ChatModelCatalog.mergeOptions(defaultModelId = "sarvam-105b")
        assertTrue(merged.any { it.id == "sarvam-105b" && it.group == ChatModelProviderGroup.SARVAM })
        assertTrue(merged.any { it.id == "glm5.3-flash" && it.group == ChatModelProviderGroup.TOKEN_FACTORY })
        assertTrue(merged.any { it.id == "gemma4" && it.group == ChatModelProviderGroup.TOKEN_FACTORY })
    }

    @Test
    fun modelCatalog_mergesCustomDefaultAndRemoteIds() {
        val merged = ChatModelCatalog.mergeOptions(
            defaultModelId = "my-custom-model",
            remoteIds = listOf("glm5.3-flash", "new-token-factory-model", "sarvam-next"),
        )
        assertTrue(merged.any { it.id == "my-custom-model" && it.group == ChatModelProviderGroup.CUSTOM })
        assertTrue(merged.any { it.id == "new-token-factory-model" && it.group == ChatModelProviderGroup.TOKEN_FACTORY })
        assertTrue(merged.any { it.id == "sarvam-next" && it.group == ChatModelProviderGroup.SARVAM })
        assertEquals(1, merged.count { it.id == "glm5.3-flash" })
    }

    @Test
    fun modelCatalog_derivesModelsEndpointAndParsesResponse() {
        assertEquals(
            "https://api.sarvam.ai/v2/models",
            ChatModelCatalog.modelsEndpointFor("https://api.sarvam.ai/v2/chat/completions"),
        )
        assertNull(ChatModelCatalog.modelsEndpointFor("http://insecure.local/v2/chat/completions"))

        val parsed = ChatModelCatalog.parseModelIds(
            """{"object":"list","data":[{"id":"sarvam-105b"},{"id":"glm5.3-flash"},{"id":"sarvam-105b"}]}""",
        )
        assertEquals(listOf("sarvam-105b", "glm5.3-flash"), parsed)
    }

    @Test
    fun modelCatalog_visionCapabilityFlags() {
        assertTrue(ChatModelCatalog.supportsVision("gemma4"))
        assertTrue(ChatModelCatalog.supportsVision("glm5.3-flash"))
        assertFalse(ChatModelCatalog.supportsVision("sarvam-105b"))
        assertFalse(ChatModelCatalog.supportsVision("glm5.3"))
        assertFalse(ChatModelCatalog.supportsVision("unknown-custom-model"))
    }

    @Test
    fun attachmentRouter_routesByVisionAndExplicitDocAiChoice() {
        // Image + vision model + AUTO -> direct multimodal vision (no Doc AI upload)
        assertEquals(
            AttachmentRouteDecision.SEND_DIRECT_VISION,
            AttachmentRouter.resolve("photo.jpg", "image/jpeg", modelSupportsVision = true),
        )
        // Image + vision model + explicit Doc AI mode -> Document AI
        assertEquals(
            AttachmentRouteDecision.PARSE_WITH_DOCUMENT_AI,
            AttachmentRouter.resolve(
                "photo.jpg",
                "image/jpeg",
                modelSupportsVision = true,
                routeMode = AttachmentRouteMode.DOCUMENT_AI,
            ),
        )
        // Image + vision model + explicit user prompt -> Document AI
        assertEquals(
            AttachmentRouteDecision.PARSE_WITH_DOCUMENT_AI,
            AttachmentRouter.resolve(
                "receipt.png",
                "image/png",
                modelSupportsVision = true,
                promptText = "Please use doc ai to extract tables",
            ),
        )
        // Image + non-vision model + AUTO -> ask user (Doc AI or switch model)
        assertEquals(
            AttachmentRouteDecision.NEEDS_VISION_OR_DOC_AI,
            AttachmentRouter.resolve("photo.jpg", "image/jpeg", modelSupportsVision = false),
        )
        // Image + non-vision model + explicit Doc AI -> Document AI
        assertEquals(
            AttachmentRouteDecision.PARSE_WITH_DOCUMENT_AI,
            AttachmentRouter.resolve(
                "photo.jpg",
                "image/jpeg",
                modelSupportsVision = false,
                routeMode = AttachmentRouteMode.DOCUMENT_AI,
            ),
        )
        // Markdown local by default, Doc AI if explicitly chosen
        assertEquals(
            AttachmentRouteDecision.READ_LOCAL_TEXT,
            AttachmentRouter.resolve("notes.md", "text/markdown", modelSupportsVision = false),
        )
        assertEquals(
            AttachmentRouteDecision.PARSE_WITH_DOCUMENT_AI,
            AttachmentRouter.resolve(
                "notes.md",
                "text/markdown",
                modelSupportsVision = false,
                routeMode = AttachmentRouteMode.DOCUMENT_AI,
            ),
        )
        // PDF always requires Document AI even on a vision model
        assertEquals(
            AttachmentRouteDecision.PARSE_WITH_DOCUMENT_AI,
            AttachmentRouter.resolve("report.pdf", "application/pdf", modelSupportsVision = true),
        )
    }

    @Test
    fun openAiChatService_encodesMultimodalImagePartsAndLowReasoningForGlmFlash() {
        val request = ChatCompletionRequest(
            model = "glm5.3-flash",
            messages = listOf(
                ChatCompletionMessage(role = "system", content = "Be concise"),
                ChatCompletionMessage(role = "user", content = "What is this?"),
            ),
        )
        val encoded = OpenAiChatService.encodeMultimodalRequestJson(
            payload = request,
            imageDataUrlsByIndex = mapOf(1 to listOf("data:image/jpeg;base64,AAAA")),
        )
        assertTrue(encoded.contains("\"type\":\"image_url\""))
        assertTrue(encoded.contains("data:image/jpeg;base64,AAAA"))
        assertTrue(encoded.contains("\"type\":\"text\""))
        assertTrue(encoded.contains("\"reasoning_effort\":\"low\""))
    }

    @Test
    fun messageAttachment_detectsImageMarkdownAndPlainText() {
        val md = MessageAttachment("1", "README.md", "application/octet-stream", "/tmp/1.md")
        assertTrue(md.isMarkdown)
        assertFalse(md.isPlainText)
        assertFalse(md.isImage)
        assertTrue(md.canPreview)

        val txt = MessageAttachment("2", "notes.txt", "text/plain", "/tmp/2.txt")
        assertTrue(txt.isPlainText)
        assertFalse(txt.isMarkdown)
        assertTrue(txt.canPreview)

        val img = MessageAttachment("3", "photo.jpg", "image/jpeg", "/tmp/3.jpg")
        assertTrue(img.isImage)
        assertFalse(img.isMarkdown)
        assertTrue(img.canPreview)

        val pdf = MessageAttachment("4", "report.pdf", "application/pdf", "/tmp/4.pdf")
        assertFalse(pdf.isImage)
        assertFalse(pdf.isMarkdown)
        assertFalse(pdf.isPlainText)
        assertFalse(pdf.canPreview)
    }

    @Test
    fun migration4To5_andVoiceOverrideChatModel() {
        assertEquals(4, ChatDatabase.MIGRATION_4_5.startVersion)
        assertEquals(5, ChatDatabase.MIGRATION_4_5.endVersion)
        assertFalse(ConversationVoiceSettingsEntity("c1").hasAnyOverride)
        assertTrue(ConversationVoiceSettingsEntity("c1", chatModel = "glm5.3-flash").hasAnyOverride)
    }
}
