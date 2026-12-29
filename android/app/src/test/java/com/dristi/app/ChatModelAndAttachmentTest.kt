package com.dristi.app

import com.dristi.app.data.chat.ChatDatabase
import com.dristi.app.data.chat.ChatModelCatalog
import com.dristi.app.data.chat.ChatModelProviderGroup
import com.dristi.app.data.chat.ConversationVoiceSettingsEntity
import com.dristi.app.data.chat.MessageAttachment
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
