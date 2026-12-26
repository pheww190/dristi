package com.dristi.app.platform.scheduler

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dristi.app.DristiApp
import com.dristi.app.core.log.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Reschedules all enabled AI/Offline tasks and pending note reminders after device reboot
 * or exact-alarm permission changes.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        ) {
            return
        }
        val pendingResult = goAsync()
        val app = context.applicationContext as? DristiApp
        if (app == null) {
            pendingResult.finish()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (action == Intent.ACTION_BOOT_COMPLETED) {
                    Log.d(TAG, "BOOT_COMPLETED received — rescheduling enabled tasks and reminders")
                    app.container.taskScheduler.rescheduleAllEnabled()
                } else {
                    Log.d(TAG, "Exact alarm state changed — rescheduling reminders")
                }
                app.container.reminderScheduler.rescheduleAllPending()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to reschedule on $action: ${e.message}", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "BootReceiver"
    }
}
