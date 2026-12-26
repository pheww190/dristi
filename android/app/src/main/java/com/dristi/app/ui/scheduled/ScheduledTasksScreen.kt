package com.dristi.app.ui.scheduled

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import com.dristi.app.R
import com.dristi.app.data.chat.ToolTraceJson
import com.dristi.app.data.scheduler.DeviceItemEntity
import com.dristi.app.data.scheduler.DeviceItemKind
import com.dristi.app.data.scheduler.OfflineTaskEntity
import com.dristi.app.data.scheduler.ScheduledTaskEntity
import com.dristi.app.data.scheduler.TaskRunEntity
import com.dristi.app.domain.scheduler.ScheduleCalculator
import com.dristi.app.domain.scheduler.ScheduleKind
import com.dristi.app.domain.scheduler.ScheduleSpec
import com.dristi.app.domain.scheduler.TaskStatus
import com.dristi.app.domain.scheduler.TaskType
import com.dristi.app.domain.tools.Tool
import com.dristi.app.platform.calendar.CalendarEventItem
import com.dristi.app.ui.components.ConfirmDialog
import com.dristi.app.ui.components.ToolTraceDropdown
import com.dristi.app.ui.theme.DristiRadii
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

@Composable
fun ScheduledTasksScreen(
    uiState: ScheduledTasksUiState,
    initialOpenTaskId: String? = null,
    initialOpenTaskType: TaskType? = null,
    onSelectTaskForDetail: (String?) -> Unit,
    onSaveAiTask: (id: String?, title: String, instruction: String, schedule: ScheduleSpec, enabled: Boolean, onSaved: () -> Unit) -> Unit,
    onToggleAiTask: (ScheduledTaskEntity, Boolean) -> Unit,
    onRunAiTaskNow: (String) -> Unit,
    onDeleteAiTask: (String) -> Unit,
    onSaveOfflineTask: (id: String?, title: String, toolName: String, argsJson: String, schedule: ScheduleSpec, enabled: Boolean, onSaved: () -> Unit) -> Unit,
    onToggleOfflineTask: (OfflineTaskEntity, Boolean) -> Unit,
    onRunOfflineTaskNow: (String) -> Unit,
    onDeleteOfflineTask: (String) -> Unit,
    onRefreshUpcoming: () -> Unit = {},
    onDismissDeviceItem: (DeviceItemEntity) -> Unit = {},
    onOpenClockForItem: (DeviceItemEntity) -> Unit = {},
    onOpenCalendarEvent: (CalendarEventItem) -> Unit = {},
    onClearFormError: () -> Unit,
    onBackClick: () -> Unit,
) {
    val calendarPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { onRefreshUpcoming() }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshUpcoming()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var selectedTab by remember { mutableIntStateOf(if (initialOpenTaskType == TaskType.OFFLINE) 1 else 0) }
    var editingAiTask by remember { mutableStateOf<ScheduledTaskEntity?>(null) }
    var showAiForm by remember { mutableStateOf(false) }
    var editingOfflineTask by remember { mutableStateOf<OfflineTaskEntity?>(null) }
    var showOfflineForm by remember { mutableStateOf(false) }
    var detailAiTask by remember { mutableStateOf<ScheduledTaskEntity?>(null) }
    var detailOfflineTask by remember { mutableStateOf<OfflineTaskEntity?>(null) }
    var deleteConfirmAi by remember { mutableStateOf<ScheduledTaskEntity?>(null) }
    var deleteConfirmOffline by remember { mutableStateOf<OfflineTaskEntity?>(null) }

    // Support deep link from scheduled task notification.
    LaunchedEffect(initialOpenTaskId, initialOpenTaskType, uiState.aiTasks, uiState.offlineTasks) {
        val targetId = initialOpenTaskId ?: return@LaunchedEffect
        if (detailAiTask?.id == targetId || detailOfflineTask?.id == targetId) return@LaunchedEffect
        when (initialOpenTaskType) {
            TaskType.OFFLINE -> uiState.offlineTasks.firstOrNull { it.id == targetId }?.let {
                selectedTab = 1
                detailOfflineTask = it
                onSelectTaskForDetail(it.id)
            }
            else -> uiState.aiTasks.firstOrNull { it.id == targetId }?.let {
                selectedTab = 0
                detailAiTask = it
                onSelectTaskForDetail(it.id)
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(modifier = Modifier.statusBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBackClick, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.scheduled_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                SecondaryTabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text(stringResource(R.string.scheduled_tab_ai)) },
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text(stringResource(R.string.scheduled_tab_offline)) },
                    )
                }
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    onClearFormError()
                    if (selectedTab == 0) {
                        editingAiTask = null
                        showAiForm = true
                    } else {
                        editingOfflineTask = null
                        showOfflineForm = true
                    }
                },
                modifier = Modifier.navigationBarsPadding(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = stringResource(R.string.scheduled_new_task),
                )
            }
        },
    ) { innerPadding ->
        if (selectedTab == 0) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "upcoming_calendar") {
                    UpcomingCalendarSection(
                        hasPermission = uiState.hasCalendarPermission,
                        events = uiState.upcomingEvents,
                        onRequestPermission = {
                            calendarPermLauncher.launch(Manifest.permission.READ_CALENDAR)
                        },
                        onEventClick = onOpenCalendarEvent,
                    )
                }
                item(key = "on_this_device") {
                    OnThisDeviceSection(
                        items = uiState.deviceItems,
                        onDismissOrDelete = onDismissDeviceItem,
                        onOpenClock = onOpenClockForItem,
                    )
                }
                if (uiState.aiTasks.isEmpty()) {
                    item(key = "empty_ai_tasks") {
                        EmptyTasksPlaceholder(
                            title = stringResource(R.string.scheduled_empty_title),
                            subtitle = stringResource(R.string.scheduled_empty_subtitle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 48.dp),
                        )
                    }
                } else {
                    items(uiState.aiTasks, key = { it.id }) { task ->
                        TaskRowCard(
                            title = task.title,
                            subtitle = ScheduleCalculator.formatSummary(task.scheduleSpec()),
                            nextRunText = if (task.enabled) {
                                "Next: ${ScheduleCalculator.formatNextRun(task.nextRunAt)}"
                            } else {
                                "Paused"
                            },
                            badge = if (task.createdBy == "AI") "AI" else null,
                            status = task.statusEnum(),
                            enabled = task.enabled,
                            onToggle = { onToggleAiTask(task, it) },
                            onClick = {
                                detailAiTask = task
                                onSelectTaskForDetail(task.id)
                            },
                            onRunNow = { onRunAiTaskNow(task.id) },
                            onEdit = {
                                onClearFormError()
                                editingAiTask = task
                                showAiForm = true
                            },
                            onDelete = { deleteConfirmAi = task },
                        )
                    }
                }
            }
        } else {
            if (uiState.offlineTasks.isEmpty()) {
                EmptyTasksPlaceholder(
                    title = stringResource(R.string.scheduled_offline_empty_title),
                    subtitle = stringResource(R.string.scheduled_offline_empty_subtitle),
                    modifier = Modifier.padding(innerPadding),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(uiState.offlineTasks, key = { it.id }) { task ->
                        TaskRowCard(
                            title = task.title,
                            subtitle = "${task.toolName} · ${ScheduleCalculator.formatSummary(task.scheduleSpec())}",
                            nextRunText = if (task.enabled) {
                                "Next: ${ScheduleCalculator.formatNextRun(task.nextRunAt)}"
                            } else {
                                "Paused"
                            },
                            badge = stringResource(R.string.scheduled_offline_badge),
                            status = task.statusEnum(),
                            enabled = task.enabled,
                            onToggle = { onToggleOfflineTask(task, it) },
                            onClick = {
                                detailOfflineTask = task
                                onSelectTaskForDetail(task.id)
                            },
                            onRunNow = { onRunOfflineTaskNow(task.id) },
                            onEdit = {
                                onClearFormError()
                                editingOfflineTask = task
                                showOfflineForm = true
                            },
                            onDelete = { deleteConfirmOffline = task },
                        )
                    }
                }
            }
        }
    }

    if (showAiForm) {
        AiTaskFormDialog(
            initial = editingAiTask,
            errorMessage = uiState.formError,
            onDismiss = {
                showAiForm = false
                onClearFormError()
            },
            onSave = { title, instruction, schedule, enabled ->
                onSaveAiTask(editingAiTask?.id, title, instruction, schedule, enabled) {
                    showAiForm = false
                }
            },
        )
    }

    if (showOfflineForm) {
        OfflineTaskFormDialog(
            initial = editingOfflineTask,
            toolOptions = uiState.offlineToolOptions,
            errorMessage = uiState.formError,
            onDismiss = {
                showOfflineForm = false
                onClearFormError()
            },
            onSave = { title, toolName, argsJson, schedule, enabled ->
                onSaveOfflineTask(editingOfflineTask?.id, title, toolName, argsJson, schedule, enabled) {
                    showOfflineForm = false
                }
            },
        )
    }

    detailAiTask?.let { task ->
        val fresh = uiState.aiTasks.firstOrNull { it.id == task.id } ?: task
        TaskDetailDialog(
            title = fresh.title,
            badge = "AI",
            scheduleSummary = ScheduleCalculator.formatSummary(fresh.scheduleSpec()),
            primaryLabel = "Instruction",
            primaryText = fresh.instruction,
            status = fresh.statusEnum(),
            lastResult = fresh.lastResult,
            lastError = fresh.lastError,
            lastReasoning = fresh.lastReasoning,
            lastToolTraceJson = fresh.lastToolTraceJson,
            runs = uiState.selectedTaskRuns,
            onRunNow = { onRunAiTaskNow(fresh.id) },
            onDismiss = {
                detailAiTask = null
                onSelectTaskForDetail(null)
            },
        )
    }

    detailOfflineTask?.let { task ->
        val fresh = uiState.offlineTasks.firstOrNull { it.id == task.id } ?: task
        TaskDetailDialog(
            title = fresh.title,
            badge = stringResource(R.string.scheduled_offline_badge),
            scheduleSummary = ScheduleCalculator.formatSummary(fresh.scheduleSpec()),
            primaryLabel = "Action",
            primaryText = "${fresh.toolName}(${fresh.argsJson})",
            status = fresh.statusEnum(),
            lastResult = fresh.lastResult,
            lastError = fresh.lastError,
            runs = uiState.selectedTaskRuns,
            onRunNow = { onRunOfflineTaskNow(fresh.id) },
            onDismiss = {
                detailOfflineTask = null
                onSelectTaskForDetail(null)
            },
        )
    }

    deleteConfirmAi?.let { target ->
        ConfirmDialog(
            title = "Delete task?",
            message = "Delete \"${target.title}\" and stop all future runs?",
            confirmLabel = stringResource(R.string.action_delete),
            dismissLabel = stringResource(R.string.action_cancel),
            destructive = true,
            onConfirm = {
                onDeleteAiTask(target.id)
                deleteConfirmAi = null
            },
            onDismiss = { deleteConfirmAi = null },
        )
    }

    deleteConfirmOffline?.let { target ->
        ConfirmDialog(
            title = "Delete offline task?",
            message = "Delete \"${target.title}\" and stop all future runs?",
            confirmLabel = stringResource(R.string.action_delete),
            dismissLabel = stringResource(R.string.action_cancel),
            destructive = true,
            onConfirm = {
                onDeleteOfflineTask(target.id)
                deleteConfirmOffline = null
            },
            onDismiss = { deleteConfirmOffline = null },
        )
    }
}

