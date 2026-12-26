package com.dristi.app.data.notes

import java.util.UUID
import kotlinx.coroutines.flow.Flow

class NoteRepository(private val dao: NoteDao) {
    fun observeAll(): Flow<List<NoteEntity>> = dao.observeAll()

    fun observeActiveReminders(): Flow<List<NoteEntity>> = dao.observeActiveReminders()

    suspend fun getAll(): List<NoteEntity> = dao.getAll()

    fun observeByConversation(conversationId: String): Flow<List<NoteEntity>> =
        dao.observeByConversation(conversationId)

    suspend fun getByConversation(conversationId: String): List<NoteEntity> =
        dao.getByConversation(conversationId)

    suspend fun getActiveReminders(): List<NoteEntity> = dao.getActiveReminders()

    suspend fun getById(id: String): NoteEntity? = dao.getById(id)

    suspend fun search(query: String?): List<NoteEntity> {
        val q = query?.trim().orEmpty()
        return if (q.isEmpty()) dao.getAll() else dao.search(q)
    }

    suspend fun createNote(
        title: String,
        body: String = "",
        remindAt: Long? = null,
        repeat: ReminderRepeat = ReminderRepeat.NONE,
        conversationId: String? = null,
    ): NoteEntity {
        val now = System.currentTimeMillis()
        val hasReminder = remindAt != null && remindAt > 0L
        val entity = NoteEntity(
            id = UUID.randomUUID().toString(),
            title = title.trim(),
            body = body.trim(),
            createdAt = now,
            updatedAt = now,
            remindAt = if (hasReminder) remindAt else null,
            repeat = if (hasReminder) repeat.name else ReminderRepeat.NONE.name,
            reminderState = if (hasReminder) ReminderState.PENDING.name else ReminderState.NONE.name,
            conversationId = conversationId?.takeIf { it.isNotBlank() },
        )
        dao.insert(entity)
        return entity
    }

    suspend fun updateNote(
        id: String,
        title: String? = null,
        body: String? = null,
    ): NoteEntity? {
        val existing = dao.getById(id) ?: return null
        val updated = existing.copy(
            title = title?.trim() ?: existing.title,
            body = body?.trim() ?: existing.body,
            updatedAt = System.currentTimeMillis(),
        )
        dao.update(updated)
        return updated
    }

    suspend fun setReminder(
        id: String,
        remindAt: Long,
        repeat: ReminderRepeat = ReminderRepeat.NONE,
    ): NoteEntity? {
        val existing = dao.getById(id) ?: return null
        val updated = existing.copy(
            remindAt = remindAt,
            repeat = repeat.name,
            reminderState = ReminderState.PENDING.name,
            snoozeUntil = null,
            updatedAt = System.currentTimeMillis(),
        )
        dao.update(updated)
        return updated
    }

    suspend fun clearReminder(id: String): NoteEntity? {
        val existing = dao.getById(id) ?: return null
        val updated = existing.copy(
            remindAt = null,
            repeat = ReminderRepeat.NONE.name,
            reminderState = ReminderState.NONE.name,
            snoozeUntil = null,
            updatedAt = System.currentTimeMillis(),
        )
        dao.update(updated)
        return updated
    }

    suspend fun snoozeReminder(id: String, minutes: Int): NoteEntity? {
        val existing = dao.getById(id) ?: return null
        val snoozeAt = System.currentTimeMillis() + minutes.coerceAtLeast(1) * 60_000L
        val updated = existing.copy(
            snoozeUntil = snoozeAt,
            reminderState = ReminderState.SNOOZED.name,
            updatedAt = System.currentTimeMillis(),
        )
        dao.update(updated)
        return updated
    }

    suspend fun completeReminder(id: String): NoteEntity? {
        val existing = dao.getById(id) ?: return null
        val updated = existing.copy(
            reminderState = ReminderState.DONE.name,
            snoozeUntil = null,
            updatedAt = System.currentTimeMillis(),
        )
        dao.update(updated)
        return updated
    }

    suspend fun markFiredAndAdvance(id: String, firedAtMs: Long = System.currentTimeMillis()): NoteEntity? {
        val existing = dao.getById(id) ?: return null
        val repeat = existing.repeatEnum()
        // If this fire was a snoozed alert on a repeating reminder, keep its original recurring
        // slot in `remindAt` without drifting the schedule forward by the snooze offset.
        val wasSnoozed = existing.reminderStateEnum() == ReminderState.SNOOZED
        val nextAt = if (wasSnoozed && repeat != ReminderRepeat.NONE && existing.remindAt != null) {
            if (existing.remindAt > firedAtMs) {
                existing.remindAt
            } else {
                ReminderTimeCalculator.nextOccurrence(existing.remindAt, repeat, firedAtMs)
            }
        } else {
            existing.remindAt?.let {
                ReminderTimeCalculator.nextOccurrence(it, repeat, firedAtMs)
            }
        }
        val updated = if (nextAt != null) {
            existing.copy(
                remindAt = nextAt,
                reminderState = ReminderState.PENDING.name,
                snoozeUntil = null,
                lastFiredAt = firedAtMs,
                updatedAt = firedAtMs,
            )
        } else {
            existing.copy(
                lastFiredAt = firedAtMs,
                reminderState = ReminderState.DONE.name,
                snoozeUntil = null,
                updatedAt = firedAtMs,
            )
        }
        dao.update(updated)
        return updated
    }

    suspend fun deleteNote(id: String) {
        dao.deleteById(id)
    }
}
