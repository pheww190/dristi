package com.dristi.app.domain.chat

import com.dristi.app.core.error.DristiError
import com.dristi.app.data.chat.ChatMessage
import kotlinx.coroutines.flow.Flow

interface ChatService {
    fun send(history: List<ChatMessage>): Flow<ChatEvent>
}

sealed interface ChatEvent {
    data object Started : ChatEvent
    data class Delta(val text: String) : ChatEvent
    data class Completed(val text: String) : ChatEvent
    data class Failed(val error: DristiError) : ChatEvent
}
