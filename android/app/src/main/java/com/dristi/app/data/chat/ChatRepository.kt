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
    ): ChatMessage {
        val now = clock()
        val entity = MessageEntity(
            id = idGenerator(),
            conversationId = conversationId,
            role = role.name,
            content = content,
            createdAt = now,
            status = status.name,
        )
        dao.insertMessage(entity)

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

        return entity.toDomain()
    }

    suspend fun updateMessage(
        conversationId: String,
        id: String,
        content: String,
        status: MessageStatus,
    ) {
        dao.updateMessage(id = id, content = content, status = status.name)
        dao.touchConversation(conversationId, clock())
    }

    private fun MessageEntity.toDomain(): ChatMessage = ChatMessage(
        id = id,
        role = runCatching { Role.valueOf(role) }.getOrDefault(Role.ASSISTANT),
        text = content,
        timestamp = createdAt,
        status = runCatching { MessageStatus.valueOf(status) }.getOrDefault(MessageStatus.COMPLETE),
    )

    companion object {
        const val DEFAULT_TITLE = "New chat"
        const val AUTO_TITLE_MAX_LENGTH = 40
    }
}
