package com.dristi.app.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dristi.app.data.notes.NoteEntity
import com.dristi.app.data.notes.NoteRepository
import com.dristi.app.data.notes.ReminderRepeat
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
            val saved: NoteEntity? = if (id == null) {
                noteRepository.createNote(
                    title = trimmedTitle,
                    body = body,
                    remindAt = remindAt,
                    repeat = repeat,
                )
            } else {
                noteRepository.updateNote(id = id, title = trimmedTitle, body = body)
                if (remindAt != null && remindAt > 0L) {
                    noteRepository.setReminder(id = id, remindAt = remindAt, repeat = repeat)
                } else {
                    reminderScheduler.cancel(id)
                    noteRepository.clearReminder(id)
                }
            }
            if (saved != null) {
                if (saved.remindAt != null && saved.remindAt > 0L) {
                    reminderScheduler.schedule(saved)
                } else {
                    reminderScheduler.cancel(saved.id)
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
        }
    }

    class Factory(
        private val noteRepository: NoteRepository,
        private val reminderScheduler: ReminderScheduler,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            NotesViewModel(
                noteRepository = noteRepository,
                reminderScheduler = reminderScheduler,
            ) as T
    }
}
