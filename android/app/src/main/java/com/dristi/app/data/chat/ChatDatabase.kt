package com.dristi.app.data.chat

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        MessageToolCallEntity::class,
        ConversationVoiceSettingsEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class ChatDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao

    companion object {
        private const val DB_NAME = "dristi_chat.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN reasoning TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `message_tool_calls` (
                        `id` TEXT NOT NULL,
                        `messageId` TEXT NOT NULL,
                        `callId` TEXT NOT NULL,
                        `toolName` TEXT NOT NULL,
                        `argumentsJson` TEXT NOT NULL,
                        `resultText` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `errorCode` TEXT,
                        `durationMs` INTEGER NOT NULL,
                        `orderIndex` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`messageId`) REFERENCES `messages`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_message_tool_calls_messageId` ON `message_tool_calls` (`messageId`)",
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `conversation_voice_settings` (
                        `conversationId` TEXT NOT NULL,
                        `ttsModel` TEXT,
                        `ttsSpeaker` TEXT,
                        `languageCode` TEXT,
                        `languageLocked` INTEGER,
                        `outputMode` TEXT,
                        `sttMode` TEXT,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`conversationId`),
                        FOREIGN KEY(`conversationId`) REFERENCES `conversations`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN translatedText TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN translatedLanguage TEXT")
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversation_voice_settings ADD COLUMN chatModel TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN attachmentId TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN attachmentTitle TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN attachmentMimeType TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN attachmentLocalPath TEXT")
            }
        }

        fun create(context: Context): ChatDatabase =
            Room.databaseBuilder(context.applicationContext, ChatDatabase::class.java, DB_NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
    }
}
