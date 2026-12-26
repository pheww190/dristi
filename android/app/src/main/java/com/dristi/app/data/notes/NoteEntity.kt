package com.dristi.app.data.notes

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Calendar

enum class ReminderRepeat {
    NONE,
    DAILY,
    WEEKLY,
    ;

    companion object {
        fun parse(raw: String?): ReminderRepeat = when (raw?.trim()?.uppercase()) {
            "DAILY" -> DAILY
            "WEEKLY" -> WEEKLY
            else -> NONE
        }
    }
}

enum class ReminderState {
    NONE,
    PENDING,
    SNOOZED,
    DONE,
}

@Entity(
    tableName = "notes",
    indices = [Index("conversationId")],
)
data class NoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val body: String,
    val createdAt: Long,
    val updatedAt: Long,
    val remindAt: Long? = null,
    val repeat: String = ReminderRepeat.NONE.name,
    val reminderState: String = ReminderState.NONE.name,
    val lastFiredAt: Long? = null,
    val snoozeUntil: Long? = null,
    val conversationId: String? = null,
) {
    fun repeatEnum(): ReminderRepeat = ReminderRepeat.parse(repeat)

    fun reminderStateEnum(): ReminderState =
        runCatching { ReminderState.valueOf(reminderState) }.getOrDefault(ReminderState.NONE)

    /** Effective next alarm trigger timestamp, honoring active snooze without losing the recurring slot. */
    fun nextTriggerAt(): Long? =
        if (reminderStateEnum() == ReminderState.SNOOZED && snoozeUntil != null && snoozeUntil > 0L) {
            snoozeUntil
        } else {
            remindAt
        }
}

object ReminderTimeCalculator {
    fun nextOccurrence(fromMs: Long, repeat: ReminderRepeat, nowMs: Long = System.currentTimeMillis()): Long? {
        if (repeat == ReminderRepeat.NONE) return null
        val cal = Calendar.getInstance().apply { timeInMillis = fromMs }
        val stepField = if (repeat == ReminderRepeat.DAILY) Calendar.DAY_OF_YEAR else Calendar.WEEK_OF_YEAR
        var guard = 0
        while (cal.timeInMillis <= nowMs && guard < 1000) {
            cal.add(stepField, 1)
            guard++
        }
        return cal.timeInMillis
    }
}
