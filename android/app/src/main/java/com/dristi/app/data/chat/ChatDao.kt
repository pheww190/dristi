package com.dristi.app.data.chat

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class ConversationWithPreview(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val lastMessagePreview: String?,
)

data class MessageWithDetails(
    @Embedded val message: MessageEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "messageId",
    )
    val toolCalls: List<MessageToolCallEntity>,
)

@Dao
interface ChatDao {
    @Query(
        """
        SELECT c.id, c.title, c.createdAt, c.updatedAt,
            (SELECT m.content FROM messages m
             WHERE m.conversationId = c.id
             ORDER BY m.createdAt DESC, m.rowid DESC LIMIT 1) AS lastMessagePreview
        FROM conversations c
        ORDER BY c.updatedAt DESC
        """,
    )
    fun observeConversations(): Flow<List<ConversationWithPreview>>

    @Transaction
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt DESC, rowid DESC")
    fun observeMessages(conversationId: String): Flow<List<MessageWithDetails>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConversation(conversation: ConversationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertToolCalls(toolCalls: List<MessageToolCallEntity>)

    @Query("DELETE FROM message_tool_calls WHERE messageId = :messageId")
    suspend fun deleteToolCallsForMessage(messageId: String)

    @Query("UPDATE messages SET content = :content, status = :status, reasoning = :reasoning WHERE id = :id")
    suspend fun updateMessage(id: String, content: String, status: String, reasoning: String?)

    @Query("UPDATE conversations SET title = :title, updatedAt = :now WHERE id = :id")
    suspend fun renameConversation(id: String, title: String, now: Long)

    @Query("UPDATE conversations SET updatedAt = :now WHERE id = :id")
    suspend fun touchConversation(id: String, now: Long)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: String)

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getConversation(id: String): ConversationEntity?

    @Transaction
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC, rowid ASC")
    suspend fun getMessagesOnce(conversationId: String): List<MessageWithDetails>
}
