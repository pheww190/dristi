package com.dristi.app.platform.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dristi.app.DristiApp
import com.dristi.app.core.log.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Reschedules all enabled AI and Offline tasks after device reboot, catching up
 * missed runs overdue by less than 24 hours once.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pendingResult = goAsync()
        val app = context.applicationContext as? DristiApp
        if (app == null) {
            pendingResult.finish()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Log.d(TAG, "BOOT_COMPLETED received — rescheduling enabled tasks")
                app.container.taskScheduler.rescheduleAllEnabled()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to reschedule tasks on boot: ${e.message}", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "BootReceiver"
    }
}
