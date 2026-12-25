package com.dristi.app.data.chat

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class ChatRepository(
    private val dao: ChatDao,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    fun observeConversations(): Flow<List<Conversation>> =
        dao.observeConversations().map { list ->
            list.map { item ->
                Conversation(
                    id = item.id,
                    title = item.title,
                    createdAt = item.createdAt,
                    updatedAt = item.updatedAt,
                    lastMessagePreview = item.lastMessagePreview,
                )
            }
        }

    fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
        dao.observeMessages(conversationId).map { list ->
            list.map { it.toDomain() }
        }

    suspend fun getConversation(id: String): Conversation? =
        dao.getConversation(id)?.let {
            Conversation(
                id = it.id,
                title = it.title,
                createdAt = it.createdAt,
                updatedAt = it.updatedAt,
            )
        }

    suspend fun getMessagesOnce(conversationId: String): List<ChatMessage> =
        dao.getMessagesOnce(conversationId).map { it.toDomain() }

    suspend fun createConversation(title: String = DEFAULT_TITLE): Conversation {
        val now = clock()
        val entity = ConversationEntity(
            id = idGenerator(),
            title = title,
            createdAt = now,
            updatedAt = now,
        )
        dao.insertConversation(entity)
        return Conversation(
            id = entity.id,
            title = entity.title,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
        )
    }

    suspend fun renameConversation(id: String, title: String) {
        val cleaned = title.trim().ifEmpty { DEFAULT_TITLE }
        dao.renameConversation(id, cleaned, clock())
    }

    suspend fun deleteConversation(id: String) {
        dao.deleteConversation(id)
    }

    suspend fun appendMessage(
        conversationId: String,
        role: Role,
        content: String,
        status: MessageStatus = MessageStatus.COMPLETE,
        reasoning: String? = null,
        toolCalls: List<ToolCallRecord> = emptyList(),
    ): ChatMessage {
        val now = clock()
        val messageId = idGenerator()
        val entity = MessageEntity(
            id = messageId,
            conversationId = conversationId,
            role = role.name,
            content = content,
            createdAt = now,
            status = status.name,
            reasoning = reasoning?.takeIf { it.isNotBlank() },
        )
        dao.insertMessage(entity)

        val toolCallEntities = toolCalls.mapIndexed { index, record ->
            MessageToolCallEntity(
                id = record.id.ifBlank { idGenerator() },
                messageId = messageId,
                callId = record.callId,
                toolName = record.toolName,
                argumentsJson = record.argumentsJson,
                resultText = record.resultText,
                status = record.status.name,
                errorCode = record.errorCode,
                durationMs = record.durationMs,
                orderIndex = index,
                createdAt = if (record.createdAt > 0L) record.createdAt else now,
            )
        }
        if (toolCallEntities.isNotEmpty()) {
            dao.insertToolCalls(toolCallEntities)
        }

        if (role == Role.USER) {
            val conversation = dao.getConversation(conversationId)
            if (conversation != null && conversation.title == DEFAULT_TITLE) {
                val autoTitle = content.trim().replace(Regex("\\s+"), " ").take(AUTO_TITLE_MAX_LENGTH)
                if (autoTitle.isNotEmpty()) {
                    dao.renameConversation(conversationId, autoTitle, now)
                } else {
                    dao.touchConversation(conversationId, now)
                }
            } else {
                dao.touchConversation(conversationId, now)
            }
        } else {
            dao.touchConversation(conversationId, now)
        }

        return MessageWithDetails(entity, toolCallEntities).toDomain()
    }

    suspend fun updateMessage(
        conversationId: String,
        id: String,
        content: String,
        status: MessageStatus,
        reasoning: String? = null,
        toolCalls: List<ToolCallRecord> = emptyList(),
    ) {
        val now = clock()
        dao.updateMessage(
            id = id,
            content = content,
            status = status.name,
            reasoning = reasoning?.takeIf { it.isNotBlank() },
        )
        dao.deleteToolCallsForMessage(id)
        if (toolCalls.isNotEmpty()) {
            dao.insertToolCalls(
                toolCalls.mapIndexed { index, record ->
                    MessageToolCallEntity(
                        id = record.id.ifBlank { idGenerator() },
                        messageId = id,
                        callId = record.callId,
                        toolName = record.toolName,
                        argumentsJson = record.argumentsJson,
                        resultText = record.resultText,
                        status = record.status.name,
                        errorCode = record.errorCode,
                        durationMs = record.durationMs,
                        orderIndex = index,
                        createdAt = if (record.createdAt > 0L) record.createdAt else now,
                    )
                },
            )
        }
        dao.touchConversation(conversationId, now)
    }

    private fun MessageWithDetails.toDomain(): ChatMessage = ChatMessage(
        id = message.id,
        role = runCatching { Role.valueOf(message.role) }.getOrDefault(Role.ASSISTANT),
        text = message.content,
        timestamp = message.createdAt,
        status = runCatching { MessageStatus.valueOf(message.status) }.getOrDefault(MessageStatus.COMPLETE),
        reasoning = message.reasoning,
        toolCalls = toolCalls
            .sortedBy { it.orderIndex }
            .map { tc ->
                ToolCallRecord(
                    id = tc.id,
                    callId = tc.callId,
                    toolName = tc.toolName,
                    argumentsJson = tc.argumentsJson,
                    resultText = tc.resultText,
                    status = runCatching { ToolCallStatus.valueOf(tc.status) }.getOrDefault(ToolCallStatus.FAILED),
                    errorCode = tc.errorCode,
                    durationMs = tc.durationMs,
                    orderIndex = tc.orderIndex,
                    createdAt = tc.createdAt,
                )
            },
    )

    companion object {
        const val DEFAULT_TITLE = "New chat"
        const val AUTO_TITLE_MAX_LENGTH = 40
    }
}
