package com.dristi.app

import com.dristi.app.data.chat.ChatDao
import com.dristi.app.data.chat.ChatRepository
import com.dristi.app.data.chat.ConversationEntity
import com.dristi.app.data.chat.ConversationWithPreview
import com.dristi.app.data.chat.MessageEntity
import com.dristi.app.data.chat.MessageStatus
import com.dristi.app.data.chat.Role
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRepositoryTest {

    private class FakeChatDao : ChatDao {
        private val conversations = MutableStateFlow<List<ConversationEntity>>(emptyList())
        private val messages = MutableStateFlow<List<MessageEntity>>(emptyList())

        override fun observeConversations(): Flow<List<ConversationWithPreview>> =
            conversations.map { list ->
                list.sortedByDescending { it.updatedAt }.map { c ->
                    val latest = messages.value
                        .filter { it.conversationId == c.id }
                        .maxByOrNull { it.createdAt }
                    ConversationWithPreview(
                        id = c.id,
                        title = c.title,
                        createdAt = c.createdAt,
                        updatedAt = c.updatedAt,
                        lastMessagePreview = latest?.content,
                    )
                }
            }

        override fun observeMessages(conversationId: String): Flow<List<MessageEntity>> =
            messages.map { list ->
                list.filter { it.conversationId == conversationId }
                    .sortedByDescending { it.createdAt }
            }

        override suspend fun insertConversation(conversation: ConversationEntity) {
            conversations.value = conversations.value.filterNot { it.id == conversation.id } + conversation
        }

        override suspend fun insertMessage(message: MessageEntity) {
            messages.value = messages.value.filterNot { it.id == message.id } + message
        }

        override suspend fun updateMessage(id: String, content: String, status: String) {
            messages.value = messages.value.map {
                if (it.id == id) it.copy(content = content, status = status) else it
            }
        }

        override suspend fun renameConversation(id: String, title: String, now: Long) {
            conversations.value = conversations.value.map {
                if (it.id == id) it.copy(title = title, updatedAt = now) else it
            }
        }

        override suspend fun touchConversation(id: String, now: Long) {
            conversations.value = conversations.value.map {
                if (it.id == id) it.copy(updatedAt = now) else it
            }
        }

        override suspend fun deleteConversation(id: String) {
            conversations.value = conversations.value.filterNot { it.id == id }
            messages.value = messages.value.filterNot { it.conversationId == id }
        }

        override suspend fun getConversation(id: String): ConversationEntity? =
            conversations.value.find { it.id == id }

        override suspend fun getMessagesOnce(conversationId: String): List<MessageEntity> =
            messages.value.filter { it.conversationId == conversationId }.sortedBy { it.createdAt }
    }

    @Test
    fun firstUserMessageAutoTitlesToFortyChars() = runTest {
        var time = 1_000L
        var nextId = 1
        val repo = ChatRepository(
            dao = FakeChatDao(),
            clock = { time++ },
            idGenerator = { "id-${nextId++}" },
        )

        val convo = repo.createConversation()
        val longMessage = "This is a very long first message that definitely exceeds forty characters easily"
        repo.appendMessage(convo.id, Role.USER, longMessage, MessageStatus.COMPLETE)

        val updated = repo.getConversation(convo.id)
        assertEquals(longMessage.take(40), updated?.title)
    }

    @Test
    fun subsequentUserMessageDoesNotOverwriteCustomTitle() = runTest {
        var time = 1_000L
        val repo = ChatRepository(dao = FakeChatDao(), clock = { time++ })

        val convo = repo.createConversation()
        repo.renameConversation(convo.id, "Travel Plan")
        repo.appendMessage(convo.id, Role.USER, "Book flights tomorrow", MessageStatus.COMPLETE)

        assertEquals("Travel Plan", repo.getConversation(convo.id)?.title)
    }

    @Test
    fun deleteConversationRemovesMessages() = runTest {
        var time = 1_000L
        val repo = ChatRepository(dao = FakeChatDao(), clock = { time++ })

        val convo = repo.createConversation()
        repo.appendMessage(convo.id, Role.USER, "Hello", MessageStatus.COMPLETE)
        repo.deleteConversation(convo.id)

        assertTrue(repo.observeConversations().first().isEmpty())
        assertTrue(repo.getMessagesOnce(convo.id).isEmpty())
    }
}
