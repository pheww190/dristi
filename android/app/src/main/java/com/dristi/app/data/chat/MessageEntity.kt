package com.dristi.app.data.chat

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("conversationId")],
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val role: String,
    val content: String,
    val createdAt: Long,
    val status: String,
    val reasoning: String? = null,
    val translatedText: String? = null,
    val translatedLanguage: String? = null,
    val attachmentId: String? = null,
    val attachmentTitle: String? = null,
    val attachmentMimeType: String? = null,
    val attachmentLocalPath: String? = null,
)
