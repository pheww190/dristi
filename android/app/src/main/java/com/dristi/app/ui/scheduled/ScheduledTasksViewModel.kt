package com.dristi.app.ui.scheduled

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dristi.app.data.scheduler.OfflineTaskEntity
import com.dristi.app.data.scheduler.ScheduledTaskEntity
import com.dristi.app.data.scheduler.TaskRepository
import com.dristi.app.data.scheduler.TaskRunEntity
import com.dristi.app.data.settings.ToolPermissionStore
import com.dristi.app.domain.scheduler.OfflineToolAllowlist
import com.dristi.app.domain.scheduler.ScheduleCalculator
import com.dristi.app.domain.scheduler.ScheduleSpec
import android.Manifest
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import com.dristi.app.data.notes.NoteRepository
import com.dristi.app.data.scheduler.DeviceItemEntity
import com.dristi.app.data.scheduler.DeviceItemKind
import com.dristi.app.data.scheduler.DeviceItemStatus
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolRegistry
import com.dristi.app.platform.calendar.CalendarEventItem
import com.dristi.app.platform.calendar.CalendarHelper
import com.dristi.app.platform.notes.ReminderScheduler
import com.dristi.app.platform.permissions.PermissionChecker
import com.dristi.app.platform.scheduler.TaskScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

data class OfflineToolOption(
    val tool: Tool,
    val permissionEnabled: Boolean,
)

