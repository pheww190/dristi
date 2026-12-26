package com.dristi.app.platform.notes

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.dristi.app.core.log.Log
import com.dristi.app.data.notes.NoteEntity
import com.dristi.app.data.notes.NoteRepository
import com.dristi.app.data.notes.ReminderState
import com.dristi.app.data.notes.ReminderTimeCalculator

/**
 * Schedules timed note reminders via [AlarmManager] for Doze-accurate delivery.
 * Uses exact alarms when allowed on API 31+, falling back gracefully to inexact
 * `setAndAllowWhileIdle` if exact-alarm access is revoked.
 */
class ReminderScheduler(
    private val context: Context,
    private val noteRepository: NoteRepository,
) {
    private val alarmManager: AlarmManager?
        get() = context.getSystemService(AlarmManager::class.java)

    fun schedule(note: NoteEntity) {
        val triggerAt = note.nextTriggerAt()
        val state = note.reminderStateEnum()
        if (triggerAt == null || (state != ReminderState.PENDING && state != ReminderState.SNOOZED)) {
            cancel(note.id)
            return
        }
        val am = alarmManager ?: return
        val pi = buildFirePendingIntent(note.id)
        val safeTrigger = triggerAt.coerceAtLeast(System.currentTimeMillis() + 1_000L)

        try {
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.canScheduleExactAlarms()
            } else {
                true
            }
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pi)
                Log.d(TAG, "Scheduled exact reminder for note ${note.id} at $safeTrigger")
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pi)
                Log.d(TAG, "Scheduled inexact reminder (exact alarm unavailable) for note ${note.id}")
            }
        } catch (se: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pi)
            Log.w(TAG, "Exact alarm denied for note ${note.id}; fell back to inexact: ${se.message}")
        }
    }

    fun cancel(noteId: String) {
        val am = alarmManager ?: return
        am.cancel(buildFirePendingIntent(noteId))
    }

    suspend fun rescheduleAllPending(nowMs: Long = System.currentTimeMillis()) {
        val reminders = noteRepository.getActiveReminders()
        for (note in reminders) {
            val triggerAt = note.nextTriggerAt() ?: continue
            if (triggerAt <= nowMs) {
                val overdueMs = nowMs - triggerAt
                if (overdueMs < CATCH_UP_WINDOW_MS) {
                    // Fire shortly after boot/launch for recently missed reminders.
                    schedule(
                        if (note.reminderStateEnum() == ReminderState.SNOOZED) {
                            note.copy(snoozeUntil = nowMs + 2_000L)
                        } else {
                            note.copy(remindAt = nowMs + 2_000L)
                        },
                    )
                } else {
                    val base = note.remindAt ?: triggerAt
                    val nextAt = ReminderTimeCalculator.nextOccurrence(base, note.repeatEnum(), nowMs)
                    if (nextAt != null) {
                        val updated = noteRepository.setReminder(note.id, nextAt, note.repeatEnum())
                        if (updated != null) schedule(updated)
                    }
                }
            } else {
                schedule(note)
            }
        }
    }

    private fun buildFirePendingIntent(noteId: String): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_FIRE
            putExtra(ReminderReceiver.EXTRA_NOTE_ID, noteId)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode(noteId, 1),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val TAG = "ReminderScheduler"
        private const val CATCH_UP_WINDOW_MS = 24L * 60L * 60L * 1000L

        fun requestCode(noteId: String, salt: Int): Int = (noteId.hashCode() * 31 + salt) and 0x7FFFFFFF
    }
}
