package com.dristi.app.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dristi.app.data.notes.NoteEntity
import com.dristi.app.data.notes.NoteRepository
import com.dristi.app.data.notes.ReminderRepeat
import com.dristi.app.data.scheduler.DeviceItemKind
import com.dristi.app.data.scheduler.DeviceItemStatus
import com.dristi.app.data.scheduler.TaskRepository
import com.dristi.app.platform.notes.ReminderScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NotesUiState(
    val notes: List<NoteEntity> = emptyList(),
    val formError: String? = null,
)

class NotesViewModel(
    private val noteRepository: NoteRepository,
    private val reminderScheduler: ReminderScheduler,
    private val taskRepository: TaskRepository? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(NotesUiState())
    val uiState: StateFlow<NotesUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            noteRepository.observeAll().collectLatest { list ->
                _uiState.update { it.copy(notes = list) }
            }
        }
    }

    fun clearFormError() {
        _uiState.update { it.copy(formError = null) }
    }

    fun saveNote(
        id: String?,
        title: String,
        body: String,
        remindAt: Long?,
        repeat: ReminderRepeat,
        onSaved: () -> Unit,
    ) {
        val trimmedTitle = title.trim()
        if (trimmedTitle.isEmpty()) {
            _uiState.update { it.copy(formError = "Enter a note title") }
            return
        }
        viewModelScope.launch {
            if (id == null) {
                val created = noteRepository.createNote(
                    title = trimmedTitle,
                    body = body,
                    remindAt = remindAt,
                    repeat = repeat,
                )
                if (created.remindAt != null && created.remindAt > 0L) {
                    reminderScheduler.schedule(created)
                    taskRepository?.recordDeviceItem(
                        kind = DeviceItemKind.REMINDER,
                        title = created.title,
                        timeMs = created.remindAt,
                        externalId = created.id,
                        conversationId = created.conversationId,
                    )
                }
            } else {
                val existing = noteRepository.getById(id)
                noteRepository.updateNote(id = id, title = trimmedTitle, body = body)
                val normalizedNewRemind = remindAt?.takeIf { it > 0L }
                val reminderChanged = existing == null ||
                    existing.remindAt != normalizedNewRemind ||
                    existing.repeatEnum() != repeat
                if (reminderChanged) {
                    taskRepository?.markDeviceItemStatusByExternal(
                        kind = DeviceItemKind.REMINDER,
                        externalId = id,
                        status = DeviceItemStatus.CANCELLED,
                    )
                    if (normalizedNewRemind != null) {
                        val updated = noteRepository.setReminder(
                            id = id,
                            remindAt = normalizedNewRemind,
                            repeat = repeat,
                        )
                        if (updated != null) {
                            reminderScheduler.schedule(updated)
                            taskRepository?.recordDeviceItem(
                                kind = DeviceItemKind.REMINDER,
                                title = updated.title,
                                timeMs = normalizedNewRemind,
                                externalId = updated.id,
                                conversationId = updated.conversationId,
                            )
                        }
                    } else {
                        reminderScheduler.cancel(id)
                        noteRepository.clearReminder(id)
                    }
                }
            }
            _uiState.update { it.copy(formError = null) }
            onSaved()
        }
    }

    fun deleteNote(id: String) {
        viewModelScope.launch {
            reminderScheduler.cancel(id)
            noteRepository.deleteNote(id)
            taskRepository?.markDeviceItemStatusByExternal(
                kind = DeviceItemKind.REMINDER,
                externalId = id,
                status = DeviceItemStatus.CANCELLED,
            )
        }
    }

    class Factory(
        private val noteRepository: NoteRepository,
        private val reminderScheduler: ReminderScheduler,
        private val taskRepository: TaskRepository? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            NotesViewModel(
                noteRepository = noteRepository,
                reminderScheduler = reminderScheduler,
                taskRepository = taskRepository,
            ) as T
    }
}
