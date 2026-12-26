package com.dristi.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.dristi.app.domain.scheduler.TaskType
import com.dristi.app.platform.notes.ReminderReceiver
import com.dristi.app.platform.scheduler.TaskExecutionWorker
import com.dristi.app.ui.nav.DristiNavHost
import com.dristi.app.ui.theme.DristiTheme
import com.dristi.app.ui.theme.ThemeMode

class MainActivity : ComponentActivity() {
    private var deepLinkTask by mutableStateOf<Pair<String, TaskType>?>(null)
    private var deepLinkNoteId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        deepLinkTask = parseTaskDeepLink(intent)
        deepLinkNoteId = parseNoteDeepLink(intent)
        setContent {
            var themeMode by rememberSaveable { mutableStateOf(ThemeMode.DARK) }
            DristiTheme(themeMode = themeMode) {
                DristiNavHost(
                    themeMode = themeMode,
                    onCycleTheme = { themeMode = themeMode.next() },
                    deepLinkTaskId = deepLinkTask?.first,
                    deepLinkTaskType = deepLinkTask?.second,
                    onConsumeDeepLink = { deepLinkTask = null },
                    deepLinkNoteId = deepLinkNoteId,
                    onConsumeNoteDeepLink = { deepLinkNoteId = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseTaskDeepLink(intent)?.let { deepLinkTask = it }
        parseNoteDeepLink(intent)?.let { deepLinkNoteId = it }
    }

    private fun parseTaskDeepLink(intent: Intent?): Pair<String, TaskType>? {
        val id = intent?.getStringExtra(TaskExecutionWorker.EXTRA_TASK_ID)?.takeIf { it.isNotBlank() }
            ?: return null
        val type = intent.getStringExtra(TaskExecutionWorker.EXTRA_TASK_TYPE)
            ?.let { raw -> runCatching { TaskType.valueOf(raw) }.getOrNull() }
            ?: TaskType.AI
        return id to type
    }

    private fun parseNoteDeepLink(intent: Intent?): String? =
        intent?.getStringExtra(ReminderReceiver.EXTRA_OPEN_NOTE_ID)?.takeIf { it.isNotBlank() }
}
