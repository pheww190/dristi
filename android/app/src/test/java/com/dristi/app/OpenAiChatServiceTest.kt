package com.dristi.app

import com.dristi.app.core.error.DristiError
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.chat.MessageStatus
import com.dristi.app.data.chat.OpenAiChatService
import com.dristi.app.data.chat.Role
import com.dristi.app.data.settings.ApiSettings
import com.dristi.app.domain.chat.ChatEvent
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiChatServiceTest {

    @Test
    fun missingApiKeyEmitsMissingKeyFailure() = runTest {
        val service = OpenAiChatService(
            settingsProvider = { ApiSettings(apiKey = "   ") },
        )
        val events = service.send(
            listOf(ChatMessage("1", Role.USER, "Hello", 1L, MessageStatus.COMPLETE)),
        ).toList()

        assertEquals(listOf(ChatEvent.Started, ChatEvent.Failed(DristiError.MissingKey)), events)
    }

    @Test
    fun buildRequestExcludesErrorMessages() {
        val service = OpenAiChatService(
            settingsProvider = { ApiSettings(apiKey = "secret") },
        )
        val request = service.buildRequest(
            history = listOf(
                ChatMessage("1", Role.USER, "Hi", 1L, MessageStatus.COMPLETE),
                ChatMessage("2", Role.ASSISTANT, "Failed", 2L, MessageStatus.ERROR),
                ChatMessage("3", Role.ASSISTANT, "Hello!", 3L, MessageStatus.COMPLETE),
            ),
            model = "sarvam-105b",
        )

        assertEquals(2, request.messages.size)
        assertEquals("user", request.messages[0].role)
        assertEquals("assistant", request.messages[1].role)
    }

    @Test
    fun parseSuccessExtractsAssistantMessage() {
        val service = OpenAiChatService(settingsProvider = { ApiSettings() })
        val event = service.parseSuccess(
            """{"id":"123","choices":[{"index":0,"message":{"role":"assistant","content":"Hello there!"},"finish_reason":"stop"}]}""",
        )
        assertEquals(ChatEvent.Completed("Hello there!"), event)
    }

    @Test
    fun parseSuccessRejectsMalformedJson() {
        val service = OpenAiChatService(settingsProvider = { ApiSettings() })
        val event = service.parseSuccess("""{not-json""")
        assertTrue(event is ChatEvent.Failed)
        assertTrue((event as ChatEvent.Failed).error is DristiError.MalformedResponse)
    }

    @Test
    fun mapHttpErrorsReturnExpectedDristiErrors() {
        assertEquals(
            DristiError.InvalidKey,
            OpenAiChatService.mapHttpError(HttpStatusCode.Unauthorized, "sarvam-105b", null, null),
        )
        assertEquals(
            DristiError.InvalidKey,
            OpenAiChatService.mapHttpError(HttpStatusCode.Forbidden, "sarvam-105b", null, null),
        )
        assertEquals(
            DristiError.RateLimited(12),
            OpenAiChatService.mapHttpError(HttpStatusCode.TooManyRequests, "sarvam-105b", null, 12),
        )
        assertEquals(
            DristiError.NotFound("sarvam-105b"),
            OpenAiChatService.mapHttpError(HttpStatusCode.NotFound, "sarvam-105b", null, null),
        )
        assertEquals(
            DristiError.BadRequest("req-1"),
            OpenAiChatService.mapHttpError(HttpStatusCode.BadRequest, "sarvam-105b", "req-1", null),
        )
        assertEquals(
            DristiError.ServerError(503, "req-9"),
            OpenAiChatService.mapHttpError(HttpStatusCode.ServiceUnavailable, "sarvam-105b", "req-9", null),
        )
    }
}
