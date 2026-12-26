package com.dristi.app.ui.chat

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.toUserMessage
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.chat.ChatRepository
import com.dristi.app.data.chat.Conversation
import com.dristi.app.data.chat.MessageStatus
import com.dristi.app.data.chat.Role
import com.dristi.app.data.chat.ToolCallRecord
import com.dristi.app.data.settings.SettingsRepository
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.domain.chat.ChatEvent
import com.dristi.app.domain.chat.ChatService
import com.dristi.app.domain.voice.VoiceSessionManager
import com.dristi.app.domain.voice.VoiceSessionSnapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatUiState(
    val conversationId: String? = null,
    val title: String = ChatRepository.DEFAULT_TITLE,
    val messages: List<ChatMessage> = emptyList(),
    val conversations: List<Conversation> = emptyList(),
    val input: String = "",
    val isSending: Boolean = false,
    val hasApiKey: Boolean = false,
    val error: AppError? = null,
    val pendingReasoning: String? = null,
    val pendingToolCalls: List<ToolCallRecord> = emptyList(),
    val activeToolName: String? = null,
    val voice: VoiceSessionSnapshot = VoiceSessionSnapshot(),
    val micPermissionDeniedBanner: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val appContext: Context,
    private val chatRepository: ChatRepository,
    private val settingsRepository: SettingsRepository,
    private val chatService: ChatService,
    private val voiceSessionManager: VoiceSessionManager? = null,
) : ViewModel() {

    private val activeConversationId = MutableStateFlow<String?>(null)
    private var initialLoadDone = false
    private var sendJob: Job? = null

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.apiKey.collectLatest { key ->
                _uiState.update { it.copy(hasApiKey = key.isNotBlank()) }
            }
        }

        viewModelScope.launch {
            chatRepository.observeConversations().collectLatest { conversations ->
                if (!initialLoadDone) {
                    initialLoadDone = true
                    val latest = conversations.firstOrNull()
                    activeConversationId.value = latest?.id
                    _uiState.update {
                        it.copy(
                            conversations = conversations,
                            conversationId = latest?.id,
                            title = latest?.title ?: ChatRepository.DEFAULT_TITLE,
                        )
                    }
                } else {
                    val currentId = activeConversationId.value
                    val currentConversation = conversations.find { it.id == currentId }
                    if (currentId != null && currentConversation == null) {
                        val fallback = conversations.firstOrNull()
                        activeConversationId.value = fallback?.id
                        _uiState.update {
                            it.copy(
                                conversations = conversations,
                                conversationId = fallback?.id,
                                title = fallback?.title ?: ChatRepository.DEFAULT_TITLE,
                                messages = if (fallback == null) emptyList() else it.messages,
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                conversations = conversations,
                                title = currentConversation?.title ?: ChatRepository.DEFAULT_TITLE,
                            )
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            activeConversationId
                .flatMapLatest { id ->
                    if (id == null) flowOf(emptyList()) else chatRepository.observeMessages(id)
                }
                .collectLatest { messages ->
                    _uiState.update { it.copy(messages = messages) }
                }
        }

        voiceSessionManager?.let { manager ->
            viewModelScope.launch {
                manager.state.collectLatest { voiceSnapshot ->
                    _uiState.update { it.copy(voice = voiceSnapshot) }
                }
            }
        }
    }

    fun onInputChange(value: String) {
        _uiState.update { it.copy(input = value) }
    }

    fun onSuggestionSelected(text: String) {
        _uiState.update { it.copy(input = text) }
    }

    fun startNewChat() {
        voiceSessionManager?.stop()
        sendJob?.cancel()
        activeConversationId.value = null
        _uiState.update {
            it.copy(
                conversationId = null,
                title = ChatRepository.DEFAULT_TITLE,
                messages = emptyList(),
                input = "",
                isSending = false,
                error = null,
                pendingReasoning = null,
                pendingToolCalls = emptyList(),
                activeToolName = null,
            )
        }
    }

    fun selectConversation(id: String) {
        if (id == activeConversationId.value) return
        voiceSessionManager?.stop()
        sendJob?.cancel()
        val match = _uiState.value.conversations.find { it.id == id }
        activeConversationId.value = id
        _uiState.update {
            it.copy(
                conversationId = id,
                title = match?.title ?: ChatRepository.DEFAULT_TITLE,
                isSending = false,
                error = null,
                pendingReasoning = null,
                pendingToolCalls = emptyList(),
                activeToolName = null,
            )
        }
    }

    fun renameConversation(id: String, title: String) {
        viewModelScope.launch {
            chatRepository.renameConversation(id, title)
        }
    }

    fun deleteConversation(id: String) {
        viewModelScope.launch {
            if (activeConversationId.value == id) {
                voiceSessionManager?.stop()
                sendJob?.cancel()
                _uiState.update { it.copy(isSending = false, error = null) }
            }
            chatRepository.deleteConversation(id)
        }
    }

    fun startVoiceSession() {
        val manager = voiceSessionManager ?: return
        sendJob?.cancel()
        _uiState.update {
            it.copy(
                isSending = false,
                error = null,
                micPermissionDeniedBanner = false,
            )
        }
        manager.start(
            callbacks = object : VoiceSessionManager.TurnCallbacks {
                override suspend fun onUserTurnFinalized(
                    turnId: Long,
                    text: String,
                    languageCode: String?,
                ): List<ChatMessage> {
                    val conversationId = ensureActiveConversationId()
                    chatRepository.appendMessage(
                        conversationId = conversationId,
                        role = Role.USER,
                        content = text,
                        status = MessageStatus.COMPLETE,
                    )
                    return chatRepository.getMessagesOnce(conversationId)
                        .filter { it.status != MessageStatus.ERROR }
                }

                override suspend fun onAssistantReplyCompleted(
                    turnId: Long,
                    text: String,
                    reasoning: String?,
                ) {
                    val conversationId = ensureActiveConversationId()
                    chatRepository.appendMessage(
                        conversationId = conversationId,
                        role = Role.ASSISTANT,
                        content = text,
                        status = MessageStatus.COMPLETE,
                        reasoning = reasoning,
                    )
                }

                override suspend fun onAssistantReplyFailed(turnId: Long, error: AppError) {
                    val conversationId = ensureActiveConversationId()
                    chatRepository.appendMessage(
                        conversationId = conversationId,
                        role = Role.ASSISTANT,
                        content = error.toUserMessage(appContext),
                        status = MessageStatus.ERROR,
                    )
                }
            },
        )
    }

    fun stopVoiceSession() {
        voiceSessionManager?.stop()
    }

    fun toggleVoiceOutputMode() {
        val manager = voiceSessionManager ?: return
        val next = if (_uiState.value.voice.outputMode == VoiceOutputMode.NATIVE) {
            VoiceOutputMode.ENGLISH_TRANSLITERATED
        } else {
            VoiceOutputMode.NATIVE
        }
        manager.setOutputModeLive(next)
        viewModelScope.launch {
            settingsRepository.setOutputMode(next)
        }
    }

    fun dismissVoiceBar() {
        val manager = voiceSessionManager ?: return
        if (_uiState.value.voice.state.isActive) {
            manager.stop()
        }
        manager.resetToIdle()
    }

    fun onMicPermissionDenied() {
        _uiState.update { it.copy(micPermissionDeniedBanner = true) }
    }

    fun dismissMicPermissionBanner() {
        _uiState.update { it.copy(micPermissionDeniedBanner = false) }
    }

    override fun onCleared() {
        voiceSessionManager?.stop()
        super.onCleared()
    }

    private suspend fun ensureActiveConversationId(): String {
        activeConversationId.value?.let { return it }
        val created = chatRepository.createConversation()
        activeConversationId.value = created.id
        _uiState.update { it.copy(conversationId = created.id, title = created.title) }
        return created.id
    }

    fun sendMessage() {
        val text = _uiState.value.input.trim()
        if (text.isEmpty() || _uiState.value.isSending) return

        sendJob?.cancel()
        sendJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    input = "",
                    isSending = true,
                    error = null,
                    pendingReasoning = null,
                    pendingToolCalls = emptyList(),
                    activeToolName = null,
                )
            }

            val conversationId = activeConversationId.value ?: run {
                val created = chatRepository.createConversation()
                activeConversationId.value = created.id
                _uiState.update { it.copy(conversationId = created.id, title = created.title) }
                created.id
            }

            chatRepository.appendMessage(
                conversationId = conversationId,
                role = Role.USER,
                content = text,
                status = MessageStatus.COMPLETE,
            )

            runCompletion(conversationId = conversationId, replacingMessageId = null)
        }
    }

    fun retryMessage(failedMessageId: String) {
        val conversationId = activeConversationId.value ?: return
        if (_uiState.value.isSending) return

        sendJob?.cancel()
        sendJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSending = true,
                    error = null,
                    pendingReasoning = null,
                    pendingToolCalls = emptyList(),
                    activeToolName = null,
                )
            }
            runCompletion(conversationId = conversationId, replacingMessageId = failedMessageId)
        }
    }

    private suspend fun runCompletion(conversationId: String, replacingMessageId: String?) {
        val history = chatRepository.getMessagesOnce(conversationId)
            .filter { it.status != MessageStatus.ERROR && it.id != replacingMessageId }

        var targetMessageId: String? = replacingMessageId
        val streamBuffer = StringBuilder()
        var currentReasoning: String? = null
        val liveToolCalls = mutableListOf<ToolCallRecord>()

        chatService.send(history).collect { event ->
            when (event) {
                ChatEvent.Started -> Unit
                is ChatEvent.Thinking -> {
                    currentReasoning = event.text
                    _uiState.update { it.copy(pendingReasoning = event.text) }
                }
                is ChatEvent.ToolCallStarted -> {
                    _uiState.update { it.copy(activeToolName = event.toolName) }
                }
                is ChatEvent.ToolCallCompleted -> {
                    liveToolCalls += event.record
                    _uiState.update {
                        it.copy(
                            pendingToolCalls = liveToolCalls.toList(),
                            activeToolName = null,
                        )
                    }
                }
                is ChatEvent.Delta -> {
                    streamBuffer.append(event.text)
                    val content = streamBuffer.toString()
                    val id = targetMessageId
                    if (id == null) {
                        val created = chatRepository.appendMessage(
                            conversationId = conversationId,
                            role = Role.ASSISTANT,
                            content = content,
                            status = MessageStatus.STREAMING,
                            reasoning = currentReasoning,
                            toolCalls = liveToolCalls.toList(),
                        )
                        targetMessageId = created.id
                    } else {
                        chatRepository.updateMessage(
                            conversationId = conversationId,
                            id = id,
                            content = content,
                            status = MessageStatus.STREAMING,
                            reasoning = currentReasoning,
                            toolCalls = liveToolCalls.toList(),
                        )
                    }
                }
                is ChatEvent.Completed -> {
                    val id = targetMessageId
                    val finalReasoning = event.reasoning ?: currentReasoning
                    val finalToolCalls = if (event.toolCalls.isNotEmpty()) event.toolCalls else liveToolCalls.toList()
                    if (id == null) {
                        chatRepository.appendMessage(
                            conversationId = conversationId,
                            role = Role.ASSISTANT,
                            content = event.text,
                            status = MessageStatus.COMPLETE,
                            reasoning = finalReasoning,
                            toolCalls = finalToolCalls,
                        )
                    } else {
                        chatRepository.updateMessage(
                            conversationId = conversationId,
                            id = id,
                            content = event.text,
                            status = MessageStatus.COMPLETE,
                            reasoning = finalReasoning,
                            toolCalls = finalToolCalls,
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isSending = false,
                            error = null,
                            pendingReasoning = null,
                            pendingToolCalls = emptyList(),
                            activeToolName = null,
                        )
                    }
                }
                is ChatEvent.Failed -> {
                    val errorText = event.error.toUserMessage(appContext)
                    val id = targetMessageId
                    val finalReasoning = event.reasoning ?: currentReasoning
                    val finalToolCalls = if (event.toolCalls.isNotEmpty()) event.toolCalls else liveToolCalls.toList()
                    if (id == null) {
                        chatRepository.appendMessage(
                            conversationId = conversationId,
                            role = Role.ASSISTANT,
                            content = errorText,
                            status = MessageStatus.ERROR,
                            reasoning = finalReasoning,
                            toolCalls = finalToolCalls,
                        )
                    } else {
                        chatRepository.updateMessage(
                            conversationId = conversationId,
                            id = id,
                            content = errorText,
                            status = MessageStatus.ERROR,
                            reasoning = finalReasoning,
                            toolCalls = finalToolCalls,
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isSending = false,
                            error = event.error,
                            pendingReasoning = null,
                            pendingToolCalls = emptyList(),
                            activeToolName = null,
                        )
                    }
                }
            }
        }
    }

    class Factory(
        private val context: Context,
        private val chatRepository: ChatRepository,
        private val settingsRepository: SettingsRepository,
        private val chatService: ChatService,
        private val voiceSessionManager: VoiceSessionManager? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ChatViewModel(
                context.applicationContext,
                chatRepository,
                settingsRepository,
                chatService,
                voiceSessionManager,
            ) as T
    }
}
