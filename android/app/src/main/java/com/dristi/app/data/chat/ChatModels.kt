package com.dristi.app.data.chat

enum class Role {
    USER,
    ASSISTANT,
    TOOL,
}

enum class MessageStatus {
    COMPLETE,
    STREAMING,
    ERROR,
}

enum class ToolCallStatus {
    RUNNING,
    SUCCESS,
    PERMISSION_DENIED,
    FAILED,
}

data class ToolCallRecord(
    val id: String,
    val callId: String,
    val toolName: String,
    val argumentsJson: String,
    val resultText: String,
    val status: ToolCallStatus,
    val errorCode: String? = null,
    val durationMs: Long = 0L,
    val orderIndex: Int = 0,
    val createdAt: Long = 0L,
)

data class ChatMessage(
    val id: String,
    val role: Role,
    val text: String,
    val timestamp: Long,
    val status: MessageStatus,
    val reasoning: String? = null,
    val toolCalls: List<ToolCallRecord> = emptyList(),
)

data class Conversation(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val lastMessagePreview: String? = null,
)
