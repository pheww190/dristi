package com.dristi.app

import com.dristi.app.core.error.AppError
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.chat.MessageStatus
import com.dristi.app.data.chat.OpenAiChatService
import com.dristi.app.data.chat.Role
import com.dristi.app.data.chat.ToolCallStatus
import com.dristi.app.data.settings.ApiSettings
import com.dristi.app.domain.chat.ChatEvent
import com.dristi.app.domain.tools.ToolResult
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

        assertEquals(listOf(ChatEvent.Started, ChatEvent.Failed(AppError.MissingKey)), events)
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
        assertTrue((event as ChatEvent.Failed).error is AppError.MalformedResponse)
    }

    @Test
    fun mapHttpErrorsReturnExpectedDristiErrors() {
        assertEquals(
            AppError.InvalidKey,
            OpenAiChatService.mapHttpError(HttpStatusCode.Unauthorized, "sarvam-105b", null, null),
        )
        assertEquals(
            AppError.InvalidKey,
            OpenAiChatService.mapHttpError(HttpStatusCode.Forbidden, "sarvam-105b", null, null),
        )
        assertEquals(
            AppError.RateLimited(12),
            OpenAiChatService.mapHttpError(HttpStatusCode.TooManyRequests, "sarvam-105b", null, 12),
        )
        assertEquals(
            AppError.NotFound("sarvam-105b"),
            OpenAiChatService.mapHttpError(HttpStatusCode.NotFound, "sarvam-105b", null, null),
        )
        assertEquals(
            AppError.BadRequest("req-1"),
            OpenAiChatService.mapHttpError(HttpStatusCode.BadRequest, "sarvam-105b", "req-1", null),
        )
        assertEquals(
            AppError.ServerError(503, "req-9"),
            OpenAiChatService.mapHttpError(HttpStatusCode.ServiceUnavailable, "sarvam-105b", "req-9", null),
        )
    }

    @Test
    fun parseSuccessExtractsThinkTagsAndReasoningContent() {
        val service = OpenAiChatService(settingsProvider = { ApiSettings() })
        val event = service.parseSuccess(
            """{"id":"1","choices":[{"index":0,"message":{"role":"assistant","reasoning_content":"First step.","content":"<think>Second step.</think>\nFinal answer."},"finish_reason":"stop"}]}""",
        )
        assertEquals(
            ChatEvent.Completed(
                text = "Final answer.",
                reasoning = "First step.\n\nSecond step.",
            ),
            event,
        )
    }

    @Test
    fun sendExecutesToolCallLoopAndRecordsSuccessAndDenied() = runTest {
        var turn = 0
        var secondTurnToolMessages = 0
        val service = OpenAiChatService(
            settingsProvider = { ApiSettings(apiKey = "test-key") },
            includeTools = true,
            toolExecutor = { name, _ ->
                if (name == "set_alarm") {
                    ToolResult.Success("Alarm set for 07:00")
                } else {
                    ToolResult.Failure(AppError.PermissionDenied("sms.send"))
                }
            },
            completionTransport = { _, _, payload ->
                turn++
                if (turn == 1) {
                    OpenAiChatService.TransportResult.Ok(
                        """
                        {
                          "id": "r1",
                          "choices": [{
                            "index": 0,
                            "message": {
                              "role": "assistant",
                              "reasoning_content": "Need alarm and SMS tools.",
                              "tool_calls": [
                                {"id": "c1", "type": "function", "function": {"name": "set_alarm", "arguments": "{\"hour\":7,\"minute\":0}"}},
                                {"id": "c2", "type": "function", "function": {"name": "send_sms", "arguments": "{\"to\":\"123\",\"body\":\"Hi\"}"}}
                              ]
                            },
                            "finish_reason": "tool_calls"
                          }]
                        }
                        """.trimIndent(),
                    )
                } else {
                    secondTurnToolMessages = payload.messages.count { it.role == "tool" }
                    OpenAiChatService.TransportResult.Ok(
                        """{"id":"r2","choices":[{"index":0,"message":{"role":"assistant","content":"Alarm is set. SMS permission is turned off."},"finish_reason":"stop"}]}""",
                    )
                }
            },
        )

        val events = service.send(
            listOf(ChatMessage("u1", Role.USER, "Set alarm and text mom", 1L, MessageStatus.COMPLETE)),
        ).toList()

        assertEquals(2, turn)
        assertEquals(2, secondTurnToolMessages)
        val completed = events.last() as ChatEvent.Completed
        assertEquals("Alarm is set. SMS permission is turned off.", completed.text)
        assertEquals("Need alarm and SMS tools.", completed.reasoning)
        assertEquals(2, completed.toolCalls.size)
        assertEquals("set_alarm", completed.toolCalls[0].toolName)
        assertEquals(ToolCallStatus.SUCCESS, completed.toolCalls[0].status)
        assertEquals(0, completed.toolCalls[0].orderIndex)
        assertEquals("send_sms", completed.toolCalls[1].toolName)
        assertEquals(ToolCallStatus.PERMISSION_DENIED, completed.toolCalls[1].status)
        assertEquals("permission_denied", completed.toolCalls[1].errorCode)
        assertEquals(1, completed.toolCalls[1].orderIndex)
    }
}
