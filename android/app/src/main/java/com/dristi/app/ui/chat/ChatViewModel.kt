package com.dristi.app.ui.chat

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.toUserMessage
import com.dristi.app.data.chat.AttachmentRouteDecision
import com.dristi.app.data.chat.AttachmentRouteMode
import com.dristi.app.data.chat.AttachmentRouter
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.chat.ChatModelCatalog
import com.dristi.app.data.chat.ChatModelOption
import com.dristi.app.data.chat.ChatRepository
import com.dristi.app.data.chat.Conversation
import com.dristi.app.data.chat.ConversationVoiceSettingsEntity
import com.dristi.app.data.chat.MessageAttachment
import com.dristi.app.data.chat.MessageStatus
import com.dristi.app.data.chat.Role
import com.dristi.app.data.chat.ToolCallRecord
import com.dristi.app.data.documents.DocumentEntity
import com.dristi.app.data.documents.DocumentRepository
import com.dristi.app.data.documents.DocumentSource
import com.dristi.app.data.documents.DocumentStatus
import com.dristi.app.data.notes.NoteEntity
import com.dristi.app.data.notes.NoteRepository
import com.dristi.app.data.scheduler.DeviceItemEntity
import com.dristi.app.data.scheduler.OfflineTaskEntity
import com.dristi.app.data.scheduler.ScheduledTaskEntity
import com.dristi.app.data.scheduler.TaskRepository
import com.dristi.app.data.settings.SettingsRepository
import com.dristi.app.data.settings.VoiceSettings
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.domain.chat.ChatEvent
import com.dristi.app.domain.chat.ChatService
import com.dristi.app.domain.lively.SttEngine
import com.dristi.app.domain.tools.ActiveConversationElement
import com.dristi.app.domain.voice.SpeakPlaybackController
import com.dristi.app.domain.voice.VoiceSettingsResolver
import com.dristi.app.platform.documents.DocumentPreprocessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ChatUiState(
    val conversationId: String? = null,
    val title: String = ChatRepository.DEFAULT_TITLE,
    val messages: List<ChatMessage> = emptyList(),
    val conversations: List<Conversation> = emptyList(),
    val input: String = "",
    val isSending: Boolean = false,
    val isSpeaking: Boolean = false,
    val replyToMessage: ChatMessage? = null,
    val hasApiKey: Boolean = false,
    val languageCode: String = SettingsRepository.DEFAULT_LANGUAGE,
    val sttEngine: SttEngine = SttEngine.ANDROID_ON_DEVICE,
    val isDictating: Boolean = false,
    val dictationError: String? = null,
    val error: AppError? = null,
    val pendingReasoning: String? = null,
    val pendingToolCalls: List<ToolCallRecord> = emptyList(),
    val activeToolName: String? = null,
    val micPermissionDeniedBanner: Boolean = false,
    val attachedDocument: DocumentEntity? = null,
    val isAttachingDocument: Boolean = false,
    val attachmentRouteMode: AttachmentRouteMode = AttachmentRouteMode.AUTO,
    val chatDocuments: List<DocumentEntity> = emptyList(),
    val chatScheduledTasks: List<ScheduledTaskEntity> = emptyList(),
    val chatOfflineTasks: List<OfflineTaskEntity> = emptyList(),
    val chatDeviceItems: List<DeviceItemEntity> = emptyList(),
    val chatNotes: List<NoteEntity> = emptyList(),
    val globalVoiceSettings: VoiceSettings = VoiceSettings(),
    val chatVoiceOverride: ConversationVoiceSettingsEntity? = null,
    val defaultModel: String = SettingsRepository.DEFAULT_MODEL,
    val pendingChatModelOverride: String? = null,
    val availableModels: List<ChatModelOption> = ChatModelCatalog.CURATED_MODELS,
    val isLoadingModels: Boolean = false,
) {
    val effectiveVoiceSettings: VoiceSettings
        get() = VoiceSettingsResolver.merge(globalVoiceSettings, chatVoiceOverride)

    val activeModel: String
        get() = chatVoiceOverride?.chatModel?.takeIf { it.isNotBlank() }
            ?: pendingChatModelOverride?.takeIf { it.isNotBlank() }
            ?: defaultModel

    val isModelOverridden: Boolean
        get() = !chatVoiceOverride?.chatModel.isNullOrBlank() ||
            !pendingChatModelOverride.isNullOrBlank()

    val activeModelSupportsVision: Boolean
        get() = ChatModelCatalog.supportsVision(activeModel)

    val activeAttachmentRouteDecision: AttachmentRouteDecision?
        get() {
            val doc = attachedDocument ?: return null
            val alreadyParsed = !doc.markdown.isNullOrBlank()
            return AttachmentRouter.resolve(
                title = doc.title,
                mimeType = doc.mimeType,
                modelSupportsVision = activeModelSupportsVision,
                routeMode = attachmentRouteMode,
                alreadyParsedWithDocAi = alreadyParsed,
                promptText = input,
            )
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val appContext: Context,
    private val chatRepository: ChatRepository,
    private val settingsRepository: SettingsRepository,
    private val chatService: ChatService,
    private val documentRepository: DocumentRepository? = null,
    private val documentPreprocessor: DocumentPreprocessor? = null,
    private val taskRepository: TaskRepository? = null,
    private val noteRepository: NoteRepository? = null,
    private val translationProvider: com.dristi.app.domain.translate.TranslationProvider? = null,
    private val speakPlaybackController: SpeakPlaybackController? = null,
) : ViewModel() {

    private val activeConversationId = MutableStateFlow<String?>(null)
    private var initialLoadDone = false
    private var sendJob: Job? = null

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.hasApiKey.collectLatest { hasKey ->
                _uiState.update { it.copy(hasApiKey = hasKey) }
            }
        }

        viewModelScope.launch {
            settingsRepository.languageCode.collectLatest { code ->
                _uiState.update { it.copy(languageCode = code) }
            }
        }

        viewModelScope.launch {
            settingsRepository.sttEngine.collectLatest { engine ->
                _uiState.update { it.copy(sttEngine = engine) }
            }
        }

        viewModelScope.launch {
            settingsRepository.voiceSettings.collectLatest { voice ->
                _uiState.update { it.copy(globalVoiceSettings = voice) }
            }
        }

        viewModelScope.launch {
            settingsRepository.model.collectLatest { configuredModel ->
                val clean = configuredModel.trim().ifEmpty { SettingsRepository.DEFAULT_MODEL }
                _uiState.update { state ->
                    state.copy(
                        defaultModel = clean,
                        availableModels = ChatModelCatalog.mergeOptions(
                            defaultModelId = clean,
                            remoteIds = state.availableModels.map { it.id },
                        ),
                    )
                }
            }
        }

        speakPlaybackController?.let { controller ->
            viewModelScope.launch {
                controller.isSpeaking.collectLatest { speaking ->
                    _uiState.update { it.copy(isSpeaking = speaking) }
                }
            }
        }

        viewModelScope.launch {
            activeConversationId
                .flatMapLatest { id ->
                    if (id == null) flowOf(null) else chatRepository.observeVoiceSettings(id)
                }
                .collectLatest { override ->
                    _uiState.update { it.copy(chatVoiceOverride = override) }
                }
        }

        if (documentRepository != null) {
            viewModelScope.launch {
                activeConversationId
                    .flatMapLatest { id ->
                        if (id == null) flowOf(emptyList()) else documentRepository.observeByConversation(id)
                    }
                    .collectLatest { docs ->
                        _uiState.update { it.copy(chatDocuments = docs) }
                    }
            }
        }

        if (taskRepository != null) {
            viewModelScope.launch {
                activeConversationId
                    .flatMapLatest { id ->
                        if (id == null) flowOf(emptyList()) else taskRepository.observeScheduledTasksByConversation(id)
                    }
                    .collectLatest { list ->
                        _uiState.update { it.copy(chatScheduledTasks = list) }
                    }
            }
            viewModelScope.launch {
                activeConversationId
                    .flatMapLatest { id ->
                        if (id == null) flowOf(emptyList()) else taskRepository.observeOfflineTasksByConversation(id)
                    }
                    .collectLatest { list ->
                        _uiState.update { it.copy(chatOfflineTasks = list) }
                    }
            }
            viewModelScope.launch {
                activeConversationId
                    .flatMapLatest { id ->
                        if (id == null) flowOf(emptyList()) else taskRepository.observeDeviceItemsByConversation(id)
                    }
                    .collectLatest { list ->
                        _uiState.update { it.copy(chatDeviceItems = list) }
                    }
            }
        }

        if (noteRepository != null) {
            viewModelScope.launch {
                activeConversationId
                    .flatMapLatest { id ->
                        if (id == null) flowOf(emptyList()) else noteRepository.observeByConversation(id)
                    }
                    .collectLatest { list ->
                        _uiState.update { it.copy(chatNotes = list) }
                    }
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
    }

    fun onInputChange(value: String) {
        _uiState.update { it.copy(input = value) }
    }

    fun onSuggestionSelected(text: String) {
        _uiState.update { it.copy(input = text) }
    }

    fun selectSttEngine(engine: SttEngine) {
        _uiState.update { it.copy(sttEngine = engine, dictationError = null) }
        viewModelScope.launch {
            settingsRepository.setSttEngine(engine)
        }
    }

    fun setDictating(active: Boolean) {
        _uiState.update {
            it.copy(
                isDictating = active,
                dictationError = if (active) null else it.dictationError,
                micPermissionDeniedBanner = if (active) false else it.micPermissionDeniedBanner,
            )
        }
    }

    fun onDictationResult(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        _uiState.update { state ->
            val current = state.input.trimEnd()
            val updated = if (current.isEmpty()) cleaned else "$current $cleaned"
            state.copy(
                input = updated,
                dictationError = null,
            )
        }
    }

    fun onDictationError(message: String) {
        _uiState.update { it.copy(dictationError = message, isDictating = false) }
    }

    fun dismissDictationError() {
        _uiState.update { it.copy(dictationError = null) }
    }

    fun setChatVoiceLanguage(languageCode: String, lock: Boolean?) {
        val convId = activeConversationId.value ?: return
        val isAuto = languageCode.equals(SarvamVoiceConfig.STT_LANGUAGE_AUTO, ignoreCase = true)
        val canonical = if (isAuto) null else SarvamVoiceConfig.normalizeLanguageCode(languageCode)
        viewModelScope.launch {
            chatRepository.updateVoiceSettings(convId) { current ->
                current.copy(
                    languageCode = if (isAuto) current.languageCode else canonical,
                    languageLocked = lock ?: if (isAuto) false else current.languageLocked,
                )
            }
        }
    }

    fun setChatVoiceLanguageLocked(locked: Boolean) {
        val convId = activeConversationId.value ?: return
        viewModelScope.launch {
            chatRepository.updateVoiceSettings(convId) { current ->
                current.copy(languageLocked = locked)
            }
        }
    }

    fun setChatVoiceModel(modelId: String) {
        val convId = activeConversationId.value ?: return
        val model = SarvamVoiceConfig.SUPPORTED_TTS_MODELS.firstOrNull { it.id == modelId } ?: return
        val resolvedSpeaker = SarvamVoiceConfig.pickSpeakerForLanguage(
            modelId = model.id,
            languageCode = _uiState.value.effectiveVoiceSettings.languageCode,
            currentSpeakerId = null,
        ).id
        viewModelScope.launch {
            chatRepository.updateVoiceSettings(convId) { current ->
                current.copy(
                    ttsModel = model.id,
                    ttsSpeaker = resolvedSpeaker,
                )
            }
        }
    }

    fun setChatVoiceSpeaker(speakerId: String) {
        val convId = activeConversationId.value ?: return
        val effectiveModel = _uiState.value.effectiveVoiceSettings.ttsModel
        if (!SarvamVoiceConfig.isSpeakerCompatibleWithModel(effectiveModel, speakerId)) return
        viewModelScope.launch {
            chatRepository.updateVoiceSettings(convId) { current ->
                current.copy(ttsSpeaker = speakerId.trim())
            }
        }
    }

    fun resetChatVoiceSettings() {
        val convId = activeConversationId.value ?: return
        viewModelScope.launch {
            chatRepository.clearVoiceSettings(convId)
        }
    }

    fun selectChatModel(modelId: String?) {
        val cleaned = modelId?.trim()?.takeIf { it.isNotEmpty() }
        val normalized = if (cleaned == null || cleaned == _uiState.value.defaultModel) null else cleaned
        val convId = activeConversationId.value
        if (convId == null) {
            _uiState.update { it.copy(pendingChatModelOverride = normalized) }
            return
        }
        viewModelScope.launch {
            chatRepository.updateVoiceSettings(convId) { current ->
                current.copy(chatModel = normalized)
            }
        }
    }

    fun refreshAvailableModels() {
        if (_uiState.value.isLoadingModels) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingModels = true) }
            val api = runCatching { settingsRepository.apiSettings.first() }.getOrNull()
            val remote = if (api != null && api.apiKey.isNotBlank()) {
                ChatModelCatalog.fetchRemoteModelIds(api.endpointUrl, api.apiKey)
            } else {
                emptyList()
            }
            _uiState.update { state ->
                state.copy(
                    isLoadingModels = false,
                    availableModels = ChatModelCatalog.mergeOptions(
                        defaultModelId = state.defaultModel,
                        remoteIds = remote,
                    ),
                )
            }
        }
    }

    fun startNewChat() {
        sendJob?.cancel()
        speakPlaybackController?.stop()
        activeConversationId.value = null
        _uiState.update {
            it.copy(
                conversationId = null,
                title = ChatRepository.DEFAULT_TITLE,
                messages = emptyList(),
                input = "",
                isSending = false,
                replyToMessage = null,
                attachedDocument = null,
                attachmentRouteMode = AttachmentRouteMode.AUTO,
                pendingChatModelOverride = null,
                error = null,
                pendingReasoning = null,
                pendingToolCalls = emptyList(),
                activeToolName = null,
            )
        }
    }

    fun selectConversation(id: String) {
        if (id == activeConversationId.value) return
        sendJob?.cancel()
        speakPlaybackController?.stop()
        val match = _uiState.value.conversations.find { it.id == id }
        activeConversationId.value = id
        _uiState.update {
            it.copy(
                conversationId = id,
                title = match?.title ?: ChatRepository.DEFAULT_TITLE,
                isSending = false,
                replyToMessage = null,
                attachedDocument = null,
                attachmentRouteMode = AttachmentRouteMode.AUTO,
                pendingChatModelOverride = null,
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
                sendJob?.cancel()
                speakPlaybackController?.stop()
                _uiState.update { it.copy(isSending = false, replyToMessage = null, error = null) }
            }
            chatRepository.deleteConversation(id)
        }
    }

    fun stopGeneration() {
        sendJob?.cancel()
        sendJob = null
        speakPlaybackController?.stop()
        _uiState.update {
            it.copy(
                isSending = false,
                pendingReasoning = null,
                pendingToolCalls = emptyList(),
                activeToolName = null,
            )
        }
    }

    fun stopSpeaking() {
        speakPlaybackController?.stop()
    }

    fun setReplyTarget(message: ChatMessage) {
        _uiState.update { it.copy(replyToMessage = message) }
    }

    fun clearReplyTarget() {
        _uiState.update { it.copy(replyToMessage = null) }
    }

    fun onMicPermissionDenied() {
        _uiState.update { it.copy(micPermissionDeniedBanner = true, isDictating = false) }
    }

    fun dismissMicPermissionBanner() {
        _uiState.update { it.copy(micPermissionDeniedBanner = false) }
    }

    fun setAttachmentRouteMode(mode: AttachmentRouteMode) {
        _uiState.update { it.copy(attachmentRouteMode = mode, dictationError = null) }
    }

    fun attachDocumentById(id: String) {
        val repo = documentRepository ?: return
        viewModelScope.launch {
            val doc = withContext(Dispatchers.IO) { repo.getById(id) }
            if (doc != null) {
                val defaultMode = if (!doc.markdown.isNullOrBlank() && AttachmentRouter.isImage(doc.title, doc.mimeType)) {
                    AttachmentRouteMode.DOCUMENT_AI
                } else {
                    AttachmentRouteMode.AUTO
                }
                _uiState.update {
                    it.copy(
                        attachedDocument = doc,
                        attachmentRouteMode = defaultMode,
                        dictationError = null,
                    )
                }
            }
        }
    }

    fun attachDocumentFromUri(uri: Uri, forceDocumentAi: Boolean = false) {
        val repo = documentRepository ?: return
        val preprocessor = documentPreprocessor ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isAttachingDocument = true, dictationError = null) }
            val conversationId = activeConversationId.value ?: run {
                val created = chatRepository.createConversation()
                val pendingModel = _uiState.value.pendingChatModelOverride
                if (!pendingModel.isNullOrBlank()) {
                    chatRepository.updateVoiceSettings(created.id) { it.copy(chatModel = pendingModel) }
                }
                activeConversationId.value = created.id
                _uiState.update {
                    it.copy(
                        conversationId = created.id,
                        title = created.title,
                        pendingChatModelOverride = null,
                    )
                }
                created.id
            }
            val effectiveMode = if (forceDocumentAi) {
                AttachmentRouteMode.DOCUMENT_AI
            } else {
                _uiState.value.attachmentRouteMode
            }
            val modelSupportsVision = _uiState.value.activeModelSupportsVision
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val prepared = preprocessor.prepareFromUri(uri)
                    val decision = AttachmentRouter.resolve(
                        title = prepared.title,
                        mimeType = prepared.mimeType,
                        modelSupportsVision = modelSupportsVision,
                        routeMode = effectiveMode,
                        alreadyParsedWithDocAi = false,
                        promptText = _uiState.value.input,
                    )
                    when (decision) {
                        AttachmentRouteDecision.SEND_DIRECT_VISION,
                        AttachmentRouteDecision.NEEDS_VISION_OR_DOC_AI,
                        -> repo.registerLocalDocument(
                            title = prepared.title,
                            file = prepared.file,
                            mimeType = prepared.mimeType,
                            source = DocumentSource.PICKER,
                            conversationId = conversationId,
                        )
                        AttachmentRouteDecision.READ_LOCAL_TEXT -> repo.ingestAndParse(
                            title = prepared.title,
                            file = prepared.file,
                            mimeType = prepared.mimeType,
                            source = DocumentSource.PICKER,
                            conversationId = conversationId,
                        )
                        AttachmentRouteDecision.PARSE_WITH_DOCUMENT_AI -> {
                            if (forceDocumentAi && AttachmentRouter.isLocalText(prepared.title, prepared.mimeType)) {
                                val registered = repo.registerLocalDocument(
                                    title = prepared.title,
                                    file = prepared.file,
                                    mimeType = prepared.mimeType,
                                    source = DocumentSource.PICKER,
                                    conversationId = conversationId,
                                )
                                repo.parseWithDocumentAi(registered.id) ?: registered
                            } else {
                                repo.ingestAndParse(
                                    title = prepared.title,
                                    file = prepared.file,
                                    mimeType = prepared.mimeType,
                                    source = DocumentSource.PICKER,
                                    conversationId = conversationId,
                                )
                            }
                        }
                    }
                }
            }
            result.onSuccess { doc ->
                if (doc.statusEnum() == DocumentStatus.FAILED) {
                    _uiState.update {
                        it.copy(
                            attachedDocument = null,
                            isAttachingDocument = false,
                            dictationError = doc.error ?: "Failed to parse document",
                        )
                    }
                } else {
                    val resolvedMode = if (forceDocumentAi) {
                        AttachmentRouteMode.DOCUMENT_AI
                    } else if (!doc.markdown.isNullOrBlank() && AttachmentRouter.isImage(doc.title, doc.mimeType)) {
                        AttachmentRouteMode.DOCUMENT_AI
                    } else {
                        _uiState.value.attachmentRouteMode
                    }
                    _uiState.update {
                        it.copy(
                            attachedDocument = doc,
                            attachmentRouteMode = resolvedMode,
                            isAttachingDocument = false,
                        )
                    }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isAttachingDocument = false,
                        dictationError = err.message ?: "Failed to attach document",
                    )
                }
            }
        }
    }

    /**
     * Explicitly runs Sarvam Document AI on the currently attached file (for example,
     * when the active model lacks vision or the user wants OCR/layout/markdown extraction).
     */
    fun parseAttachedWithDocumentAi() {
        val doc = _uiState.value.attachedDocument ?: return
        val repo = documentRepository ?: return
        if (_uiState.value.isAttachingDocument) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAttachingDocument = true,
                    attachmentRouteMode = AttachmentRouteMode.DOCUMENT_AI,
                    dictationError = null,
                )
            }
            val parsed = withContext(Dispatchers.IO) { repo.parseWithDocumentAi(doc.id) }
            if (parsed == null) {
                _uiState.update {
                    it.copy(
                        isAttachingDocument = false,
                        dictationError = "Attached file is no longer available",
                    )
                }
            } else if (parsed.statusEnum() == DocumentStatus.FAILED) {
                _uiState.update {
                    it.copy(
                        attachedDocument = doc,
                        isAttachingDocument = false,
                        attachmentRouteMode = AttachmentRouteMode.AUTO,
                        dictationError = parsed.error ?: "Sarvam Document AI failed",
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        attachedDocument = parsed,
                        attachmentRouteMode = AttachmentRouteMode.DOCUMENT_AI,
                        isAttachingDocument = false,
                    )
                }
            }
        }
    }

    fun clearAttachedDocument() {
        _uiState.update {
            it.copy(
                attachedDocument = null,
                attachmentRouteMode = AttachmentRouteMode.AUTO,
            )
        }
    }

    fun deleteChatDocument(id: String) {
        val repo = documentRepository ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.deleteDocument(id) }
            if (_uiState.value.attachedDocument?.id == id) {
                _uiState.update {
                    it.copy(
                        attachedDocument = null,
                        attachmentRouteMode = AttachmentRouteMode.AUTO,
                    )
                }
            }
        }
    }

    fun sendMessage() {
        val text = _uiState.value.input.trim()
        val attachedDoc = _uiState.value.attachedDocument
        val currentMode = _uiState.value.attachmentRouteMode
        val modelSupportsVision = _uiState.value.activeModelSupportsVision
        if ((text.isEmpty() && attachedDoc == null) || _uiState.value.isSending || _uiState.value.isAttachingDocument) return

        val displayUserText = text.ifEmpty { "Please inspect the attached file." }
        val decision = attachedDoc?.let {
            AttachmentRouter.resolve(
                title = it.title,
                mimeType = it.mimeType,
                modelSupportsVision = modelSupportsVision,
                routeMode = currentMode,
                alreadyParsedWithDocAi = !it.markdown.isNullOrBlank(),
                promptText = displayUserText,
            )
        }
        if (decision == AttachmentRouteDecision.NEEDS_VISION_OR_DOC_AI) {
            _uiState.update {
                it.copy(
                    dictationError = "${it.activeModel} doesn't support images. Tap \"Use Doc AI\" or switch to a Vision model.",
                )
            }
            return
        }

        val replyTarget = _uiState.value.replyToMessage
        val outgoingText = formatMessageWithReply(replyTarget, displayUserText)
        val attachment = attachedDoc?.let {
            MessageAttachment(
                id = it.id,
                title = it.title,
                mimeType = it.mimeType,
                localPath = it.localPath,
            )
        }

        sendJob?.cancel()
        sendJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    input = "",
                    replyToMessage = null,
                    attachedDocument = null,
                    attachmentRouteMode = AttachmentRouteMode.AUTO,
                    isSending = true,
                    error = null,
                    dictationError = null,
                    pendingReasoning = null,
                    pendingToolCalls = emptyList(),
                    activeToolName = null,
                )
            }

            val conversationId = activeConversationId.value ?: run {
                val created = chatRepository.createConversation()
                val pendingModel = _uiState.value.pendingChatModelOverride
                if (!pendingModel.isNullOrBlank()) {
                    chatRepository.updateVoiceSettings(created.id) { it.copy(chatModel = pendingModel) }
                }
                activeConversationId.value = created.id
                _uiState.update {
                    it.copy(
                        conversationId = created.id,
                        title = created.title,
                        pendingChatModelOverride = null,
                    )
                }
                created.id
            }

            // If user explicitly asked for Document AI on an unparsed image/text file, parse it now.
            val resolvedDoc = if (
                attachedDoc != null &&
                decision == AttachmentRouteDecision.PARSE_WITH_DOCUMENT_AI &&
                attachedDoc.markdown.isNullOrBlank() &&
                documentRepository != null
            ) {
                val parsed = withContext(Dispatchers.IO) { documentRepository.parseWithDocumentAi(attachedDoc.id) }
                if (parsed == null || parsed.statusEnum() == DocumentStatus.FAILED) {
                    _uiState.update {
                        it.copy(
                            isSending = false,
                            attachedDocument = attachedDoc,
                            input = text,
                            attachmentRouteMode = currentMode,
                            dictationError = parsed?.error ?: "Sarvam Document AI failed to parse attachment.",
                        )
                    }
                    return@launch
                }
                parsed
            } else {
                attachedDoc
            }

            chatRepository.appendMessage(
                conversationId = conversationId,
                role = Role.USER,
                content = outgoingText,
                status = MessageStatus.COMPLETE,
                attachment = attachment,
            )

            runCompletion(
                conversationId = conversationId,
                replacingMessageId = null,
                overrideAttachedDoc = resolvedDoc,
                routeMode = currentMode,
            )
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
            runCompletion(
                conversationId = conversationId,
                replacingMessageId = failedMessageId,
                overrideAttachedDoc = null,
            )
        }
    }

    private suspend fun runCompletion(
        conversationId: String,
        replacingMessageId: String?,
        overrideAttachedDoc: DocumentEntity?,
        routeMode: AttachmentRouteMode = AttachmentRouteMode.AUTO,
    ) {
        val rawHistory = chatRepository.getMessagesOnce(conversationId)
            .filter { it.status != MessageStatus.ERROR && it.id != replacingMessageId }

        val attachedDoc = overrideAttachedDoc ?: run {
            val lastUserAttachmentId = rawHistory.lastOrNull { it.role == Role.USER }?.attachment?.id
            if (!lastUserAttachmentId.isNullOrBlank() && documentRepository != null) {
                withContext(Dispatchers.IO) { documentRepository.getById(lastUserAttachmentId) }
            } else {
                null
            }
        }
        val docMarkdown = attachedDoc?.markdown?.takeIf { it.isNotBlank() }?.take(MAX_DOC_CONTEXT_CHARS)
        val isImageDoc = attachedDoc != null && AttachmentRouter.isImage(attachedDoc.title, attachedDoc.mimeType)
        val useDirectVision = attachedDoc != null &&
            isImageDoc &&
            _uiState.value.activeModelSupportsVision &&
            (docMarkdown == null || routeMode == AttachmentRouteMode.DIRECT_VISION)

        val history = if (attachedDoc != null && rawHistory.isNotEmpty()) {
            val lastIdx = rawHistory.indexOfLast { it.role == Role.USER }
            if (lastIdx >= 0) {
                val target = rawHistory[lastIdx]
                val updated = if (useDirectVision) {
                    val dataUrl = attachedDoc.localPath?.let { path ->
                        withContext(Dispatchers.IO) {
                            AttachmentRouter.encodeImageFileToDataUrl(java.io.File(path), attachedDoc.mimeType)
                        }
                    }
                    if (!dataUrl.isNullOrBlank()) {
                        target.copy(imageDataUrls = listOf(dataUrl))
                    } else {
                        target
                    }
                } else if (docMarkdown != null) {
                    val augmented = buildString {
                        append("[Attached document: ")
                        append(attachedDoc.title)
                        append("]\n")
                        append(docMarkdown)
                        append("\n\n---\nUser question:\n")
                        append(target.text)
                    }
                    target.copy(text = augmented)
                } else {
                    target
                }
                rawHistory.toMutableList().apply { this[lastIdx] = updated }
            } else {
                rawHistory
            }
        } else {
            rawHistory
        }

        var targetMessageId: String? = replacingMessageId
        val streamBuffer = StringBuilder()
        var currentReasoning: String? = null
        val liveToolCalls = mutableListOf<ToolCallRecord>()

        withContext(ActiveConversationElement(conversationId)) {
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
    }

    fun translateMessage(messageId: String, targetLanguageCode: String) {
        val provider = translationProvider ?: return
        val message = _uiState.value.messages.firstOrNull { it.id == messageId } ?: return
        viewModelScope.launch {
            val apiKey = settingsRepository.apiKey.first().trim()
            if (apiKey.isEmpty()) {
                _uiState.update { it.copy(error = AppError.MissingKey) }
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                provider.translate(
                    apiKey = apiKey,
                    text = message.text,
                    targetLanguageCode = targetLanguageCode,
                )
            }
            when (result) {
                is com.dristi.app.core.error.AppResult.Success -> {
                    chatRepository.saveMessageTranslation(
                        messageId = messageId,
                        translatedText = result.value.translatedText,
                        translatedLanguage = targetLanguageCode,
                    )
                }
                is com.dristi.app.core.error.AppResult.Failure -> {
                    _uiState.update { it.copy(error = result.error) }
                }
            }
        }
    }

    class Factory(
        private val context: Context,
        private val chatRepository: ChatRepository,
        private val settingsRepository: SettingsRepository,
        private val chatService: ChatService,
        private val documentRepository: DocumentRepository? = null,
        private val documentPreprocessor: DocumentPreprocessor? = null,
        private val taskRepository: TaskRepository? = null,
        private val noteRepository: NoteRepository? = null,
        private val translationProvider: com.dristi.app.domain.translate.TranslationProvider? = null,
        private val speakPlaybackController: SpeakPlaybackController? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ChatViewModel(
                context.applicationContext,
                chatRepository,
                settingsRepository,
                chatService,
                documentRepository,
                documentPreprocessor,
                taskRepository,
                noteRepository,
                translationProvider,
                speakPlaybackController,
            ) as T
    }

    companion object {
        private const val MAX_DOC_CONTEXT_CHARS = 12_000
        const val MAX_REPLY_SNIPPET_CHARS = 120

        internal fun formatMessageWithReply(replyTo: ChatMessage?, userText: String): String {
            val cleaned = userText.trim()
            val targetText = replyTo?.text
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return cleaned
            val snippet = if (targetText.length > MAX_REPLY_SNIPPET_CHARS) {
                targetText.take(MAX_REPLY_SNIPPET_CHARS - 1).trimEnd() + "…"
            } else {
                targetText
            }
            return "> \"$snippet\"\n\n$cleaned"
        }
    }
}