data class ScheduledTasksUiState(
    val aiTasks: List<ScheduledTaskEntity> = emptyList(),
    val offlineTasks: List<OfflineTaskEntity> = emptyList(),
    val offlineToolOptions: List<OfflineToolOption> = emptyList(),
    val selectedTaskRuns: List<TaskRunEntity> = emptyList(),
    val hasCalendarPermission: Boolean = false,
    val upcomingEvents: List<CalendarEventItem> = emptyList(),
    val deviceItems: List<DeviceItemEntity> = emptyList(),
    val formError: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ScheduledTasksViewModel(
    private val taskRepository: TaskRepository,
    private val taskScheduler: TaskScheduler,
    private val toolRegistry: ToolRegistry,
    private val toolPermissionStore: ToolPermissionStore,
    private val calendarHelper: CalendarHelper? = null,
    private val permissionChecker: PermissionChecker? = null,
    private val noteRepository: NoteRepository? = null,
    private val reminderScheduler: ReminderScheduler? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ScheduledTasksUiState())
    val uiState: StateFlow<ScheduledTasksUiState> = _uiState.asStateFlow()

    private val selectedRunTaskId = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            taskRepository.observeScheduledTasks().collectLatest { list ->
                _uiState.update { it.copy(aiTasks = list) }
            }
        }
        viewModelScope.launch {
            taskRepository.observeOfflineTasks().collectLatest { list ->
                _uiState.update { it.copy(offlineTasks = list) }
            }
        }
        viewModelScope.launch {
            taskRepository.observeActiveDeviceItems().collectLatest { list ->
                _uiState.update { it.copy(deviceItems = list) }
            }
        }
        viewModelScope.launch {
            toolPermissionStore.enabledIds.collectLatest { enabledIds ->
                val options = toolRegistry.all()
                    .filter { OfflineToolAllowlist.isAllowed(it.name) }
                    .map { tool ->
                        OfflineToolOption(
                            tool = tool,
                            permissionEnabled = tool.permissionId in enabledIds,
                        )
                    }
                _uiState.update { it.copy(offlineToolOptions = options) }
            }
        }
        viewModelScope.launch {
            selectedRunTaskId
                .flatMapLatest { id ->
                    if (id == null) flowOf(emptyList()) else taskRepository.observeRuns(id, limit = 20)
                }
                .collectLatest { runs ->
                    _uiState.update { it.copy(selectedTaskRuns = runs) }
                }
        }
        refreshUpcomingEvents()
    }

    fun refreshUpcomingEvents() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                taskRepository.expirePastDeviceItems()
            }
        }
        val helper = calendarHelper ?: return
        val granted = permissionChecker?.isRuntimeGranted(Manifest.permission.READ_CALENDAR) == true
        if (!granted) {
            _uiState.update { it.copy(hasCalendarPermission = false, upcomingEvents = emptyList()) }
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val weekMs = 7L * 24L * 60L * 60L * 1000L
            val events = withContext(Dispatchers.IO) {
                runCatching { helper.listEvents(now, now + weekMs, limit = 10) }.getOrDefault(emptyList())
            }
            _uiState.update { it.copy(hasCalendarPermission = true, upcomingEvents = events) }
        }
    }

    fun dismissOrDeleteDeviceItem(context: Context, item: DeviceItemEntity) {
        viewModelScope.launch {
            when (item.kindEnum()) {
                DeviceItemKind.CALENDAR_EVENT -> {
                    val eventId = item.externalId?.toLongOrNull()
                    val canWrite = permissionChecker?.isRuntimeGranted(Manifest.permission.WRITE_CALENDAR) == true
                    if (eventId != null && canWrite && calendarHelper != null) {
                        val deleted = withContext(Dispatchers.IO) {
                            runCatching { calendarHelper.deleteEvent(eventId) }.getOrDefault(false)
                        }
                        if (deleted || !canWrite) {
                            taskRepository.markDeviceItemStatus(item.id, DeviceItemStatus.CANCELLED)
                        } else {
                            taskRepository.markDeviceItemStatus(item.id, DeviceItemStatus.DONE)
                        }
                        refreshUpcomingEvents()
                    } else if (eventId != null && calendarHelper != null) {
                        val startMs = item.timeMs ?: System.currentTimeMillis()
                        runCatching {
                            val intent = calendarHelper.buildOpenEventIntent(eventId, startMs, startMs + 3_600_000L)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            if (intent.resolveActivity(context.packageManager) != null) {
                                context.startActivity(intent)
                            }
                        }
                    } else {
                        taskRepository.markDeviceItemStatus(item.id, DeviceItemStatus.CANCELLED)
                    }
                }
                DeviceItemKind.REMINDER -> {
                    val noteId = item.externalId
                    if (!noteId.isNullOrBlank()) {
                        reminderScheduler?.cancel(noteId)
                        withContext(Dispatchers.IO) {
                            noteRepository?.deleteNote(noteId)
                        }
                    }
                    taskRepository.markDeviceItemStatus(item.id, DeviceItemStatus.CANCELLED)
                }
                DeviceItemKind.ALARM -> {
                    val dismissIntent = Intent(AlarmClock.ACTION_DISMISS_ALARM).apply {
                        if (item.title.isNotBlank() && !item.title.startsWith("Alarm (")) {
                            putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_LABEL)
                            putExtra(AlarmClock.EXTRA_MESSAGE, item.title)
                        }
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    launchClockIntent(context, dismissIntent, fallbackAction = AlarmClock.ACTION_SHOW_ALARMS)
                    taskRepository.markDeviceItemStatus(item.id, DeviceItemStatus.CANCELLED)
                }
                DeviceItemKind.TIMER -> {
                    val dismissIntent = Intent(AlarmClock.ACTION_DISMISS_TIMER).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    launchClockIntent(context, dismissIntent, fallbackAction = AlarmClock.ACTION_SHOW_TIMERS)
                    taskRepository.markDeviceItemStatus(item.id, DeviceItemStatus.CANCELLED)
                }
            }
        }
    }

    fun openClockForItem(context: Context, item: DeviceItemEntity) {
        val action = if (item.kindEnum() == DeviceItemKind.TIMER) {
            AlarmClock.ACTION_SHOW_TIMERS
        } else {
            AlarmClock.ACTION_SHOW_ALARMS
        }
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching {
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
            }
        }
    }

    private fun launchClockIntent(context: Context, primary: Intent, fallbackAction: String) {
        val launchedPrimary = runCatching {
            if (primary.resolveActivity(context.packageManager) != null) {
                context.startActivity(primary)
                true
            } else {
                false
            }
        }.getOrDefault(false)
        if (!launchedPrimary) {
            val fallback = Intent(fallbackAction).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching {
                if (fallback.resolveActivity(context.packageManager) != null) {
                    context.startActivity(fallback)
                }
            }
        }
    }

    fun buildOpenEventIntent(event: CalendarEventItem): Intent? =
        calendarHelper?.buildOpenEventIntent(event.id, event.startMs, event.endMs)

    fun selectTaskForDetail(taskId: String?) {
        selectedRunTaskId.value = taskId
    }

    fun clearFormError() {
        _uiState.update { it.copy(formError = null) }
    }

    fun saveAiTask(
        id: String? = null,
        title: String,
        instruction: String,
        schedule: ScheduleSpec,
        enabled: Boolean,
        onSaved: () -> Unit,
    ) {
        if (title.isBlank()) {
            _uiState.update { it.copy(formError = "Enter a task title") }
            return
        }
        if (instruction.isBlank()) {
            _uiState.update { it.copy(formError = "Enter an instruction") }
            return
        }
        val scheduleErr = ScheduleCalculator.validate(schedule)
        if (scheduleErr != null) {
            _uiState.update { it.copy(formError = scheduleErr) }
            return
        }
        viewModelScope.launch {
            val saved = taskRepository.saveScheduledTask(
                id = id,
                title = title,
                instruction = instruction,
                schedule = schedule,
                enabled = enabled,
            )
            taskScheduler.scheduleAiTask(saved)
            _uiState.update { it.copy(formError = null) }
            onSaved()
        }
    }

    fun toggleAiTask(task: ScheduledTaskEntity, enabled: Boolean) {
        viewModelScope.launch {
            val updated = taskRepository.setScheduledTaskEnabled(task.id, enabled) ?: return@launch
            taskScheduler.scheduleAiTask(updated)
        }
    }

    fun runAiTaskNow(taskId: String) {
        taskScheduler.runAiTaskNow(taskId)
    }

    fun deleteAiTask(taskId: String) {
        viewModelScope.launch {
            taskScheduler.cancelAiTask(taskId)
            taskRepository.deleteScheduledTask(taskId)
        }
    }

    fun saveOfflineTask(
        id: String? = null,
        title: String,
        toolName: String,
        argsJson: String,
        schedule: ScheduleSpec,
        enabled: Boolean,
        onSaved: () -> Unit,
    ) {
        if (title.isBlank()) {
            _uiState.update { it.copy(formError = "Enter a task title") }
            return
        }
        if (!OfflineToolAllowlist.isAllowed(toolName)) {
            _uiState.update { it.copy(formError = "Selected tool is not offline-capable") }
            return
        }
        val tool = toolRegistry.find(toolName)
        if (tool == null) {
            _uiState.update { it.copy(formError = "Unknown tool: $toolName") }
            return
        }
        val parsedArgs: JsonObject = runCatching {
            Json.parseToJsonElement(argsJson.ifBlank { "{}" }).jsonObject
        }.getOrElse {
            _uiState.update { it.copy(formError = "Arguments must be valid JSON") }
            return
        }
        val argErr = toolRegistry.validateArguments(tool, parsedArgs)
        if (argErr != null) {
            _uiState.update { it.copy(formError = argErr.detail) }
            return
        }
        val scheduleErr = ScheduleCalculator.validate(schedule)
        if (scheduleErr != null) {
            _uiState.update { it.copy(formError = scheduleErr) }
            return
        }
        viewModelScope.launch {
            val saved = taskRepository.saveOfflineTask(
                id = id,
                title = title,
                toolName = toolName,
                argsJson = parsedArgs.toString(),
                schedule = schedule,
                enabled = enabled,
            )
            taskScheduler.scheduleOfflineTask(saved)
            _uiState.update { it.copy(formError = null) }
            onSaved()
        }
    }

    fun toggleOfflineTask(task: OfflineTaskEntity, enabled: Boolean) {
        viewModelScope.launch {
            val updated = taskRepository.setOfflineTaskEnabled(task.id, enabled) ?: return@launch
            taskScheduler.scheduleOfflineTask(updated)
        }
    }

    fun runOfflineTaskNow(taskId: String) {
        taskScheduler.runOfflineTaskNow(taskId)
    }

    fun deleteOfflineTask(taskId: String) {
        viewModelScope.launch {
            taskScheduler.cancelOfflineTask(taskId)
            taskRepository.deleteOfflineTask(taskId)
        }
    }

    class Factory(
        private val taskRepository: TaskRepository,
        private val taskScheduler: TaskScheduler,
        private val toolRegistry: ToolRegistry,
        private val toolPermissionStore: ToolPermissionStore,
        private val calendarHelper: CalendarHelper? = null,
        private val permissionChecker: PermissionChecker? = null,
        private val noteRepository: NoteRepository? = null,
        private val reminderScheduler: ReminderScheduler? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ScheduledTasksViewModel(
                taskRepository = taskRepository,
                taskScheduler = taskScheduler,
                toolRegistry = toolRegistry,
                toolPermissionStore = toolPermissionStore,
                calendarHelper = calendarHelper,
                permissionChecker = permissionChecker,
                noteRepository = noteRepository,
                reminderScheduler = reminderScheduler,
            ) as T
    }
}
