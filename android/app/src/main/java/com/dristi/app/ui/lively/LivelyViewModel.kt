package com.dristi.app.ui.lively

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.toUserMessage
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.chat.ChatRepository
import com.dristi.app.data.chat.MessageStatus
import com.dristi.app.data.chat.Role
import com.dristi.app.data.chat.ToolCallRecord
import com.dristi.app.data.settings.SettingsRepository
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.domain.lively.LivelyAiMode
import com.dristi.app.domain.voice.VoiceSessionManager
import com.dristi.app.domain.voice.VoiceSessionSnapshot
import com.dristi.app.domain.voice.VoiceSessionState
import com.dristi.app.platform.audio.LocalVoicePreviewPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LivelyUiState(
    val voice: VoiceSessionSnapshot = VoiceSessionSnapshot(),
    val liveTextEnabled: Boolean = true,
    val videoEnabled: Boolean = false,
    val hasApiKey: Boolean = false,
    val conversationId: String? = null,
    val recentUserTranscript: String? = null,
    val recentAssistantReply: String? = null,
    val recentToolCount: Int = 0,
    val micPermissionDeniedBanner: Boolean = false,
    val cameraPermissionDeniedBanner: Boolean = false,
    val cameraUnavailableBanner: Boolean = false,
    val ttsModel: String = SarvamVoiceConfig.TTS_MODEL_V4_FLASH,
    val ttsSpeaker: String = SarvamVoiceConfig.DEFAULT_TTS_SPEAKER,
    val languageCode: String = SettingsRepository.DEFAULT_LANGUAGE,
    val ttsPace: Float = SarvamVoiceConfig.DEFAULT_TTS_PACE,
    val ttsPitch: Float = SarvamVoiceConfig.DEFAULT_TTS_PITCH,
    val loadingSpeakerId: String? = null,
    val playingSpeakerId: String? = null,
    val previewError: String? = null,
)