@Composable
private fun EmptyTasksPlaceholder(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_schedule),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun TaskRowCard(
    title: String,
    subtitle: String,
    nextRunText: String,
    badge: String?,
    status: TaskStatus,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
    onRunNow: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val statusColor = when (status) {
        TaskStatus.SUCCESS -> MaterialTheme.colorScheme.primary
        TaskStatus.FAILED -> MaterialTheme.colorScheme.error
        TaskStatus.RUNNING -> MaterialTheme.colorScheme.tertiary
        TaskStatus.PENDING -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(DristiRadii.Card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DristiRadii.Card))
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(statusColor),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (badge != null) {
                        Surface(
                            shape = RoundedCornerShape(DristiRadii.Pill),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = nextRunText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                )
            }
            Switch(checked = enabled, onCheckedChange = onToggle)
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = stringResource(R.string.cd_more_options),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.scheduled_action_run_now)) },
                        onClick = { menuExpanded = false; onRunNow() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.scheduled_action_edit)) },
                        onClick = { menuExpanded = false; onEdit() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_delete)) },
                        onClick = { menuExpanded = false; onDelete() },
                    )
                }
            }
        }
    }
}

@Composable
private fun AiTaskFormDialog(
    initial: ScheduledTaskEntity?,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onSave: (title: String, instruction: String, schedule: ScheduleSpec, enabled: Boolean) -> Unit,
) {
    var title by remember(initial?.id) { mutableStateOf(initial?.title.orEmpty()) }
    var instruction by remember(initial?.id) { mutableStateOf(initial?.instruction.orEmpty()) }
    var enabled by remember(initial?.id) { mutableStateOf(initial?.enabled ?: true) }
    val initSpec = initial?.scheduleSpec() ?: ScheduleSpec(ScheduleKind.DAILY, timeOfDayMinutes = 7 * 60)
    var kind by remember(initial?.id) { mutableStateOf(initSpec.kind) }
    var hourText by remember(initial?.id) {
        val min = initSpec.timeOfDayMinutes ?: (7 * 60)
        mutableStateOf((min / 60).toString().padStart(2, '0'))
    }
    var minuteText by remember(initial?.id) {
        val min = initSpec.timeOfDayMinutes ?: (7 * 60)
        mutableStateOf((min % 60).toString().padStart(2, '0'))
    }
    var dayOfWeek by remember(initial?.id) { mutableIntStateOf(initSpec.dayOfWeek ?: 1) }
    var intervalText by remember(initial?.id) { mutableStateOf((initSpec.intervalMinutes ?: 60).toString()) }
    var onceOffsetMinText by remember(initial?.id) { mutableStateOf("60") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New AI task" else "Edit AI task") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = instruction,
                    onValueChange = { instruction = it },
                    label = { Text("Instruction") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                SchedulePickerSection(
                    kind = kind,
                    onKindChange = { kind = it },
                    hourText = hourText,
                    onHourChange = { hourText = it.filter(Char::isDigit).take(2) },
                    minuteText = minuteText,
                    onMinuteChange = { minuteText = it.filter(Char::isDigit).take(2) },
                    dayOfWeek = dayOfWeek,
                    onDayOfWeekChange = { dayOfWeek = it },
                    intervalText = intervalText,
                    onIntervalChange = { intervalText = it.filter(Char::isDigit).take(5) },
                    onceOffsetMinText = onceOffsetMinText,
                    onOnceOffsetMinChange = { onceOffsetMinText = it.filter(Char::isDigit).take(5) },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Enabled", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                if (errorMessage != null) {
                    Text(errorMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val spec = buildScheduleSpec(kind, hourText, minuteText, dayOfWeek, intervalText, onceOffsetMinText)
                    onSave(title, instruction, spec, enabled)
                },
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun OfflineTaskFormDialog(
    initial: OfflineTaskEntity?,
    toolOptions: List<OfflineToolOption>,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onSave: (title: String, toolName: String, argsJson: String, schedule: ScheduleSpec, enabled: Boolean) -> Unit,
) {
    var title by remember(initial?.id) { mutableStateOf(initial?.title.orEmpty()) }
    var selectedToolName by remember(initial?.id) {
        mutableStateOf(initial?.toolName ?: toolOptions.firstOrNull()?.tool?.name.orEmpty())
    }
    var enabled by remember(initial?.id) { mutableStateOf(initial?.enabled ?: true) }
    var toolPickerExpanded by remember { mutableStateOf(false) }

    val selectedToolOption = toolOptions.firstOrNull { it.tool.name == selectedToolName }
    val selectedTool = selectedToolOption?.tool

    val initialArgsMap = remember(initial?.id, initial?.argsJson) {
        runCatching {
            Json.parseToJsonElement(initial?.argsJson.orEmpty().ifBlank { "{}" }).jsonObject
        }.getOrElse { JsonObject(emptyMap()) }
    }
    val argDrafts = remember(selectedToolName, initial?.id) {
        mutableStateMapOf<String, String>().apply {
            if (initial?.toolName == selectedToolName) {
                initialArgsMap.forEach { (k, v) ->
                    if (v is JsonPrimitive) put(k, v.content)
                }
            }
        }
    }

    val initSpec = initial?.scheduleSpec() ?: ScheduleSpec(ScheduleKind.DAILY, timeOfDayMinutes = 22 * 60 + 30)
    var kind by remember(initial?.id) { mutableStateOf(initSpec.kind) }
    var hourText by remember(initial?.id) {
        val min = initSpec.timeOfDayMinutes ?: (22 * 60 + 30)
        mutableStateOf((min / 60).toString().padStart(2, '0'))
    }
    var minuteText by remember(initial?.id) {
        val min = initSpec.timeOfDayMinutes ?: (22 * 60 + 30)
        mutableStateOf((min % 60).toString().padStart(2, '0'))
    }
    var dayOfWeek by remember(initial?.id) { mutableIntStateOf(initSpec.dayOfWeek ?: 1) }
    var intervalText by remember(initial?.id) { mutableStateOf((initSpec.intervalMinutes ?: 60).toString()) }
    var onceOffsetMinText by remember(initial?.id) { mutableStateOf("60") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New offline task" else "Edit offline task") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Box {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { toolPickerExpanded = true },
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = selectedToolName.ifBlank { "Pick a tool" },
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            )
                            selectedToolOption?.let { opt ->
                                Text(
                                    text = "${opt.tool.description}\nPermission: ${if (opt.permissionEnabled) "ON" else "OFF (enable in Permissions)"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (opt.permissionEnabled) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    },
                                )
                            }
                        }
                    }
                    DropdownMenu(
                        expanded = toolPickerExpanded,
                        onDismissRequest = { toolPickerExpanded = false },
                    ) {
                        toolOptions.forEach { opt ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text("${opt.tool.name} (${if (opt.permissionEnabled) "ON" else "OFF"})")
                                        Text(
                                            text = opt.tool.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                },
                                onClick = {
                                    selectedToolName = opt.tool.name
                                    toolPickerExpanded = false
                                },
                            )
                        }
                    }
                }

                // Auto-generated parameter form from the tool's JSON Schema.
                selectedTool?.let { tool ->
                    SchemaParameterFields(tool = tool, drafts = argDrafts)
                }

                SchedulePickerSection(
                    kind = kind,
                    onKindChange = { kind = it },
                    hourText = hourText,
                    onHourChange = { hourText = it.filter(Char::isDigit).take(2) },
                    minuteText = minuteText,
                    onMinuteChange = { minuteText = it.filter(Char::isDigit).take(2) },
                    dayOfWeek = dayOfWeek,
                    onDayOfWeekChange = { dayOfWeek = it },
                    intervalText = intervalText,
                    onIntervalChange = { intervalText = it.filter(Char::isDigit).take(5) },
                    onceOffsetMinText = onceOffsetMinText,
                    onOnceOffsetMinChange = { onceOffsetMinText = it.filter(Char::isDigit).take(5) },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Enabled", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }

                if (errorMessage != null) {
                    Text(errorMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val argsJson = selectedTool?.let { encodeSchemaArgs(it, argDrafts).toString() } ?: "{}"
                    val spec = buildScheduleSpec(kind, hourText, minuteText, dayOfWeek, intervalText, onceOffsetMinText)
                    onSave(title, selectedToolName, argsJson, spec, enabled)
                },
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun SchemaParameterFields(
    tool: Tool,
    drafts: MutableMap<String, String>,
) {
    val properties = tool.params["properties"] as? JsonObject ?: return
    val required = (tool.params["required"] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        .orEmpty()
        .toSet()

    if (properties.isEmpty()) return

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Parameters",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        properties.forEach { (key, schemaElement) ->
            val schema = schemaElement as? JsonObject ?: return@forEach
            val type = (schema["type"] as? JsonPrimitive)?.contentOrNull ?: "string"
            val desc = (schema["description"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val label = if (key in required) "$key *" else key
            val enumValues = (schema["enum"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                .orEmpty()
            val currentValue = drafts[key].orEmpty()

            when {
                type == "boolean" -> {
                    val checked = currentValue.toBooleanStrictOrNull() ?: false
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                            if (desc.isNotBlank()) {
                                Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Switch(
                            checked = checked,
                            onCheckedChange = { drafts[key] = it.toString() },
                        )
                    }
                }
                enumValues.isNotEmpty() -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(label, style = MaterialTheme.typography.bodySmall)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            enumValues.forEach { option ->
                                FilterChip(
                                    selected = currentValue == option,
                                    onClick = { drafts[key] = option },
                                    label = { Text(option) },
                                )
                            }
                        }
                    }
                }
                else -> {
                    OutlinedTextField(
                        value = currentValue,
                        onValueChange = { drafts[key] = it },
                        label = { Text(label) },
                        supportingText = if (desc.isNotBlank()) { { Text(desc) } } else null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (type == "integer") KeyboardType.Number else KeyboardType.Text,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

private fun encodeSchemaArgs(tool: Tool, drafts: Map<String, String>): JsonObject {
    val properties = tool.params["properties"] as? JsonObject ?: JsonObject(emptyMap())
    return buildJsonObject {
        for ((key, schemaElement) in properties) {
            val schema = schemaElement as? JsonObject ?: continue
            val type = (schema["type"] as? JsonPrimitive)?.contentOrNull ?: "string"
            val raw = drafts[key]?.trim().orEmpty()
            when (type) {
                "boolean" -> put(key, raw.toBooleanStrictOrNull() ?: false)
                "integer" -> raw.toIntOrNull()?.let { put(key, it) }
                else -> if (raw.isNotEmpty()) put(key, raw)
            }
        }
    }
}

@Composable
private fun SchedulePickerSection(
    kind: ScheduleKind,
    onKindChange: (ScheduleKind) -> Unit,
    hourText: String,
    onHourChange: (String) -> Unit,
    minuteText: String,
    onMinuteChange: (String) -> Unit,
    dayOfWeek: Int,
    onDayOfWeekChange: (Int) -> Unit,
    intervalText: String,
    onIntervalChange: (String) -> Unit,
    onceOffsetMinText: String,
    onOnceOffsetMinChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Schedule", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ScheduleKind.entries.forEach { option ->
                FilterChip(
                    selected = kind == option,
                    onClick = { onKindChange(option) },
                    label = { Text(option.name.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() }) },
                )
            }
        }
        when (kind) {
            ScheduleKind.ONCE -> {
                OutlinedTextField(
                    value = onceOffsetMinText,
                    onValueChange = onOnceOffsetMinChange,
                    label = { Text("Run after (minutes from now)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            ScheduleKind.DAILY -> {
                TimeRow(hourText, onHourChange, minuteText, onMinuteChange)
            }
            ScheduleKind.WEEKLY -> {
                val days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    days.forEachIndexed { idx, label ->
                        FilterChip(
                            selected = dayOfWeek == idx + 1,
                            onClick = { onDayOfWeekChange(idx + 1) },
                            label = { Text(label) },
                        )
                    }
                }
                TimeRow(hourText, onHourChange, minuteText, onMinuteChange)
            }
            ScheduleKind.INTERVAL -> {
                OutlinedTextField(
                    value = intervalText,
                    onValueChange = onIntervalChange,
                    label = { Text("Every N minutes (min 15)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun TimeRow(
    hourText: String,
    onHourChange: (String) -> Unit,
    minuteText: String,
    onMinuteChange: (String) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = hourText,
            onValueChange = onHourChange,
            label = { Text("Hour (00–23)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = minuteText,
            onValueChange = onMinuteChange,
            label = { Text("Minute (00–59)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
        )
    }
}

private fun buildScheduleSpec(
    kind: ScheduleKind,
    hourText: String,
    minuteText: String,
    dayOfWeek: Int,
    intervalText: String,
    onceOffsetMinText: String,
): ScheduleSpec {
    val hour = (hourText.toIntOrNull() ?: 7).coerceIn(0, 23)
    val minute = (minuteText.toIntOrNull() ?: 0).coerceIn(0, 59)
    val timeOfDayMinutes = hour * 60 + minute
    return when (kind) {
        ScheduleKind.ONCE -> {
            val offsetMin = (onceOffsetMinText.toLongOrNull() ?: 60L).coerceAtLeast(1L)
            ScheduleSpec(kind = kind, triggerAt = System.currentTimeMillis() + offsetMin * 60_000L)
        }
        ScheduleKind.DAILY -> ScheduleSpec(kind = kind, timeOfDayMinutes = timeOfDayMinutes)
        ScheduleKind.WEEKLY -> ScheduleSpec(kind = kind, dayOfWeek = dayOfWeek, timeOfDayMinutes = timeOfDayMinutes)
        ScheduleKind.INTERVAL -> ScheduleSpec(kind = kind, intervalMinutes = intervalText.toIntOrNull() ?: 60)
    }
}

@Composable
private fun UpcomingCalendarSection(
    hasPermission: Boolean,
    events: List<CalendarEventItem>,
    onRequestPermission: () -> Unit,
    onEventClick: (CalendarEventItem) -> Unit,
) {
    val fmt = remember { DateTimeFormatter.ofPattern("EEE, MMM d · HH:mm", Locale.US) }
    val dayFmt = remember { DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US) }

    Surface(
        shape = RoundedCornerShape(DristiRadii.Card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.calendar_upcoming_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            when {
                !hasPermission -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.calendar_permission_prompt),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        TextButton(onClick = onRequestPermission) {
                            Text("Allow")
                        }
                    }
                }
                events.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.calendar_upcoming_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    events.take(5).forEach { event ->
                        val startDt = LocalDateTime.ofInstant(
                            Instant.ofEpochMilli(event.startMs),
                            ZoneId.systemDefault(),
                        )
                        val timeText = if (event.allDay) {
                            "${startDt.format(dayFmt)} · All day"
                        } else {
                            startDt.format(fmt)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onEventClick(event) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = event.title.ifBlank { "(Untitled event)" },
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (event.location.isNotBlank()) "$timeText · ${event.location}" else timeText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnThisDeviceSection(
    items: List<DeviceItemEntity>,
    onDismissOrDelete: (DeviceItemEntity) -> Unit,
    onOpenClock: (DeviceItemEntity) -> Unit,
) {
    val fmt = remember { DateTimeFormatter.ofPattern("EEE, MMM d · HH:mm", Locale.US) }

    Surface(
        shape = RoundedCornerShape(DristiRadii.Card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.device_items_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            if (items.isEmpty()) {
                Text(
                    text = stringResource(R.string.device_items_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                items.forEach { item ->
                    val kind = item.kindEnum()
                    val kindLabel = when (kind) {
                        DeviceItemKind.ALARM -> stringResource(R.string.device_item_kind_alarm)
                        DeviceItemKind.TIMER -> stringResource(R.string.device_item_kind_timer)
                        DeviceItemKind.CALENDAR_EVENT -> stringResource(R.string.device_item_kind_calendar)
                        DeviceItemKind.REMINDER -> stringResource(R.string.device_item_kind_reminder)
                    }
                    val timeLabel = item.timeMs?.let { ms ->
                        LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).format(fmt)
                    }
                    val isClockItem = kind == DeviceItemKind.ALARM || kind == DeviceItemKind.TIMER
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (timeLabel != null) "$kindLabel · $timeLabel" else kindLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (isClockItem) {
                            TextButton(onClick = { onOpenClock(item) }) {
                                Text(stringResource(R.string.device_item_action_open_clock))
                            }
                        }
                        TextButton(onClick = { onDismissOrDelete(item) }) {
                            Text(
                                text = stringResource(
                                    if (isClockItem) R.string.device_item_action_dismiss
                                    else R.string.device_item_action_delete,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskDetailDialog(
    title: String,
    badge: String,
    scheduleSummary: String,
    primaryLabel: String,
    primaryText: String,
    status: TaskStatus,
    lastResult: String?,
    lastError: String?,
    lastReasoning: String? = null,
    lastToolTraceJson: String? = null,
    runs: List<TaskRunEntity>,
    onRunNow: () -> Unit,
    onDismiss: () -> Unit,
) {
    val fmt = remember { DateTimeFormatter.ofPattern("MMM d · HH:mm:ss", Locale.US) }
    val traceRecords = remember(lastToolTraceJson) { ToolTraceJson.decode(lastToolTraceJson) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$title · $badge") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("$scheduleSummary · Status: ${status.name}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(primaryLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(primaryText, style = MaterialTheme.typography.bodyMedium)
                if (!lastReasoning.isNullOrBlank() || traceRecords.isNotEmpty()) {
                    ToolTraceDropdown(
                        reasoning = lastReasoning,
                        toolCalls = traceRecords,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (!lastResult.isNullOrBlank()) {
                    HorizontalDivider()
                    Text("Last result", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(lastResult, style = MaterialTheme.typography.bodyMedium)
                }
                if (!lastError.isNullOrBlank()) {
                    HorizontalDivider()
                    Text("Last error", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    Text(lastError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (runs.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Recent runs", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    runs.take(10).forEach { run ->
                        val ts = LocalDateTime.ofInstant(Instant.ofEpochMilli(run.startedAt), ZoneId.systemDefault()).format(fmt)
                        Text(
                            text = "• $ts — ${run.status}" + (run.error?.let { ": $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (run.status == TaskStatus.FAILED.name) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onRunNow) {
                Text(stringResource(R.string.scheduled_action_run_now))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        },
    )
}
