package com.dristi.app.ui.settings

import android.content.Context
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
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.platform.audio.LocalVoicePreviewPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val apiKey: String = "",
    val endpointUrl: String = SettingsRepository.DEFAULT_ENDPOINT_URL,
    val model: String = SettingsRepository.DEFAULT_MODEL,
    val hasKey: Boolean = false,
    val languageCode: String = SettingsRepository.DEFAULT_LANGUAGE,
    val autoDetectLanguage: Boolean = true,
    val outputMode: VoiceOutputMode = VoiceOutputMode.NATIVE,
    val voiceModel: String = SarvamVoiceConfig.VOICE_LLM_MODEL,
    val ttsModel: String = SarvamVoiceConfig.TTS_MODEL_V4_FLASH,
    val ttsSpeaker: String = SarvamVoiceConfig.DEFAULT_TTS_SPEAKER,
    val ttsPace: Float = SarvamVoiceConfig.DEFAULT_TTS_PACE,
    val ttsPitch: Float = SarvamVoiceConfig.DEFAULT_TTS_PITCH,
    val ttsLoudness: Float = SarvamVoiceConfig.DEFAULT_TTS_LOUDNESS,
    val ttsTemperature: Float = SarvamVoiceConfig.DEFAULT_TTS_TEMPERATURE,
    val isPreviewingVoice: Boolean = false,
    val voicePreviewError: String? = null,
    val bargeInEnabled: Boolean = false,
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
}

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val connectionTester: ApiConnectionTester? = null,
    private val localPreviewPlayer: LocalVoicePreviewPlayer? = null,
    private val usageStatsStore: UsageStatsStore? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val settings = settingsRepository.apiSettings.first()
            val language = settingsRepository.languageCode.first()
            val voice = settingsRepository.voiceSettings.first()
            _uiState.update {
                it.copy(
                    apiKey = settings.apiKey,
                    endpointUrl = settings.endpointUrl,
                    model = settings.model,
                    hasKey = settings.apiKey.isNotBlank(),
                    languageCode = language,
                    autoDetectLanguage = voice.autoDetectLanguage,
                    outputMode = voice.outputMode,
                    voiceModel = voice.voiceModel,
                    ttsModel = voice.ttsModel,
                    ttsSpeaker = voice.ttsSpeaker,
                    ttsPace = voice.ttsPace,
                    ttsPitch = voice.ttsPitch,
                    ttsLoudness = voice.ttsLoudness,
                    ttsTemperature = voice.ttsTemperature,
                    bargeInEnabled = voice.bargeInEnabled,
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
        _uiState.update { it.copy(apiKey = value, apiKeyError = null, connectionTestStatus = null) }
    }

    fun onEndpointUrlChange(value: String) {
        _uiState.update { it.copy(endpointUrl = value, endpointError = null, connectionTestStatus = null) }
    }

    fun onModelChange(value: String) {
        _uiState.update { it.copy(model = value, modelError = null, connectionTestStatus = null) }
    }

    fun testConnection(context: Context) {
        val tester = connectionTester ?: return
        val current = _uiState.value
        if (current.isTestingConnection) return

        viewModelScope.launch {
            _uiState.update { it.copy(isTestingConnection = true, connectionTestStatus = null) }
            val result = tester.testConnection(
                apiKey = current.apiKey,
                endpointUrl = current.endpointUrl,
                model = current.voiceModel.ifBlank { SarvamVoiceConfig.VOICE_LLM_MODEL },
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

    fun selectTtsSpeaker(speakerId: String) {
        val cleaned = speakerId.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            settingsRepository.setTtsSpeaker(cleaned)
            _uiState.update {
                it.copy(
                    ttsSpeaker = cleaned,
                    voicePreviewError = null,
                    feedbackEvent = SettingsFeedback.SAVED,
                )
            }
        }
    }

    fun setAutoDetectLanguage(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoDetectLanguage(enabled)
            _uiState.update { it.copy(autoDetectLanguage = enabled) }
        }
    }

    fun selectOutputMode(mode: VoiceOutputMode) {
        viewModelScope.launch {
            settingsRepository.setOutputMode(mode)
            _uiState.update { it.copy(outputMode = mode) }
        }
    }

    fun onTtsPaceChange(value: Float) {
        val clamped = value.coerceIn(SarvamVoiceConfig.MIN_TTS_PACE, SarvamVoiceConfig.MAX_TTS_PACE)
        _uiState.update { it.copy(ttsPace = clamped) }
        viewModelScope.launch { settingsRepository.setTtsPace(clamped) }
    }

    fun onTtsPitchChange(value: Float) {
        val clamped = value.coerceIn(SarvamVoiceConfig.MIN_TTS_PITCH, SarvamVoiceConfig.MAX_TTS_PITCH)
        _uiState.update { it.copy(ttsPitch = clamped) }
        viewModelScope.launch { settingsRepository.setTtsPitch(clamped) }
    }

    fun onTtsLoudnessChange(value: Float) {
        val clamped = value.coerceIn(SarvamVoiceConfig.MIN_TTS_LOUDNESS, SarvamVoiceConfig.MAX_TTS_LOUDNESS)
        _uiState.update { it.copy(ttsLoudness = clamped) }
        viewModelScope.launch { settingsRepository.setTtsLoudness(clamped) }
    }

    fun onTtsTemperatureChange(value: Float) {
        val clamped = value.coerceIn(
            SarvamVoiceConfig.MIN_TTS_TEMPERATURE,
            SarvamVoiceConfig.MAX_TTS_TEMPERATURE,
        )
        _uiState.update { it.copy(ttsTemperature = clamped) }
        viewModelScope.launch { settingsRepository.setTtsTemperature(clamped) }
    }

    fun resetVoiceTuningDefaults() {
        viewModelScope.launch {
            settingsRepository.resetVoiceTuningDefaults()
            _uiState.update {
                it.copy(
                    ttsPace = SarvamVoiceConfig.DEFAULT_TTS_PACE,
                    ttsPitch = SarvamVoiceConfig.DEFAULT_TTS_PITCH,
                    ttsLoudness = SarvamVoiceConfig.DEFAULT_TTS_LOUDNESS,
                    ttsTemperature = SarvamVoiceConfig.DEFAULT_TTS_TEMPERATURE,
                    voicePreviewError = null,
                )
            }
        }
    }

    fun previewVoice(context: Context) {
        val player = localPreviewPlayer ?: return
        val current = _uiState.value
        if (current.isPreviewingVoice) {
            player.stop()
            _uiState.update { it.copy(isPreviewingVoice = false) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isPreviewingVoice = true, voicePreviewError = null) }
            // Zero API calls: plays bundled/cached offline preview via LocalVoicePreviewPlayer.
            val error = player.preview(
                modelId = current.ttsModel,
                speakerId = current.ttsSpeaker,
                languageCode = current.languageCode,
                pace = current.ttsPace,
                pitch = current.ttsPitch,
            )
            _uiState.update {
                it.copy(
                    isPreviewingVoice = false,
                    voicePreviewError = error,
                )
            }
        }
    }

    fun resetUsageStats() {
        viewModelScope.launch {
            usageStatsStore?.reset()
        }
    }

    fun setBargeInEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setBargeInEnabled(enabled)
            _uiState.update { it.copy(bargeInEnabled = enabled) }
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
        private val connectionTester: ApiConnectionTester? = null,
        private val localPreviewPlayer: LocalVoicePreviewPlayer? = null,
        private val usageStatsStore: UsageStatsStore? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SettingsViewModel(
                settingsRepository,
                connectionTester,
                localPreviewPlayer,
                usageStatsStore,
            ) as T
    }
}
