package com.dristi.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dristi.app.data.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val apiKey: String = "",
    val endpointUrl: String = SettingsRepository.DEFAULT_ENDPOINT_URL,
    val model: String = SettingsRepository.DEFAULT_MODEL,
    val hasKey: Boolean = false,
    val languageCode: String = SettingsRepository.DEFAULT_LANGUAGE,
    val apiKeyError: String? = null,
    val endpointError: String? = null,
    val modelError: String? = null,
    val feedbackEvent: SettingsFeedback? = null,
)

enum class SettingsFeedback {
    SAVED,
    CLEARED,
}

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val settings = settingsRepository.apiSettings.first()
            val language = settingsRepository.languageCode.first()
            _uiState.update {
                it.copy(
                    apiKey = settings.apiKey,
                    endpointUrl = settings.endpointUrl,
                    model = settings.model,
                    hasKey = settings.apiKey.isNotBlank(),
                    languageCode = language,
                )
            }
        }
    }

    fun onApiKeyChange(value: String) {
        _uiState.update { it.copy(apiKey = value, apiKeyError = null) }
    }

    fun onEndpointUrlChange(value: String) {
        _uiState.update { it.copy(endpointUrl = value, endpointError = null) }
    }

    fun onModelChange(value: String) {
        _uiState.update { it.copy(model = value, modelError = null) }
    }

    fun resetConnectionDefaults() {
        _uiState.update {
            it.copy(
                endpointUrl = SettingsRepository.DEFAULT_ENDPOINT_URL,
                model = SettingsRepository.DEFAULT_MODEL,
                endpointError = null,
                modelError = null,
            )
        }
    }

    fun saveApiSettings(
        blankKeyError: String,
        invalidEndpointError: String,
        blankModelError: String,
    ) {
        val current = _uiState.value
        val trimmedKey = current.apiKey.trim()
        val trimmedEndpoint = current.endpointUrl.trim()
        val trimmedModel = current.model.trim()

        val keyErr = if (trimmedKey.isEmpty()) blankKeyError else null
        val endpointErr = if (!trimmedEndpoint.startsWith("https://") || trimmedEndpoint.length < 12) {
            invalidEndpointError
        } else {
            null
        }
        val modelErr = if (trimmedModel.isEmpty()) blankModelError else null

        if (keyErr != null || endpointErr != null || modelErr != null) {
            _uiState.update {
                it.copy(
                    apiKeyError = keyErr,
                    endpointError = endpointErr,
                    modelError = modelErr,
                )
            }
            return
        }

        viewModelScope.launch {
            settingsRepository.setApiKey(trimmedKey)
            settingsRepository.setEndpointUrl(trimmedEndpoint)
            settingsRepository.setModel(trimmedModel)
            _uiState.update {
                it.copy(
                    apiKey = trimmedKey,
                    endpointUrl = trimmedEndpoint,
                    model = trimmedModel,
                    hasKey = true,
                    apiKeyError = null,
                    endpointError = null,
                    modelError = null,
                    feedbackEvent = SettingsFeedback.SAVED,
                )
            }
        }
    }

    fun clearApiKey() {
        viewModelScope.launch {
            settingsRepository.clearKey()
            _uiState.update {
                it.copy(
                    apiKey = "",
                    hasKey = false,
                    apiKeyError = null,
                    feedbackEvent = SettingsFeedback.CLEARED,
                )
            }
        }
    }

    fun selectLanguage(code: String) {
        viewModelScope.launch {
            settingsRepository.setLanguage(code)
            _uiState.update {
                it.copy(
                    languageCode = code,
                    feedbackEvent = SettingsFeedback.SAVED,
                )
            }
        }
    }

    fun consumeFeedback() {
        _uiState.update { it.copy(feedbackEvent = null) }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SettingsViewModel(settingsRepository) as T
    }
}
