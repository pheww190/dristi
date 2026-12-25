package com.dristi.app

import com.dristi.app.data.chat.ChatDao
import com.dristi.app.data.chat.ChatRepository
import com.dristi.app.data.chat.ConversationEntity
import com.dristi.app.data.chat.ConversationWithPreview
import com.dristi.app.data.chat.MessageEntity
import com.dristi.app.data.chat.MessageStatus
import com.dristi.app.data.chat.MessageToolCallEntity
import com.dristi.app.data.chat.MessageWithDetails
import com.dristi.app.data.chat.Role
import com.dristi.app.data.chat.ToolCallRecord
import com.dristi.app.data.chat.ToolCallStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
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
        private val toolCalls = MutableStateFlow<List<MessageToolCallEntity>>(emptyList())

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

        override fun observeMessages(conversationId: String): Flow<List<MessageWithDetails>> =
            combine(messages, toolCalls) { msgList, callList ->
                msgList.filter { it.conversationId == conversationId }
                    .sortedByDescending { it.createdAt }
                    .map { msg ->
                        MessageWithDetails(
                            message = msg,
                            toolCalls = callList.filter { it.messageId == msg.id },
                        )
                    }
            }

        override suspend fun insertConversation(conversation: ConversationEntity) {
            conversations.value = conversations.value.filterNot { it.id == conversation.id } + conversation
        }

        override suspend fun insertMessage(message: MessageEntity) {
            messages.value = messages.value.filterNot { it.id == message.id } + message
        }

        override suspend fun insertToolCalls(toolCalls: List<MessageToolCallEntity>) {
            val newIds = toolCalls.map { it.id }.toSet()
            this.toolCalls.value = this.toolCalls.value.filterNot { it.id in newIds } + toolCalls
        }

        override suspend fun deleteToolCallsForMessage(messageId: String) {
            toolCalls.value = toolCalls.value.filterNot { it.messageId == messageId }
        }

        override suspend fun updateMessage(
            id: String,
            content: String,
            status: String,
            reasoning: String?,
        ) {
            messages.value = messages.value.map {
                if (it.id == id) it.copy(content = content, status = status, reasoning = reasoning) else it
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
            val removedMsgIds = messages.value.filter { it.conversationId == id }.map { it.id }.toSet()
            conversations.value = conversations.value.filterNot { it.id == id }
            messages.value = messages.value.filterNot { it.conversationId == id }
            toolCalls.value = toolCalls.value.filterNot { it.messageId in removedMsgIds }
        }

        override suspend fun getConversation(id: String): ConversationEntity? =
            conversations.value.find { it.id == id }

        override suspend fun getMessagesOnce(conversationId: String): List<MessageWithDetails> =
            messages.value
                .filter { it.conversationId == conversationId }
                .sortedBy { it.createdAt }
                .map { msg ->
                    MessageWithDetails(
                        message = msg,
                        toolCalls = toolCalls.value.filter { it.messageId == msg.id },
                    )
                }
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

    @Test
    fun appendMessagePersistsReasoningAndOrderedToolCalls() = runTest {
        var time = 1_000L
        var nextId = 1
        val repo = ChatRepository(
            dao = FakeChatDao(),
            clock = { time++ },
            idGenerator = { "id-${nextId++}" },
        )

        val convo = repo.createConversation()
        val calls = listOf(
            ToolCallRecord(
                id = "tc-1",
                callId = "call_1",
                toolName = "set_alarm",
                argumentsJson = """{"hour":7}""",
                resultText = "Alarm set",
                status = ToolCallStatus.SUCCESS,
                durationMs = 15L,
                orderIndex = 0,
            ),
            ToolCallRecord(
                id = "tc-2",
                callId = "call_2",
                toolName = "send_sms",
                argumentsJson = """{"to":"123"}""",
                resultText = "Permission denied: sms.send",
                status = ToolCallStatus.PERMISSION_DENIED,
                errorCode = "permission_denied",
                durationMs = 2L,
                orderIndex = 1,
            ),
        )
        repo.appendMessage(
            conversationId = convo.id,
            role = Role.ASSISTANT,
            content = "Done.",
            status = MessageStatus.COMPLETE,
            reasoning = "Check alarm and SMS permissions.",
            toolCalls = calls,
        )

        val saved = repo.getMessagesOnce(convo.id).single()
        assertEquals("Check alarm and SMS permissions.", saved.reasoning)
        assertEquals(2, saved.toolCalls.size)
        assertEquals("set_alarm", saved.toolCalls[0].toolName)
        assertEquals(ToolCallStatus.SUCCESS, saved.toolCalls[0].status)
        assertEquals("send_sms", saved.toolCalls[1].toolName)
        assertEquals(ToolCallStatus.PERMISSION_DENIED, saved.toolCalls[1].status)
    }
}