class LivelyViewModel(
    private val appContext: Context,
    private val chatRepository: ChatRepository,
    private val settingsRepository: SettingsRepository,
    private val voiceSessionManager: VoiceSessionManager,
    private val localPreviewPlayer: LocalVoicePreviewPlayer? = null,
    initialConversationId: String? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        LivelyUiState(
            conversationId = initialConversationId?.takeIf { it.isNotBlank() },
        ),
    )
    val uiState: StateFlow<LivelyUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.hasApiKey.collectLatest { hasKey ->
                _uiState.update { it.copy(hasApiKey = hasKey) }
            }
        }
        viewModelScope.launch {
            settingsRepository.voiceSettings.collectLatest { voice ->
                _uiState.update {
                    it.copy(
                        liveTextEnabled = voice.livelyLiveTextEnabled,
                        videoEnabled = voice.livelyVideoEnabled,
                        ttsModel = voice.ttsModel,
                        ttsSpeaker = voice.ttsSpeaker,
                        languageCode = voice.languageCode,
                        ttsPace = voice.ttsPace,
                        ttsPitch = voice.ttsPitch,
                    )
                }
            }
        }
        if (localPreviewPlayer != null) {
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
        }
        viewModelScope.launch {
            voiceSessionManager.state.collectLatest { snapshot ->
                _uiState.update { current ->
                    val startingNewUtterance = snapshot.state == VoiceSessionState.LISTENING &&
                        snapshot.partialTranscript.isNotBlank()
                    current.copy(
                        voice = snapshot,
                        recentAssistantReply = if (startingNewUtterance) null else current.recentAssistantReply,
                        recentToolCount = if (startingNewUtterance) 0 else current.recentToolCount,
                    )
                }
            }
        }
    }

    fun startSession() {
        _uiState.update {
            it.copy(
                micPermissionDeniedBanner = false,
                recentUserTranscript = null,
                recentAssistantReply = null,
                recentToolCount = 0,
            )
        }
        voiceSessionManager.start(
            callbacks = object : VoiceSessionManager.TurnCallbacks {
                override suspend fun onUserTurnFinalized(
                    turnId: Long,
                    text: String,
                    languageCode: String?,
                ): List<ChatMessage> {
                    val conversationId = ensureConversationId()
                    _uiState.update {
                        it.copy(
                            recentUserTranscript = text,
                            recentAssistantReply = null,
                            recentToolCount = 0,
                        )
                    }
                    chatRepository.appendMessage(
                        conversationId = conversationId,
                        role = Role.USER,
                        content = text,
                        status = MessageStatus.COMPLETE,
                    )
                    // Lively receives chat text only — tool traces, schedules, and documents
                    // stay out of the prompt and are fetched on demand via `chat_internals`.
                    return chatRepository.getMessagesOnce(conversationId)
                        .filter { it.status != MessageStatus.ERROR }
                        .map { msg -> msg.copy(reasoning = null, toolCalls = emptyList()) }
                }

                override fun currentConversationId(): String? = _uiState.value.conversationId

                override suspend fun onAssistantReplyCompleted(
                    turnId: Long,
                    text: String,
                    reasoning: String?,
                    toolCalls: List<ToolCallRecord>,
                ) {
                    val conversationId = ensureConversationId()
                    _uiState.update {
                        it.copy(
                            recentAssistantReply = text,
                            recentToolCount = toolCalls.size,
                        )
                    }
                    chatRepository.appendMessage(
                        conversationId = conversationId,
                        role = Role.ASSISTANT,
                        content = text,
                        status = MessageStatus.COMPLETE,
                        reasoning = reasoning,
                        toolCalls = toolCalls,
                    )
                }

                override suspend fun onAssistantReplyFailed(turnId: Long, error: AppError) {
                    val conversationId = ensureConversationId()
                    val errorText = error.toUserMessage(appContext)
                    _uiState.update { it.copy(recentAssistantReply = errorText) }
                    chatRepository.appendMessage(
                        conversationId = conversationId,
                        role = Role.ASSISTANT,
                        content = errorText,
                        status = MessageStatus.ERROR,
                    )
                }
            },
        )
    }

    fun stopSession() {
        voiceSessionManager.stop()
    }

    fun toggleLiveText() {
        val next = !_uiState.value.liveTextEnabled
        _uiState.update { it.copy(liveTextEnabled = next) }
        viewModelScope.launch {
            settingsRepository.setLivelyLiveTextEnabled(next)
        }
    }

    fun setVideoEnabled(enabled: Boolean) {
        _uiState.update {
            it.copy(
                videoEnabled = enabled,
                cameraPermissionDeniedBanner = if (enabled) false else it.cameraPermissionDeniedBanner,
                cameraUnavailableBanner = if (enabled) false else it.cameraUnavailableBanner,
            )
        }
        viewModelScope.launch {
            settingsRepository.setLivelyVideoEnabled(enabled)
            settingsRepository.setAiMode(
                if (enabled) LivelyAiMode.VISION_AND_AUDIO else LivelyAiMode.AUDIO_ONLY,
            )
        }
    }

    fun onMicPermissionDenied() {
        _uiState.update { it.copy(micPermissionDeniedBanner = true) }
    }

    fun dismissMicPermissionBanner() {
        _uiState.update { it.copy(micPermissionDeniedBanner = false) }
    }

    fun onCameraPermissionDenied() {
        _uiState.update {
            it.copy(
                videoEnabled = false,
                cameraPermissionDeniedBanner = true,
            )
        }
    }

    fun dismissCameraPermissionBanner() {
        _uiState.update { it.copy(cameraPermissionDeniedBanner = false) }
    }

    fun onCameraUnavailable() {
        _uiState.update { it.copy(cameraUnavailableBanner = true) }
    }

    fun dismissCameraUnavailableBanner() {
        _uiState.update { it.copy(cameraUnavailableBanner = false) }
    }

    private suspend fun ensureConversationId(): String {
        _uiState.value.conversationId?.let { return it }
        val existing = chatRepository.observeConversations().first().firstOrNull()
        val id = existing?.id ?: chatRepository.createConversation().id
        _uiState.update { it.copy(conversationId = id) }
        return id
    }

    fun selectSpeaker(speakerId: String) {
        val cleaned = speakerId.trim()
        if (cleaned.isEmpty()) return
        voiceSessionManager.setTtsSpeakerLive(cleaned)
        _uiState.update { it.copy(ttsSpeaker = cleaned, previewError = null) }
        viewModelScope.launch {
            settingsRepository.setTtsSpeaker(cleaned)
        }
    }

    fun previewSpeaker(speakerId: String) {
        val player = localPreviewPlayer ?: return
        val current = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(previewError = null) }
            val error = player.preview(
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
        localPreviewPlayer?.stop()
    }

    override fun onCleared() {
        localPreviewPlayer?.stop()
        voiceSessionManager.stop()
        super.onCleared()
    }

    class Factory(
        private val context: Context,
        private val chatRepository: ChatRepository,
        private val settingsRepository: SettingsRepository,
        private val voiceSessionManager: VoiceSessionManager,
        private val localPreviewPlayer: LocalVoicePreviewPlayer? = null,
        private val initialConversationId: String? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            LivelyViewModel(
                appContext = context.applicationContext,
                chatRepository = chatRepository,
                settingsRepository = settingsRepository,
                voiceSessionManager = voiceSessionManager,
                localPreviewPlayer = localPreviewPlayer,
                initialConversationId = initialConversationId,
            ) as T
    }
}
