package com.dristi.app.data.chat

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/**
 * Per-conversation overrides for Lively / voice settings.
 * Any `null` field inherits from the global defaults in [com.dristi.app.data.settings.SettingsRepository].
 */
@Entity(
    tableName = "conversation_voice_settings",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ConversationVoiceSettingsEntity(
    @PrimaryKey val conversationId: String,
    val ttsModel: String? = null,
    val ttsSpeaker: String? = null,
    val languageCode: String? = null,
    val languageLocked: Boolean? = null,
    val outputMode: String? = null,
    val sttMode: String? = null,
    val chatModel: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val hasAnyOverride: Boolean
        get() = ttsModel != null ||
            ttsSpeaker != null ||
            languageCode != null ||
            languageLocked != null ||
            outputMode != null ||
            sttMode != null ||
            chatModel != null
}
