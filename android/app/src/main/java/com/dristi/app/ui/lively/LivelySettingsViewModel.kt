package com.dristi.app.ui.lively

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dristi.app.data.settings.SettingsRepository
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.SttMode
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.domain.lively.LivelyAiMode
import com.dristi.app.domain.lively.LivelyCropMode
import com.dristi.app.domain.lively.LivelyDetectionEngine
import com.dristi.app.domain.lively.LivelyDetectionMode
import com.dristi.app.platform.audio.LocalVoicePreviewPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LivelySettingsUiState(
    val ttsModel: String = SarvamVoiceConfig.TTS_MODEL_V4_FLASH,
    val ttsSpeaker: String = SarvamVoiceConfig.DEFAULT_TTS_SPEAKER,
    val voiceLlmModel: String = SarvamVoiceConfig.VOICE_LLM_MODEL,
    val videoModel: String = "",
    val languageCode: String = SettingsRepository.DEFAULT_LANGUAGE,
    val autoDetectLanguage: Boolean = true,
    val outputMode: VoiceOutputMode = VoiceOutputMode.NATIVE,
    val sttMode: SttMode = SttMode.TRANSCRIBE,
    val ttsPace: Float = SarvamVoiceConfig.DEFAULT_TTS_PACE,
    val ttsPitch: Float = SarvamVoiceConfig.DEFAULT_TTS_PITCH,
    val ttsLoudness: Float = SarvamVoiceConfig.DEFAULT_TTS_LOUDNESS,
    val ttsTemperature: Float = SarvamVoiceConfig.DEFAULT_TTS_TEMPERATURE,
    val bargeInEnabled: Boolean = false,
    val documentAiEnabled: Boolean = false,
    val aiMode: LivelyAiMode = LivelyAiMode.AUDIO_ONLY,
    val detectionMode: LivelyDetectionMode = LivelyDetectionMode.OBJECT,
    val detectionEngine: LivelyDetectionEngine = LivelyDetectionEngine.MEDIAPIPE,
    val cropMode: LivelyCropMode = LivelyCropMode.USER_DRIVEN,
    val cachedPreviewKeys: Set<String> = emptySet(),
    val loadingSpeakerId: String? = null,
    val playingSpeakerId: String? = null,
    val previewError: String? = null,
)

class LivelySettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val localPreviewPlayer: LocalVoicePreviewPlayer,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LivelySettingsUiState())
    val uiState: StateFlow<LivelySettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.voiceSettings.collectLatest { voice ->
                _uiState.update {
                    it.copy(
                        ttsModel = voice.ttsModel,
                        ttsSpeaker = voice.ttsSpeaker,
                        voiceLlmModel = voice.voiceModel,
                        videoModel = voice.videoModel,
                        languageCode = voice.languageCode,
                        autoDetectLanguage = voice.autoDetectLanguage,
                        outputMode = voice.outputMode,
                        sttMode = voice.sttMode,
                        ttsPace = voice.ttsPace,
                        ttsPitch = voice.ttsPitch,
                        ttsLoudness = voice.ttsLoudness,
                        ttsTemperature = voice.ttsTemperature,
                        bargeInEnabled = voice.bargeInEnabled,
                        documentAiEnabled = voice.documentAiEnabled,
                        aiMode = voice.aiMode,
                        detectionMode = voice.detectionMode,
                        detectionEngine = voice.detectionEngine,
                        cropMode = voice.cropMode,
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

    fun setAutoDetectLanguage(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoDetectLanguage(enabled) }
    }

    fun selectOutputMode(mode: VoiceOutputMode) {
        viewModelScope.launch { settingsRepository.setOutputMode(mode) }
    }

    fun selectSttMode(mode: SttMode) {
        viewModelScope.launch { settingsRepository.setSttMode(mode) }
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
            _uiState.update { it.copy(previewError = null) }
        }
    }

    fun setBargeInEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setBargeInEnabled(enabled) }
    }

    fun saveVoiceLlmModel(model: String) {
        val trimmed = model.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { settingsRepository.setVoiceModel(trimmed) }
    }

    fun saveVideoModel(model: String) {
        viewModelScope.launch { settingsRepository.setVideoModel(model.trim()) }
    }

    fun setDocumentAiEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDocumentAiEnabled(enabled) }
    }

    fun selectAiMode(mode: LivelyAiMode) {
        viewModelScope.launch { settingsRepository.setAiMode(mode) }
    }

    fun selectDetectionMode(mode: LivelyDetectionMode) {
        viewModelScope.launch { settingsRepository.setDetectionMode(mode) }
    }

    fun selectDetectionEngine(engine: LivelyDetectionEngine) {
        viewModelScope.launch { settingsRepository.setDetectionEngine(engine) }
    }

    fun selectCropMode(mode: LivelyCropMode) {
        viewModelScope.launch { settingsRepository.setCropMode(mode) }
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
            LivelySettingsViewModel(settingsRepository, localPreviewPlayer) as T
    }
}
