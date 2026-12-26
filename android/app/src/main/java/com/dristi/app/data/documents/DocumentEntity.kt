package com.dristi.app.data.documents

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class DocumentStatus {
    PENDING,
    UPLOADING,
    PROCESSING,
    DONE,
    FAILED,
}

enum class DocumentSource {
    CAMERA,
    PICKER,
}

@Entity(
    tableName = "documents",
    indices = [Index("createdAt"), Index("conversationId")],
)
data class DocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val mimeType: String,
    val source: String = DocumentSource.PICKER.name,
    val localPath: String? = null,
    val languageCode: String = "en-IN",
    val status: String = DocumentStatus.PENDING.name,
    val jobId: String? = null,
    val markdown: String? = null,
    val extractedJson: String? = null,
    val pageCount: Int? = null,
    val error: String? = null,
    val conversationId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    fun statusEnum(): DocumentStatus =
        runCatching { DocumentStatus.valueOf(status) }.getOrDefault(DocumentStatus.PENDING)
}
