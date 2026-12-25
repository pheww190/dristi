package com.dristi.app.data.chat

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "message_tool_calls",
    foreignKeys = [
        ForeignKey(
            entity = MessageEntity::class,
            parentColumns = ["id"],
            childColumns = ["messageId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("messageId")],
)
data class MessageToolCallEntity(
    @PrimaryKey val id: String,
    val messageId: String,
    val callId: String,
    val toolName: String,
    val argumentsJson: String,
    val resultText: String,
    val status: String,
    val errorCode: String? = null,
    val durationMs: Long = 0L,
    val orderIndex: Int = 0,
    val createdAt: Long = 0L,
)
