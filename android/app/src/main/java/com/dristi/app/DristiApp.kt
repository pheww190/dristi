package com.dristi.app

import android.app.Application
import com.dristi.app.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DristiApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            runCatching { container.toolPermissionStore.applyPhaseCMigrationIfNeeded() }
            runCatching { container.taskScheduler.rescheduleAllEnabled() }
            runCatching { container.reminderScheduler.rescheduleAllPending() }
        }
    }
}
