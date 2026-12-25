package com.dristi.app.domain.chat

import com.dristi.app.core.error.AppError
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.chat.ToolCallRecord
import kotlinx.coroutines.flow.Flow

interface ChatService {
    fun send(history: List<ChatMessage>): Flow<ChatEvent>
}

sealed interface ChatEvent {
    data object Started : ChatEvent
    data class Thinking(val text: String) : ChatEvent
    data class ToolCallStarted(
        val callId: String,
        val toolName: String,
        val argumentsJson: String,
    ) : ChatEvent
    data class ToolCallCompleted(val record: ToolCallRecord) : ChatEvent
    data class Delta(val text: String) : ChatEvent
    data class Completed(
        val text: String,
        val reasoning: String? = null,
        val toolCalls: List<ToolCallRecord> = emptyList(),
    ) : ChatEvent
    data class Failed(
        val error: AppError,
        val reasoning: String? = null,
        val toolCalls: List<ToolCallRecord> = emptyList(),
    ) : ChatEvent
}
