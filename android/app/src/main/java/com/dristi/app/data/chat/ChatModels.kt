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

data class MessageAttachment(
    val id: String,
    val title: String,
    val mimeType: String,
    val localPath: String? = null,
) {
    private val lowerTitle: String get() = title.lowercase()
    private val lowerMime: String get() = mimeType.lowercase()

    val isImage: Boolean
        get() = lowerMime.startsWith("image/") ||
            lowerTitle.endsWith(".jpg") ||
            lowerTitle.endsWith(".jpeg") ||
            lowerTitle.endsWith(".png") ||
            lowerTitle.endsWith(".webp") ||
            lowerTitle.endsWith(".gif")

    val isMarkdown: Boolean
        get() = lowerMime.contains("markdown") ||
            lowerTitle.endsWith(".md") ||
            lowerTitle.endsWith(".markdown")

    val isPlainText: Boolean
        get() = !isMarkdown && (
            lowerMime == "text/plain" ||
                lowerTitle.endsWith(".txt") ||
                lowerTitle.endsWith(".log") ||
                lowerTitle.endsWith(".csv") ||
                lowerTitle.endsWith(".json")
            )

    val canPreview: Boolean
        get() = isImage || isMarkdown || isPlainText
}

data class ChatMessage(
    val id: String,
    val role: Role,
    val text: String,
    val timestamp: Long,
    val status: MessageStatus,
    val reasoning: String? = null,
    val toolCalls: List<ToolCallRecord> = emptyList(),
    val translatedText: String? = null,
    val translatedLanguage: String? = null,
    val attachment: MessageAttachment? = null,
    /** Transient base64 `data:image/...;base64,...` URLs sent directly to vision-capable models. */
    val imageDataUrls: List<String> = emptyList(),
)

data class Conversation(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val lastMessagePreview: String? = null,
)
