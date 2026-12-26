package com.dristi.app.ui.lively

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dristi.app.data.settings.SettingsRepository
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.platform.audio.LocalVoicePreviewPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LivelyUiState(
    val ttsModel: String = SarvamVoiceConfig.TTS_MODEL_V4_FLASH,
    val ttsSpeaker: String = SarvamVoiceConfig.DEFAULT_TTS_SPEAKER,
    val voiceLlmModel: String = SarvamVoiceConfig.VOICE_LLM_MODEL,
    val languageCode: String = SettingsRepository.DEFAULT_LANGUAGE,
    val autoDetectLanguage: Boolean = true,
    val outputMode: VoiceOutputMode = VoiceOutputMode.NATIVE,
    val bargeInEnabled: Boolean = false,
    val ttsPace: Float = SarvamVoiceConfig.DEFAULT_TTS_PACE,
    val ttsPitch: Float = SarvamVoiceConfig.DEFAULT_TTS_PITCH,
    val cachedPreviewKeys: Set<String> = emptySet(),
    val loadingSpeakerId: String? = null,
    val playingSpeakerId: String? = null,
    val previewError: String? = null,
)

class LivelyViewModel(
    private val settingsRepository: SettingsRepository,
    private val localPreviewPlayer: LocalVoicePreviewPlayer,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LivelyUiState())
    val uiState: StateFlow<LivelyUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.voiceSettings.collectLatest { voice ->
                _uiState.update {
                    it.copy(
                        ttsModel = voice.ttsModel,
                        ttsSpeaker = voice.ttsSpeaker,
                        voiceLlmModel = voice.voiceModel,
                        languageCode = voice.languageCode,
                        autoDetectLanguage = voice.autoDetectLanguage,
                        outputMode = voice.outputMode,
                        bargeInEnabled = voice.bargeInEnabled,
                        ttsPace = voice.ttsPace,
                        ttsPitch = voice.ttsPitch,
                    )
                }
            }
        }
        viewModelScope.launch {
            localPreviewPlayer.playingSpeakerId.collectLatest { playingId ->
                _uiState.update { it.copy(playingSpeakerId = playingId) }
            }
        }
        viewModelScope.launch {
            localPreviewPlayer.loadingSpeakerId.collectLatest { loadingId ->
                _uiState.update { it.copy(loadingSpeakerId = loadingId) }
            }
        }
        viewModelScope.launch {
            localPreviewPlayer.cachedKeys.collectLatest { keys ->
                _uiState.update { it.copy(cachedPreviewKeys = keys) }
            }
        }
    }

    fun selectTtsModel(modelId: String) {
        viewModelScope.launch {
            localPreviewPlayer.stop()
            settingsRepository.setTtsModel(modelId)
            _uiState.update { it.copy(previewError = null) }
        }
    }

    fun selectSpeaker(speakerId: String) {
        val cleaned = speakerId.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            settingsRepository.setTtsSpeaker(cleaned)
            _uiState.update { it.copy(previewError = null) }
        }
    }

    fun setBargeInEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setBargeInEnabled(enabled)
        }
    }

    fun setAutoDetectLanguage(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoDetectLanguage(enabled)
        }
    }

    fun previewSpeakerLocally(speakerId: String) {
        val current = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(previewError = null) }
            val error = localPreviewPlayer.preview(
                modelId = current.ttsModel,
                speakerId = speakerId,
                languageCode = current.languageCode,
                pace = current.ttsPace,
                pitch = current.ttsPitch,
            )
            if (error != null) {
                _uiState.update { it.copy(previewError = error) }
            }
        }
    }

    fun stopPreview() {
        localPreviewPlayer.stop()
    }

    override fun onCleared() {
        localPreviewPlayer.stop()
        super.onCleared()
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val localPreviewPlayer: LocalVoicePreviewPlayer,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            LivelyViewModel(settingsRepository, localPreviewPlayer) as T
    }
}
