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
    val prismRouterEnabled: Boolean = true,
    val mayuraDisplayText: Boolean = true,
    val clonedVoiceId: String = "",
    val isRecordingVoiceSample: Boolean = false,
    val isCloningVoice: Boolean = false,
    val recordingSeconds: Int = 0,
    val recordingLevel: Float = 0f,
    val voiceCloneStatus: String? = null,
    val voiceCloneIsError: Boolean = false,
    val voiceAgentsConfig: com.dristi.app.data.settings.VoiceAgentsConfig = com.dristi.app.data.settings.VoiceAgentsConfig(),
    val coworkAgentId: String = "",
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
    private val voiceCloneClient: com.dristi.app.data.voice.VoiceCloneClient? = null,
    private val audioRecorder: com.dristi.app.platform.audio.AudioRecorder? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private var clipboardClearJob: Job? = null
    private var voiceSampleTimerJob: Job? = null
    private var voiceSampleBuffer: java.io.ByteArrayOutputStream? = null

    init {
        viewModelScope.launch {
            val hasKey = settingsRepository.hasApiKey.first()
            val endpoint = settingsRepository.endpointUrl.first()
            val model = settingsRepository.model.first()
            val language = settingsRepository.languageCode.first()
            val prismEnabled = settingsRepository.prismRouterEnabled.first()
            val mayuraEnabled = settingsRepository.mayuraDisplayText.first()
            val clonedVoice = settingsRepository.clonedVoiceId.first()
            val vaConfig = settingsRepository.voiceAgentsConfig.first()
            val coworkId = settingsRepository.coworkAgentId.first()
            _uiState.update {
                it.copy(
                    apiKey = "",
                    apiKeyLoaded = false,
                    endpointUrl = endpoint,
                    model = model,
                    hasKey = hasKey,
                    languageCode = language,
                    prismRouterEnabled = prismEnabled,
                    mayuraDisplayText = mayuraEnabled,
                    clonedVoiceId = clonedVoice,
                    voiceAgentsConfig = vaConfig,
                    coworkAgentId = coworkId,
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
                    runCatching { manager.clearPrimaryClip() }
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

    fun setPrismRouterEnabled(enabled: Boolean) {
        _uiState.update { it.copy(prismRouterEnabled = enabled) }
        viewModelScope.launch {
            settingsRepository.setPrismRouterEnabled(enabled)
        }
    }

    fun setMayuraDisplayText(enabled: Boolean) {
        _uiState.update { it.copy(mayuraDisplayText = enabled) }
        viewModelScope.launch {
            settingsRepository.setMayuraDisplayText(enabled)
        }
    }

    fun startVoiceSampleRecording() {
        val recorder = audioRecorder ?: run {
            _uiState.update {
                it.copy(
                    voiceCloneStatus = "Recorder unavailable.",
                    voiceCloneIsError = true,
                )
            }
            return
        }
        if (_uiState.value.isRecordingVoiceSample || _uiState.value.isCloningVoice) return
        val buffer = java.io.ByteArrayOutputStream()
        voiceSampleBuffer = buffer
        val maxBytes = com.dristi.app.data.voice.VoiceCloneClient.MAX_SAMPLE_SECONDS *
            com.dristi.app.data.voice.VoiceCloneClient.BYTES_PER_SECOND_PCM16
        val started = recorder.start(
            scope = viewModelScope,
            useEchoCancellation = false,
            onChunk = { chunk ->
                val level = computeNormalizedLevel(chunk)
                val shouldAutoStop = synchronized(buffer) {
                    if (buffer.size() + chunk.size <= maxBytes) {
                        buffer.write(chunk)
                        buffer.size() >= maxBytes
                    } else {
                        true
                    }
                }
                val elapsedSeconds = synchronized(buffer) {
                    buffer.size() / com.dristi.app.data.voice.VoiceCloneClient.BYTES_PER_SECOND_PCM16
                }
                _uiState.update {
                    it.copy(
                        recordingSeconds = elapsedSeconds,
                        recordingLevel = level,
                    )
                }
                if (shouldAutoStop) {
                    viewModelScope.launch {
                        if (_uiState.value.isRecordingVoiceSample) {
                            stopAndCloneVoice()
                        }
                    }
                }
            },
            onError = { err ->
                voiceSampleTimerJob?.cancel()
                voiceSampleTimerJob = null
                _uiState.update {
                    it.copy(
                        isRecordingVoiceSample = false,
                        recordingSeconds = 0,
                        recordingLevel = 0f,
                        voiceCloneStatus = "Recording failed: ${formatVoiceCloneError(err)}",
                        voiceCloneIsError = true,
                    )
                }
            },
        )
        if (started) {
            _uiState.update {
                it.copy(
                    isRecordingVoiceSample = true,
                    recordingSeconds = 0,
                    recordingLevel = 0f,
                    voiceCloneStatus = "Speak clearly for 10–15 seconds (auto-stops at 15s).",
                    voiceCloneIsError = false,
                )
            }
            voiceSampleTimerJob?.cancel()
            voiceSampleTimerJob = viewModelScope.launch {
                while (_uiState.value.isRecordingVoiceSample) {
                    delay(250L)
                    val elapsed = synchronized(buffer) {
                        buffer.size() / com.dristi.app.data.voice.VoiceCloneClient.BYTES_PER_SECOND_PCM16
                    }
                    if (elapsed >= com.dristi.app.data.voice.VoiceCloneClient.MAX_SAMPLE_SECONDS) {
                        stopAndCloneVoice()
                        break
                    }
                }
            }
        } else {
            voiceSampleBuffer = null
            _uiState.update {
                it.copy(
                    isRecordingVoiceSample = false,
                    voiceCloneStatus = "Microphone is busy (stop any active voice session and try again).",
                    voiceCloneIsError = true,
                )
            }
        }
    }

    fun stopAndCloneVoice() {
        voiceSampleTimerJob?.cancel()
        voiceSampleTimerJob = null
        val buffer = voiceSampleBuffer
        if (buffer == null) {
            audioRecorder?.stop()
            if (_uiState.value.isRecordingVoiceSample) {
                _uiState.update {
                    it.copy(
                        isRecordingVoiceSample = false,
                        recordingSeconds = 0,
                        recordingLevel = 0f,
                    )
                }
            }
            return
        }
        voiceSampleBuffer = null
        val recorder = audioRecorder
        val client = voiceCloneClient ?: run {
            recorder?.stop()
            _uiState.update {
                it.copy(
                    isRecordingVoiceSample = false,
                    recordingSeconds = 0,
                    recordingLevel = 0f,
                    voiceCloneStatus = "Voice Clone client unavailable.",
                    voiceCloneIsError = true,
                )
            }
            return
        }
        recorder?.stop()
        val pcmBytes = synchronized(buffer) { buffer.toByteArray() }
        val minBytes = com.dristi.app.data.voice.VoiceCloneClient.MIN_SAMPLE_SECONDS *
            com.dristi.app.data.voice.VoiceCloneClient.BYTES_PER_SECOND_PCM16
        val durationSec = pcmBytes.size / com.dristi.app.data.voice.VoiceCloneClient.BYTES_PER_SECOND_PCM16
        if (pcmBytes.size < minBytes) {
            _uiState.update {
                it.copy(
                    isRecordingVoiceSample = false,
                    recordingSeconds = 0,
                    recordingLevel = 0f,
                    voiceCloneStatus = "Sample too short (${durationSec}s). Record at least 5 seconds (10–15s recommended).",
                    voiceCloneIsError = true,
                )
            }
            return
        }
        if (isMostlySilent(pcmBytes)) {
            _uiState.update {
                it.copy(
                    isRecordingVoiceSample = false,
                    recordingSeconds = 0,
                    recordingLevel = 0f,
                    voiceCloneStatus = "Not enough speech detected — speak closer to the mic for 10–15 seconds.",
                    voiceCloneIsError = true,
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRecordingVoiceSample = false,
                    isCloningVoice = true,
                    recordingSeconds = 0,
                    recordingLevel = 0f,
                    voiceCloneStatus = "Creating cloned voice…",
                    voiceCloneIsError = false,
                )
            }
            val key = settingsRepository.apiKey.first().trim()
            if (key.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isCloningVoice = false,
                        voiceCloneStatus = "Missing Sarvam API key — add it in Settings first.",
                        voiceCloneIsError = true,
                    )
                }
                return@launch
            }
            val lang = settingsRepository.languageCode.first()
            val wav = com.dristi.app.platform.audio.WavEncoder.encodePcm16Mono(
                pcmBytes,
                sampleRate = com.dristi.app.data.voice.VoiceCloneClient.SAMPLE_RATE_RECORD,
            )
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                client.createVoice(
                    apiKey = key,
                    audioBytes = wav,
                    fileName = "my_voice.wav",
                    name = "My voice",
                    language = lang,
                )
            }
            when (result) {
                is AppResult.Success -> {
                    val voice = result.value
                    settingsRepository.setClonedVoiceId(voice.voiceId)
                    _uiState.update {
                        it.copy(
                            isCloningVoice = false,
                            clonedVoiceId = voice.voiceId,
                            voiceCloneStatus = "Cloned voice ready! Select \"My voice\" in Lively.",
                            voiceCloneIsError = false,
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isCloningVoice = false,
                            voiceCloneStatus = formatVoiceCloneError(result.error),
                            voiceCloneIsError = true,
                        )
                    }
                }
            }
        }
    }

    fun clearClonedVoice() {
        val currentId = _uiState.value.clonedVoiceId
        viewModelScope.launch {
            if (currentId.isNotBlank() && voiceCloneClient != null) {
                val key = settingsRepository.apiKey.first().trim()
                if (key.isNotEmpty()) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        voiceCloneClient.deleteVoice(key, currentId)
                    }
                }
            }
            settingsRepository.setClonedVoiceId("")
            if (settingsRepository.voiceSettings.first().ttsSpeaker == SarvamVoiceConfig.MY_VOICE_SPEAKER_ID) {
                settingsRepository.setTtsSpeaker(SarvamVoiceConfig.DEFAULT_TTS_SPEAKER)
            }
            _uiState.update {
                it.copy(
                    clonedVoiceId = "",
                    voiceCloneStatus = "Cloned voice removed.",
                    voiceCloneIsError = false,
                )
            }
        }
    }

    private fun computeNormalizedLevel(pcm16Chunk: ByteArray): Float {
        val sampleCount = pcm16Chunk.size / 2
        if (sampleCount <= 0) return 0f
        var sumSq = 0.0
        var i = 0
        while (i + 1 < pcm16Chunk.size) {
            val lo = pcm16Chunk[i].toInt() and 0xFF
            val hi = pcm16Chunk[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val normalized = sample / 32768.0
            sumSq += normalized * normalized
            i += 2
        }
        val rms = kotlin.math.sqrt(sumSq / sampleCount)
        return (rms * 5.0).toFloat().coerceIn(0f, 1f)
    }

    private fun isMostlySilent(pcm16: ByteArray): Boolean {
        val sampleCount = pcm16.size / 2
        if (sampleCount <= 0) return true
        var sumSq = 0.0
        var activeSamples = 0
        var i = 0
        while (i + 1 < pcm16.size) {
            val lo = pcm16[i].toInt() and 0xFF
            val hi = pcm16[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val abs = kotlin.math.abs(sample)
            if (abs > 300) activeSamples++
            val normalized = sample / 32768.0
            sumSq += normalized * normalized
            i += 2
        }
        val rms = kotlin.math.sqrt(sumSq / sampleCount)
        val activeRatio = activeSamples.toDouble() / sampleCount
        return rms < 0.005 || activeRatio < 0.03
    }

    private fun formatVoiceCloneError(error: com.dristi.app.core.error.AppError): String = when (error) {
        com.dristi.app.core.error.AppError.MissingKey ->
            "Missing Sarvam API key — add it in Settings."
        com.dristi.app.core.error.AppError.InvalidKey ->
            "API key rejected (401/403). Check your key in Settings."
        com.dristi.app.core.error.AppError.InsufficientCredits ->
            "Out of Sarvam credits (402). Top up in Dashboard."
        is com.dristi.app.core.error.AppError.RateLimited ->
            "Rate limit reached (429). Try again shortly."
        is com.dristi.app.core.error.AppError.BadRequest ->
            error.requestId?.takeIf { it.isNotBlank() }
                ?: "Audio validation failed — speak clearly for 10–15 seconds in a quiet spot."
        is com.dristi.app.core.error.AppError.NotFound ->
            error.model?.takeIf { it.isNotBlank() } ?: "Voice clone endpoint not found."
        is com.dristi.app.core.error.AppError.ServerError ->
            "Server error (${error.status}): ${error.requestId ?: "please try again."}"
        is com.dristi.app.core.error.AppError.NetworkUnavailable ->
            "Network error: ${error.cause ?: "check your connection."}"
        com.dristi.app.core.error.AppError.Timeout ->
            "Voice clone request timed out. Please try again."
        is com.dristi.app.core.error.AppError.MalformedResponse ->
            error.detail?.takeIf { it.isNotBlank() } ?: "Unexpected response from server."
        is com.dristi.app.core.error.AppError.AudioRecordError ->
            error.reason?.takeIf { it.isNotBlank() } ?: "Unable to access microphone."
        else -> "Voice cloning failed. Please try again."
    }

    fun saveVoiceAgentsConfig(config: com.dristi.app.data.settings.VoiceAgentsConfig) {
        viewModelScope.launch {
            settingsRepository.saveVoiceAgentsConfig(config)
            _uiState.update {
                it.copy(
                    voiceAgentsConfig = config,
                    feedbackEvent = SettingsFeedback.SAVED,
                )
            }
        }
    }

    fun saveCoworkAgentId(agentId: String) {
        val cleaned = agentId.trim()
        viewModelScope.launch {
            settingsRepository.setCoworkAgentId(cleaned)
            _uiState.update {
                it.copy(
                    coworkAgentId = cleaned,
                    feedbackEvent = SettingsFeedback.SAVED,
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceSampleTimerJob?.cancel()
        if (_uiState.value.isRecordingVoiceSample) {
            audioRecorder?.stop()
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
        private val voiceCloneClient: com.dristi.app.data.voice.VoiceCloneClient? = null,
        private val audioRecorder: com.dristi.app.platform.audio.AudioRecorder? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SettingsViewModel(
                settingsRepository,
                connectionTester,
                usageStatsStore,
                voiceCloneClient,
                audioRecorder,
            ) as T
    }
}
