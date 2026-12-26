package com.dristi.app.data.voice

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

object VoicePreviewCacheKey {
    fun build(modelId: String, speakerId: String, languageCode: String): String {
        val normModel = modelId.trim().lowercase()
        val normSpeaker = speakerId.trim().lowercase()
        val normLang = SarvamVoiceConfig.toTtsLanguageCode(languageCode).lowercase()
        return "$normModel|$normSpeaker|$normLang"
    }
}

@Entity(tableName = "voice_previews")
data class VoicePreviewEntity(
    @PrimaryKey val cacheKey: String,
    val modelId: String,
    val speakerId: String,
    val languageCode: String,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val audioBytes: ByteArray,
    val mimeType: String = "audio/mpeg",
    val createdAt: Long = System.currentTimeMillis(),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VoicePreviewEntity) return false
        return cacheKey == other.cacheKey &&
            modelId == other.modelId &&
            speakerId == other.speakerId &&
            languageCode == other.languageCode &&
            audioBytes.contentEquals(other.audioBytes) &&
            mimeType == other.mimeType &&
            createdAt == other.createdAt
    }

    override fun hashCode(): Int {
        var result = cacheKey.hashCode()
        result = 31 * result + modelId.hashCode()
        result = 31 * result + speakerId.hashCode()
        result = 31 * result + languageCode.hashCode()
        result = 31 * result + audioBytes.contentHashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + createdAt.hashCode()
        return result
    }
}

@Dao
interface VoicePreviewDao {
    @Query("SELECT * FROM voice_previews WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getByKey(cacheKey: String): VoicePreviewEntity?

    @Query("SELECT cacheKey FROM voice_previews")
    fun observeCachedKeys(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: VoicePreviewEntity)

    @Query("DELETE FROM voice_previews")
    suspend fun clearAll()
}

@Database(
    entities = [VoicePreviewEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class VoicePreviewDatabase : RoomDatabase() {
    abstract fun voicePreviewDao(): VoicePreviewDao

    companion object {
        private const val DB_NAME = "dristi_voice_previews.db"

        fun create(context: Context): VoicePreviewDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                VoicePreviewDatabase::class.java,
                DB_NAME,
            )
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
