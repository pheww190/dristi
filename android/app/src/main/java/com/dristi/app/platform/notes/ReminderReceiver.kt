package com.dristi.app.platform.notes

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.dristi.app.DristiApp
import com.dristi.app.MainActivity
import com.dristi.app.R
import com.dristi.app.core.log.Log
import com.dristi.app.data.notes.NoteEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Fires timed note reminder notifications and handles **Snooze 10 min** and **Done** actions.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val noteId = intent.getStringExtra(EXTRA_NOTE_ID) ?: return
        val app = context.applicationContext as? DristiApp ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_FIRE -> handleFire(context, app, noteId)
                    ACTION_SNOOZE -> handleSnooze(context, app, noteId)
                    ACTION_DONE -> handleDone(context, app, noteId)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Reminder action ${intent.action} failed for $noteId: ${e.message}", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun handleFire(context: Context, app: DristiApp, noteId: String) {
        val note = app.container.noteRepository.getById(noteId) ?: return
        postReminderNotification(context, note)
        val updated = app.container.noteRepository.markFiredAndAdvance(noteId)
        if (updated != null && updated.nextTriggerAt() != null && updated.repeat != "NONE") {
            app.container.reminderScheduler.schedule(updated)
        }
    }

    private suspend fun handleSnooze(context: Context, app: DristiApp, noteId: String) {
        cancelNotification(context, noteId)
        val updated = app.container.noteRepository.snoozeReminder(noteId, DEFAULT_SNOOZE_MINUTES)
        if (updated != null) {
            app.container.reminderScheduler.schedule(updated)
        }
    }

    private suspend fun handleDone(context: Context, app: DristiApp, noteId: String) {
        cancelNotification(context, noteId)
        app.container.reminderScheduler.cancel(noteId)
        app.container.noteRepository.completeReminder(noteId)
    }

    private fun cancelNotification(context: Context, noteId: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(notificationId(noteId))
    }

    private fun postReminderNotification(context: Context, note: NoteEntity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "POST_NOTIFICATIONS not granted; skipped notification for reminder ${note.id}")
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.reminder_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        )
        manager.createNotificationChannel(channel)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_NOTE_ID, note.id)
        }
        val openPending = PendingIntent.getActivity(
            context,
            ReminderScheduler.requestCode(note.id, 10),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val snoozeIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_SNOOZE
            putExtra(EXTRA_NOTE_ID, note.id)
        }
        val snoozePending = PendingIntent.getBroadcast(
            context,
            ReminderScheduler.requestCode(note.id, 20),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val doneIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_DONE
            putExtra(EXTRA_NOTE_ID, note.id)
        }
        val donePending = PendingIntent.getBroadcast(
            context,
            ReminderScheduler.requestCode(note.id, 30),
            doneIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val bodyText = note.body.trim().take(200)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_schedule)
            .setContentTitle(note.title.ifBlank { context.getString(R.string.reminder_channel_name) })
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .addAction(0, context.getString(R.string.reminder_action_snooze), snoozePending)
            .addAction(0, context.getString(R.string.reminder_action_done), donePending)
            .build()

        manager.notify(notificationId(note.id), notification)
    }

    companion object {
        private const val TAG = "ReminderReceiver"
        const val CHANNEL_ID = "dristi_reminders"
        const val ACTION_FIRE = "com.dristi.app.action.REMINDER_FIRE"
        const val ACTION_SNOOZE = "com.dristi.app.action.REMINDER_SNOOZE"
        const val ACTION_DONE = "com.dristi.app.action.REMINDER_DONE"
        const val EXTRA_NOTE_ID = "extra_note_id"
        const val EXTRA_OPEN_NOTE_ID = "extra_open_note_id"
        const val DEFAULT_SNOOZE_MINUTES = 10

        fun notificationId(noteId: String): Int = (noteId.hashCode() and 0x7FFFFFFF).coerceAtLeast(1000)
    }
}
