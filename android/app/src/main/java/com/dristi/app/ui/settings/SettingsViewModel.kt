package com.dristi.app.ui.settings

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dristi.app.core.error.AppResult
import com.dristi.app.core.error.toUserMessage
import com.dristi.app.data.settings.SettingsRepository
import com.dristi.app.data.settings.UsageStats
import com.dristi.app.data.settings.UsageStatsStore
import com.dristi.app.data.voice.ApiConnectionTester
import com.dristi.app.data.voice.SarvamVoiceConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val apiKey: String = "",
    val apiKeyLoaded: Boolean = false,
    val endpointUrl: String = SettingsRepository.DEFAULT_ENDPOINT_URL,
    val model: String = SettingsRepository.DEFAULT_MODEL,
    val hasKey: Boolean = false,
    val languageCode: String = SettingsRepository.DEFAULT_LANGUAGE,
    val usageStats: UsageStats = UsageStats(),
    val apiKeyError: String? = null,
    val endpointError: String? = null,
    val modelError: String? = null,
    val isTestingConnection: Boolean = false,
    val connectionTestStatus: ConnectionTestStatus? = null,
    val feedbackEvent: SettingsFeedback? = null,
)

sealed interface ConnectionTestStatus {
    data class Success(val model: String) : ConnectionTestStatus
    data class Failure(val message: String) : ConnectionTestStatus
}

enum class SettingsFeedback {
    SAVED,
    CLEARED,
    COPIED,
    NOTHING_TO_COPY,
}

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val connectionTester: ApiConnectionTester? = null,
    private val usageStatsStore: UsageStatsStore? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private var clipboardClearJob: Job? = null

    init {
        viewModelScope.launch {
            val hasKey = settingsRepository.hasApiKey.first()
            val endpoint = settingsRepository.endpointUrl.first()
            val model = settingsRepository.model.first()
            val language = settingsRepository.languageCode.first()
            _uiState.update {
                it.copy(
                    apiKey = "",
                    apiKeyLoaded = false,
                    endpointUrl = endpoint,
                    model = model,
                    hasKey = hasKey,
                    languageCode = language,
                )
            }
        }

        usageStatsStore?.let { store ->
            viewModelScope.launch {
                store.stats.collectLatest { stats ->
                    _uiState.update { it.copy(usageStats = stats) }
                }
            }
        }
    }

    fun onApiKeyChange(value: String) {
        _uiState.update {
            it.copy(
                apiKey = value,
                apiKeyLoaded = true,
                apiKeyError = null,
                connectionTestStatus = null,
            )
        }
    }

    fun onEndpointUrlChange(value: String) {
        _uiState.update { it.copy(endpointUrl = value, endpointError = null, connectionTestStatus = null) }
    }

    fun onModelChange(value: String) {
        _uiState.update { it.copy(model = value, modelError = null, connectionTestStatus = null) }
    }

    /**
     * Decrypts the stored API key on demand when the user taps reveal.
     */
    fun revealApiKeyOnDemand() {
        val current = _uiState.value
        if (current.apiKeyLoaded || !current.hasKey) return
        viewModelScope.launch {
            val decrypted = settingsRepository.revealApiKey()
            _uiState.update {
                it.copy(
                    apiKey = decrypted,
                    apiKeyLoaded = true,
                )
            }
        }
    }

    /**
     * Clears any decrypted key from UI state when the API sheet is dismissed.
     */
    fun hideDecryptedKeyFromUi() {
        _uiState.update {
            it.copy(
                apiKey = "",
                apiKeyLoaded = false,
                apiKeyError = null,
                connectionTestStatus = null,
            )
        }
    }

    /**
     * Copies the API key (decrypting on demand if hidden) and schedules clipboard clearing after 30s.
     */
    fun copyApiKey(context: Context, clipboardLabel: String) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            val current = _uiState.value
            val key = if (current.apiKeyLoaded) {
                current.apiKey.trim()
            } else if (current.hasKey) {
                settingsRepository.revealApiKey().trim()
            } else {
                ""
            }
            if (key.isEmpty()) {
                _uiState.update { it.copy(feedbackEvent = SettingsFeedback.NOTHING_TO_COPY) }
                return@launch
            }
            val clipboard = appContext.getSystemService(ClipboardManager::class.java)
            val clip = ClipData.newPlainText(clipboardLabel, key).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    description.extras = PersistableBundle().apply {
                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
                }
            }
            clipboard?.setPrimaryClip(clip)
            _uiState.update { it.copy(feedbackEvent = SettingsFeedback.COPIED) }

            clipboardClearJob?.cancel()
            clipboardClearJob = viewModelScope.launch {
                delay(CLIPBOARD_CLEAR_DELAY_MS)
                val manager = appContext.getSystemService(ClipboardManager::class.java) ?: return@launch
                val currentText = runCatching {
                    manager.primaryClip?.getItemAt(0)?.text?.toString()
                }.getOrNull()
                if (currentText == key) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        runCatching { manager.clearPrimaryClip() }
                    } else {
                        runCatching { manager.setPrimaryClip(ClipData.newPlainText("", "")) }
                    }
                }
            }
        }
    }

    fun testConnection(context: Context) {
        val tester = connectionTester ?: return
        val current = _uiState.value
        if (current.isTestingConnection) return

        viewModelScope.launch {
            _uiState.update { it.copy(isTestingConnection = true, connectionTestStatus = null) }
            val resolvedKey = if (current.apiKeyLoaded) {
                current.apiKey
            } else if (current.hasKey) {
                settingsRepository.revealApiKey()
            } else {
                ""
            }
            val voiceModel = settingsRepository.voiceSettings.first().voiceModel
            val result = tester.testConnection(
                apiKey = resolvedKey,
                endpointUrl = current.endpointUrl,
                model = voiceModel.ifBlank { SarvamVoiceConfig.VOICE_LLM_MODEL },
            )
            val status = when (result) {
                is AppResult.Success -> ConnectionTestStatus.Success(result.value)
                is AppResult.Failure -> ConnectionTestStatus.Failure(result.error.toUserMessage(context))
            }
            _uiState.update {
                it.copy(
                    isTestingConnection = false,
                    connectionTestStatus = status,
                )
            }
        }
    }

    fun resetUsageStats() {
        viewModelScope.launch {
            usageStatsStore?.reset()
        }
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

        val preservingExistingKey = current.hasKey && !current.apiKeyLoaded && trimmedKey.isEmpty()
        val keyErr = if (!preservingExistingKey && trimmedKey.isEmpty()) blankKeyError else null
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
            if (!preservingExistingKey) {
                settingsRepository.setApiKey(trimmedKey)
            }
            settingsRepository.setEndpointUrl(trimmedEndpoint)
            settingsRepository.setModel(trimmedModel)
            _uiState.update {
                it.copy(
                    apiKey = "",
                    apiKeyLoaded = false,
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
                    apiKeyLoaded = false,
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

    companion object {
        const val CLIPBOARD_CLEAR_DELAY_MS = 30_000L
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val connectionTester: ApiConnectionTester? = null,
        private val usageStatsStore: UsageStatsStore? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SettingsViewModel(
                settingsRepository,
                connectionTester,
                usageStatsStore,
            ) as T
    }
}
