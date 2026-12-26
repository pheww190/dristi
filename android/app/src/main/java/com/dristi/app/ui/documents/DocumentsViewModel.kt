package com.dristi.app.ui.documents

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dristi.app.core.error.AppResult
import com.dristi.app.data.documents.DocumentEntity
import com.dristi.app.data.documents.DocumentRepository
import com.dristi.app.data.documents.DocumentSource
import com.dristi.app.platform.documents.DocumentPreprocessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DocumentsUiState(
    val documents: List<DocumentEntity> = emptyList(),
    val isUploading: Boolean = false,
    val isExtracting: Boolean = false,
    val error: String? = null,
)

class DocumentsViewModel(
    private val documentRepository: DocumentRepository,
    private val documentPreprocessor: DocumentPreprocessor,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DocumentsUiState())
    val uiState: StateFlow<DocumentsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            documentRepository.observeAll().collectLatest { docs ->
                _uiState.update { it.copy(documents = docs) }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    fun uploadDocument(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isUploading = true, error = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val prepared = documentPreprocessor.prepareFromUri(uri)
                    documentRepository.ingestAndParse(
                        title = prepared.title,
                        file = prepared.file,
                        mimeType = prepared.mimeType,
                        source = DocumentSource.PICKER,
                    )
                }
            }
            result.onFailure { err ->
                _uiState.update { it.copy(error = err.message ?: "Failed to prepare document") }
            }
            _uiState.update { it.copy(isUploading = false) }
        }
    }

    fun retryDocument(id: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(error = null) }
            withContext(Dispatchers.IO) {
                documentRepository.retryParse(id)
            }
        }
    }

    fun deleteDocument(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                documentRepository.deleteDocument(id)
            }
        }
    }

    fun extractFields(id: String, schemaJson: String, onDone: () -> Unit) {
        if (schemaJson.isBlank()) {
            _uiState.update { it.copy(error = "Enter a JSON schema") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isExtracting = true, error = null) }
            val res = withContext(Dispatchers.IO) {
                documentRepository.extractFields(id, schemaJson.trim())
            }
            when (res) {
                is AppResult.Success -> onDone()
                is AppResult.Failure -> _uiState.update { it.copy(error = res.error.toString()) }
            }
            _uiState.update { it.copy(isExtracting = false) }
        }
    }

    class Factory(
        private val documentRepository: DocumentRepository,
        private val documentPreprocessor: DocumentPreprocessor,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            DocumentsViewModel(
                documentRepository = documentRepository,
                documentPreprocessor = documentPreprocessor,
            ) as T
    }
}
