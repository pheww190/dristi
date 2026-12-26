package com.dristi.app.data.scheduler

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ScheduledTaskEntity::class,
        OfflineTaskEntity::class,
        TaskRunEntity::class,
        DeviceItemEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class TaskDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao

    companion object {
        private const val DB_NAME = "dristi_tasks.db"

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE scheduled_tasks ADD COLUMN conversationId TEXT")
                db.execSQL("ALTER TABLE offline_tasks ADD COLUMN conversationId TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_scheduled_tasks_conversationId ON scheduled_tasks(conversationId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_offline_tasks_conversationId ON offline_tasks(conversationId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS device_items (
                        id TEXT NOT NULL PRIMARY KEY,
                        kind TEXT NOT NULL,
                        title TEXT NOT NULL,
                        timeMs INTEGER,
                        externalId TEXT,
                        conversationId TEXT,
                        status TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_device_items_status_timeMs ON device_items(status, timeMs)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_device_items_conversationId ON device_items(conversationId)")
            }
        }

        @Volatile
        private var instance: TaskDatabase? = null

        fun create(context: Context): TaskDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    TaskDatabase::class.java,
                    DB_NAME,
                )
                    .addMigrations(MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
    }
}
