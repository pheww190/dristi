package com.dristi.app.data.notes

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Query(
        """
        SELECT * FROM notes
        WHERE (remindAt IS NOT NULL OR snoozeUntil IS NOT NULL)
          AND reminderState IN ('PENDING', 'SNOOZED')
        ORDER BY COALESCE(snoozeUntil, remindAt) ASC
        """,
    )
    fun observeActiveReminders(): Flow<List<NoteEntity>>

    @Query(
        """
        SELECT * FROM notes
        WHERE (remindAt IS NOT NULL OR snoozeUntil IS NOT NULL)
          AND reminderState IN ('PENDING', 'SNOOZED')
        ORDER BY COALESCE(snoozeUntil, remindAt) ASC
        """,
    )
    suspend fun getActiveReminders(): List<NoteEntity>

    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    suspend fun getAll(): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE conversationId = :conversationId ORDER BY updatedAt DESC")
    fun observeByConversation(conversationId: String): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE conversationId = :conversationId ORDER BY updatedAt DESC")
    suspend fun getByConversation(conversationId: String): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): NoteEntity?

    @Query(
        """
        SELECT * FROM notes
        WHERE title LIKE '%' || :query || '%' OR body LIKE '%' || :query || '%'
        ORDER BY updatedAt DESC
        """,
    )
    suspend fun search(query: String): List<NoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(note: NoteEntity)

    @Update
    suspend fun update(note: NoteEntity)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteById(id: String)
}
