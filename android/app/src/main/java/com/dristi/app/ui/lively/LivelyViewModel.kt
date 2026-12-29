package com.dristi.app.ui.lively

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.core.error.toUserMessage
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.chat.ChatRepository
import com.dristi.app.data.chat.MessageStatus
import com.dristi.app.data.chat.Role
import com.dristi.app.data.chat.ToolCallRecord
import com.dristi.app.data.chat.ToolCallStatus
import com.dristi.app.data.settings.SettingsRepository
import com.dristi.app.data.vision.SarvamVisionClient
import com.dristi.app.data.vision.VisionModel
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.domain.lively.LivelyAiMode
import com.dristi.app.domain.vision.CapturedVisualFrame
import com.dristi.app.domain.vision.LivePerceptionGate
import com.dristi.app.domain.vision.VisionContextHolder
import com.dristi.app.domain.vision.VisualSource
import com.dristi.app.domain.voice.VoiceSessionManager
import com.dristi.app.domain.voice.VoiceSessionSnapshot
import com.dristi.app.domain.voice.VoiceSessionState
import com.dristi.app.domain.voice.VoiceSettingsResolver
import com.dristi.app.platform.audio.LocalVoicePreviewPlayer
import com.dristi.app.platform.vision.EncodedVisionFrame
import com.dristi.app.platform.vision.ScreenCaptureManager
import com.dristi.app.platform.vision.VisionFrameEncoder
import com.dristi.app.platform.vision.VisionProjectionService
import com.dristi.app.platform.voice.LivelyVoiceService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class LivelyMediaMode {
    VOICE,
    CAMERA,
    SCREEN,
    PHOTO,
}

data class LivelyUiState(
    val voice: VoiceSessionSnapshot = VoiceSessionSnapshot(),
    val liveTextEnabled: Boolean = true,
    val videoEnabled: Boolean = false,
    val mediaMode: LivelyMediaMode = LivelyMediaMode.VOICE,
    val lensFacing: Int = CameraCharacteristics.LENS_FACING_BACK,
    val visionModel: VisionModel = VisionModel.GEMMA4,
    val visionPrompt: String = "",
    val isAnalyzingView: Boolean = false,
    val selectedPhotoPreview: Bitmap? = null,
    val photoUsedNotice: Boolean = false,
    val latestScreenPreview: Bitmap? = null,
    val lastCapturedThumbnail: Bitmap? = null,
    val lastVisionLatencyMs: Long? = null,
    val visionError: String? = null,
    val livePerceptionEnabled: Boolean = true,
    val isAutoLooking: Boolean = false,
    val liveSceneSummary: String? = null,
    val showTextInput: Boolean = false,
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
    val clonedVoiceId: String = "",
    val languageCode: String = SettingsRepository.DEFAULT_LANGUAGE,
    val languageLocked: Boolean = false,
    val ttsPace: Float = SarvamVoiceConfig.DEFAULT_TTS_PACE,
    val ttsPitch: Float = SarvamVoiceConfig.DEFAULT_TTS_PITCH,
    val loadingSpeakerId: String? = null,
    val playingSpeakerId: String? = null,
    val previewError: String? = null,
) {
    val activeLanguageCode: String
        get() = when {
            voice.state.isActive && voice.languageLocked ->
                SarvamVoiceConfig.normalizeLanguageCode(voice.effectiveLanguageCode)
            voice.state.isActive && !voice.detectedLanguageCode.isNullOrBlank() ->
                SarvamVoiceConfig.normalizeLanguageCode(voice.detectedLanguageCode)
            else -> SarvamVoiceConfig.normalizeLanguageCode(languageCode)
        }

    val activeLanguageLocked: Boolean
        get() = if (voice.state.isActive) voice.languageLocked else languageLocked

    val activeTtsModel: String
        get() = if (voice.state.isActive) voice.ttsModel else ttsModel

    val activeTtsSpeaker: String
        get() = if (voice.state.isActive) voice.ttsSpeaker else ttsSpeaker
}

@OptIn(ExperimentalCoroutinesApi::class)
class LivelyViewModel(
    private val appContext: Context,
    private val chatRepository: ChatRepository,
    private val settingsRepository: SettingsRepository,
    private val voiceSessionManager: VoiceSessionManager,
    private val localPreviewPlayer: LocalVoicePreviewPlayer? = null,
    private val visionClient: SarvamVisionClient? = null,
    private val screenCaptureManager: ScreenCaptureManager = ScreenCaptureManager(appContext),
    private val visionContextHolder: VisionContextHolder = VisionContextHolder(),
    initialConversationId: String? = null,
    private val onStopExternalSpeech: (() -> Unit)? = null,
) : ViewModel() {

    private val conversationIdFlow = MutableStateFlow(initialConversationId?.takeIf { it.isNotBlank() })
    private val initialScreenActive = screenCaptureManager.isActive
    private val _uiState = MutableStateFlow(
        LivelyUiState(
            conversationId = conversationIdFlow.value,
            videoEnabled = false,
            mediaMode = if (initialScreenActive) LivelyMediaMode.SCREEN else LivelyMediaMode.VOICE,
        ),
    )
    val uiState: StateFlow<LivelyUiState> = _uiState.asStateFlow()

    private var wasSessionActive = false
    private var cameraSnapshotProvider: (() -> Bitmap?)? = null
    private var selectedPhotoFrame: EncodedVisionFrame? = null
    @Volatile
    private var photoUsedInCurrentTurn = false
    private var explicitModeOverride: Boolean = initialScreenActive
    private val livePerceptionGate = LivePerceptionGate()
    private val conversationMutex = Mutex()

    init {
        visionContextHolder.registerFrameProvider {
            val state = _uiState.value
            val frame = captureCurrentFrame(state.mediaMode) ?: return@registerFrameProvider null
            if (state.mediaMode == LivelyMediaMode.PHOTO) {
                photoUsedInCurrentTurn = true
            }
            _uiState.update {
                it.copy(
                    lastCapturedThumbnail = frame.thumbnail,
                    latestScreenPreview = if (state.mediaMode == LivelyMediaMode.SCREEN) frame.thumbnail else it.latestScreenPreview,
                )
            }
            CapturedVisualFrame(
                source = state.mediaMode.toVisualSource(),
                dataUrl = frame.dataUrl,
                model = state.visionModel,
            )
        }
        var lastSyncedSource: VisualSource? = null
        viewModelScope.launch {
            _uiState.collectLatest { state ->
                val newSource = state.mediaMode.toVisualSource()
                visionContextHolder.updateModel(state.visionModel)
                if (newSource != lastSyncedSource) {
                    lastSyncedSource = newSource
                    livePerceptionGate.reset()
                    visionContextHolder.updateSource(newSource)
                    if (newSource != VisualSource.CAMERA && newSource != VisualSource.SCREEN) {
                        visionContextHolder.updateLiveScene(null)
                    }
                    voiceSessionManager.refreshSystemPrompt()
                }
            }
        }
        viewModelScope.launch {
            visionContextHolder.liveSceneSummary.collectLatest { summary ->
                _uiState.update { it.copy(liveSceneSummary = summary) }
            }
        }
        // K4: Debounced, change-gated passive live perception loop (silent context updates only).
        viewModelScope.launch {
            while (true) {
                delay(LIVE_LOOP_POLL_MS)
                runPassivePerceptionTick()
            }
        }
        if (initialScreenActive) {
            viewModelScope.launch {
                val snap = withContext(Dispatchers.IO) { screenCaptureManager.captureSnapshot() }
                if (snap != null) {
                    _uiState.update { it.copy(latestScreenPreview = snap) }
                }
            }
        }
        viewModelScope.launch {
            screenCaptureManager.isActiveFlow.collectLatest { active ->
                _uiState.update { state ->
                    when {
                        !active && state.mediaMode == LivelyMediaMode.SCREEN ->
                            state.copy(
                                mediaMode = LivelyMediaMode.VOICE,
                                videoEnabled = false,
                                latestScreenPreview = null,
                            )
                        active && state.mediaMode == LivelyMediaMode.SCREEN -> state
                        else -> state
                    }
                }
            }
        }
        viewModelScope.launch {
            settingsRepository.hasApiKey.collectLatest { hasKey ->
                _uiState.update { it.copy(hasApiKey = hasKey) }
            }
        }
        viewModelScope.launch {
            combine(
                settingsRepository.voiceSettings,
                conversationIdFlow.flatMapLatest { id ->
                    if (id == null) flowOf(null) else chatRepository.observeVoiceSettings(id)
                },
            ) { global, override ->
                VoiceSettingsResolver.merge(global, override)
            }.collectLatest { effective ->
                _uiState.update { current ->
                    val nextVideo = if (explicitModeOverride) current.videoEnabled else effective.livelyVideoEnabled
                    val nextMode = when {
                        explicitModeOverride -> current.mediaMode
                        effective.livelyVideoEnabled && current.mediaMode == LivelyMediaMode.VOICE -> LivelyMediaMode.CAMERA
                        !effective.livelyVideoEnabled && current.mediaMode == LivelyMediaMode.CAMERA -> LivelyMediaMode.VOICE
                        else -> current.mediaMode
                    }
                    current.copy(
                        liveTextEnabled = effective.livelyLiveTextEnabled,
                        videoEnabled = nextVideo,
                        mediaMode = nextMode,
                        livePerceptionEnabled = effective.livelyLivePerceptionEnabled,
                        visionModel = VisionModel.entries.firstOrNull { it.modelId == effective.livelyVisionModel }
                            ?: VisionModel.GEMMA4,
                        ttsModel = effective.ttsModel,
                        ttsSpeaker = effective.ttsSpeaker,
                        clonedVoiceId = effective.clonedVoiceId,
                        languageCode = effective.languageCode,
                        languageLocked = effective.languageLocked,
                        ttsPace = effective.ttsPace,
                        ttsPitch = effective.ttsPitch,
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
                val isNowActive = snapshot.state.isActive
                if (wasSessionActive && !isNowActive) {
                    LivelyVoiceService.stop(appContext)
                }
                wasSessionActive = isNowActive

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

    fun registerCameraSnapshotProvider(provider: () -> Bitmap?) {
        cameraSnapshotProvider = provider
    }

    private fun buildTurnCallbacks(): VoiceSessionManager.TurnCallbacks =
        object : VoiceSessionManager.TurnCallbacks {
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
                        isAnalyzingView = false,
                    )
                }
                chatRepository.appendMessage(
                    conversationId = conversationId,
                    role = Role.USER,
                    content = text,
                    status = MessageStatus.COMPLETE,
                )
                // Record recent dialogue into VisionContextHolder so `see`/`read_text`
                // receive conversation context for follow-ups ("what did you just see?").
                val history = chatRepository.getMessagesOnce(conversationId)
                    .filter { it.status != MessageStatus.ERROR }
                    .map { msg -> msg.copy(reasoning = null, toolCalls = emptyList()) }
                visionContextHolder.setRecentTurns(
                    history.takeLast(6).map { msg ->
                        val roleLabel = if (msg.role == Role.USER) "User" else "Assistant"
                        "$roleLabel: ${msg.text}"
                    },
                )
                return history
            }

            override fun currentConversationId(): String? = _uiState.value.conversationId

            override fun onLanguageChanged(code: String, locked: Boolean) {
                val canonical = SarvamVoiceConfig.normalizeLanguageCode(code)
                _uiState.update {
                    it.copy(
                        languageCode = canonical,
                        languageLocked = locked,
                    )
                }
                val convId = _uiState.value.conversationId
                viewModelScope.launch {
                    if (!convId.isNullOrBlank()) {
                        chatRepository.updateVoiceSettings(convId) { current ->
                            current.copy(
                                languageCode = canonical,
                                languageLocked = locked,
                            )
                        }
                    } else {
                        if (SarvamVoiceConfig.isSupportedLanguageCode(canonical)) {
                            settingsRepository.setLanguage(canonical)
                        }
                        settingsRepository.setLanguageLocked(locked)
                    }
                }
            }

            override suspend fun onAssistantReplyCompleted(
                turnId: Long,
                text: String,
                reasoning: String?,
                toolCalls: List<ToolCallRecord>,
            ) {
                val conversationId = ensureConversationId()
                visionContextHolder.recordTurn("Assistant", text)
                consumePhotoIfUsed()
                _uiState.update {
                    it.copy(
                        isAnalyzingView = false,
                        recentAssistantReply = text,
                        recentToolCount = toolCalls.size,
                        lastVisionLatencyMs = toolCalls
                            .lastOrNull { tc -> tc.toolName == "see" || tc.toolName == "read_text" }
                            ?.durationMs ?: it.lastVisionLatencyMs,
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
                consumePhotoIfUsed()
                val errorText = error.toUserMessage(appContext)
                _uiState.update {
                    it.copy(
                        isAnalyzingView = false,
                        recentAssistantReply = errorText,
                    )
                }
                chatRepository.appendMessage(
                    conversationId = conversationId,
                    role = Role.ASSISTANT,
                    content = errorText,
                    status = MessageStatus.ERROR,
                )
            }
        }

    /**
     * P3: Single-shot Photo mode clears the selected photo after the turn completes so a
     * stale photo is never reused silently on subsequent turns.
     */
    private fun consumePhotoIfUsed() {
        if (!photoUsedInCurrentTurn) return
        photoUsedInCurrentTurn = false
        selectedPhotoFrame = null
        visionContextHolder.updateSource(
            if (_uiState.value.mediaMode == LivelyMediaMode.PHOTO) VisualSource.NONE
            else _uiState.value.mediaMode.toVisualSource(),
        )
        _uiState.update { current ->
            if (current.mediaMode == LivelyMediaMode.PHOTO) {
                current.copy(
                    mediaMode = LivelyMediaMode.VOICE,
                    videoEnabled = false,
                    selectedPhotoPreview = null,
                    photoUsedNotice = true,
                )
            } else {
                current
            }
        }
        voiceSessionManager.refreshSystemPrompt()
    }

    fun startSession() {
        _uiState.update {
            it.copy(
                micPermissionDeniedBanner = false,
                visionError = null,
                photoUsedNotice = false,
                recentUserTranscript = null,
                recentAssistantReply = null,
                recentToolCount = 0,
            )
        }
        LivelyVoiceService.start(appContext)
        wasSessionActive = true
        voiceSessionManager.start(callbacks = buildTurnCallbacks())
    }

    fun stopSession() {
        onStopExternalSpeech?.invoke()
        livePerceptionGate.reset()
        visionContextHolder.updateLiveScene(null)
        voiceSessionManager.stop()
        LivelyVoiceService.stop(appContext)
        wasSessionActive = false
    }

    fun selectLanguage(code: String, lock: Boolean? = null) {
        val isAuto = code.equals(SarvamVoiceConfig.STT_LANGUAGE_AUTO, ignoreCase = true)
        val newLock = if (isAuto) false else (lock ?: _uiState.value.activeLanguageLocked)
        val canonical = if (isAuto) {
            SarvamVoiceConfig.normalizeLanguageCode(_uiState.value.activeLanguageCode)
        } else {
            SarvamVoiceConfig.normalizeLanguageCode(code)
        }
        voiceSessionManager.setLanguage(code = if (isAuto) "auto" else canonical, lock = newLock)
        _uiState.update {
            it.copy(
                languageCode = canonical,
                languageLocked = newLock,
            )
        }
        val convId = _uiState.value.conversationId
        viewModelScope.launch {
            if (!convId.isNullOrBlank()) {
                chatRepository.updateVoiceSettings(convId) { current ->
                    current.copy(
                        languageCode = if (isAuto) current.languageCode else canonical,
                        languageLocked = newLock,
                    )
                }
            } else {
                if (!isAuto && SarvamVoiceConfig.isSupportedLanguageCode(canonical)) {
                    settingsRepository.setLanguage(canonical)
                }
                settingsRepository.setLanguageLocked(newLock)
            }
        }
    }

    fun setLanguageLocked(locked: Boolean) {
        selectLanguage(code = _uiState.value.activeLanguageCode, lock = locked)
    }

    fun toggleLiveText() {
        val next = !_uiState.value.liveTextEnabled
        _uiState.update { it.copy(liveTextEnabled = next) }
        viewModelScope.launch {
            settingsRepository.setLivelyLiveTextEnabled(next)
        }
    }

    fun setVideoEnabled(enabled: Boolean) {
        selectMediaMode(if (enabled) LivelyMediaMode.CAMERA else LivelyMediaMode.VOICE)
    }

    fun selectMediaMode(mode: LivelyMediaMode) {
        explicitModeOverride = true
        if (mode != LivelyMediaMode.SCREEN) {
            screenCaptureManager.stop()
        }
        if (mode != LivelyMediaMode.PHOTO) {
            selectedPhotoFrame = null
            photoUsedInCurrentTurn = false
        }
        visionContextHolder.updateSource(mode.toVisualSource())
        val isCamera = mode == LivelyMediaMode.CAMERA
        _uiState.update {
            it.copy(
                mediaMode = mode,
                videoEnabled = isCamera,
                visionError = null,
                photoUsedNotice = false,
                cameraPermissionDeniedBanner = if (isCamera) false else it.cameraPermissionDeniedBanner,
                cameraUnavailableBanner = if (isCamera) false else it.cameraUnavailableBanner,
                selectedPhotoPreview = if (mode == LivelyMediaMode.PHOTO) it.selectedPhotoPreview else null,
            )
        }
        voiceSessionManager.refreshSystemPrompt()
        viewModelScope.launch {
            settingsRepository.setLivelyVideoEnabled(isCamera)
            settingsRepository.setAiMode(
                if (mode != LivelyMediaMode.VOICE) LivelyAiMode.VISION_AND_AUDIO else LivelyAiMode.AUDIO_ONLY,
            )
        }
    }

    fun flipCamera() {
        _uiState.update {
            val next = if (it.lensFacing == CameraCharacteristics.LENS_FACING_BACK) {
                CameraCharacteristics.LENS_FACING_FRONT
            } else {
                CameraCharacteristics.LENS_FACING_BACK
            }
            it.copy(lensFacing = next)
        }
    }

    fun startScreenShare(resultCode: Int, data: Intent) {
        explicitModeOverride = true
        screenCaptureManager.stop(stopService = false)
        VisionProjectionService.start(appContext)
        viewModelScope.launch {
            val fgsReady = VisionProjectionService.awaitReady(timeoutMs = 3_000L)
            val started = if (fgsReady) {
                withContext(Dispatchers.IO) {
                    screenCaptureManager.start(resultCode, data)
                }
            } else {
                false
            }
            if (started) {
                _uiState.update {
                    it.copy(
                        mediaMode = LivelyMediaMode.SCREEN,
                        videoEnabled = false,
                        visionError = null,
                    )
                }
                delay(280)
                val first = withContext(Dispatchers.IO) { screenCaptureManager.captureSnapshot() }
                if (first != null) {
                    _uiState.update { it.copy(latestScreenPreview = first) }
                }
            } else {
                VisionProjectionService.stop(appContext)
                _uiState.update {
                    it.copy(
                        mediaMode = LivelyMediaMode.VOICE,
                        visionError = "Could not start screen share. Please try again.",
                    )
                }
            }
        }
    }

    fun onScreenShareCancelled() {
        _uiState.update { it.copy(visionError = "Screen sharing cancelled.") }
    }

    fun onPhotoSelected(uri: Uri) {
        explicitModeOverride = true
        screenCaptureManager.stop()
        viewModelScope.launch {
            val encoded = withContext(Dispatchers.IO) {
                VisionFrameEncoder.decodeAndEncodeUri(appContext, uri)
            }
            if (encoded == null) {
                _uiState.update { it.copy(visionError = "Could not read selected image.") }
            } else {
                selectedPhotoFrame = encoded
                _uiState.update {
                    it.copy(
                        mediaMode = LivelyMediaMode.PHOTO,
                        videoEnabled = false,
                        selectedPhotoPreview = encoded.preview,
                        photoUsedNotice = false,
                        lastCapturedThumbnail = encoded.thumbnail,
                        visionError = null,
                    )
                }
            }
        }
    }

    fun selectVisionModel(model: VisionModel) {
        _uiState.update { it.copy(visionModel = model, visionError = null) }
        viewModelScope.launch {
            settingsRepository.setLivelyVisionModel(model.modelId)
        }
    }

    fun onVisionPromptChange(value: String) {
        _uiState.update { it.copy(visionPrompt = value) }
    }

    fun clearVisionError() {
        _uiState.update { it.copy(visionError = null) }
    }

    fun clearPhotoUsedNotice() {
        _uiState.update { it.copy(photoUsedNotice = false) }
    }

    fun toggleLivePerception() {
        val next = !_uiState.value.livePerceptionEnabled
        livePerceptionGate.reset()
        if (!next) {
            visionContextHolder.updateLiveScene(null)
        }
        _uiState.update { it.copy(livePerceptionEnabled = next) }
        voiceSessionManager.refreshSystemPrompt()
        viewModelScope.launch {
            settingsRepository.setLivelyLivePerceptionEnabled(next)
        }
    }

    fun toggleMicMute() {
        val next = !_uiState.value.voice.isMicMuted
        voiceSessionManager.setMicMuted(next)
    }

    fun toggleSpeakerMute() {
        val next = !_uiState.value.voice.isSpeakerMuted
        voiceSessionManager.setSpeakerMuted(next)
    }

    fun toggleTextInput() {
        _uiState.update { it.copy(showTextInput = !it.showTextInput) }
    }

    fun setTextInputVisible(visible: Boolean) {
        _uiState.update { it.copy(showTextInput = visible) }
    }

    private suspend fun runPassivePerceptionTick() {
        // M5: Expire stale passive scene summaries even when no new frame triggers an observation.
        visionContextHolder.freshLiveSceneSummary()
        val client = visionClient ?: return
        val state = _uiState.value
        val source = state.mediaMode.toVisualSource()
        // M4: Keep passive observation warm during PROCESSING; only skip while SPEAKING or analyzing.
        val isBusy = state.voice.state == VoiceSessionState.SPEAKING ||
            state.isAnalyzingView ||
            state.isAutoLooking
        if (!state.hasApiKey || !state.livePerceptionEnabled || isBusy) return
        if (source != VisualSource.CAMERA && source != VisualSource.SCREEN) return

        val rawBitmap = withContext(Dispatchers.IO) {
            when (state.mediaMode) {
                LivelyMediaMode.CAMERA -> withContext(Dispatchers.Main) { cameraSnapshotProvider?.invoke() }
                LivelyMediaMode.SCREEN -> screenCaptureManager.captureSnapshot()
                else -> null
            }
        } ?: return

        try {
            val signature = withContext(Dispatchers.Default) {
                VisionFrameEncoder.computeLuminanceGrid(rawBitmap, LivePerceptionGate.GRID_SIZE)
            }
            val nowMs = System.currentTimeMillis()
            if (!livePerceptionGate.shouldObserve(
                    enabled = state.livePerceptionEnabled,
                    source = source,
                    isBusy = isBusy,
                    nowMs = nowMs,
                    currentSignature = signature,
                )
            ) {
                return
            }

            livePerceptionGate.markObserved(signature, nowMs)
            val apiKey = runCatching { settingsRepository.apiKey.first().trim() }.getOrDefault("")
            if (apiKey.isEmpty()) return

            val encoded = withContext(Dispatchers.IO) { VisionFrameEncoder.encode(rawBitmap) }
            if (!encoded.thumbnail.isRecycled) encoded.thumbnail.recycle()
            if (encoded.preview !== encoded.thumbnail && !encoded.preview.isRecycled) encoded.preview.recycle()
            _uiState.update { it.copy(isAutoLooking = true) }
            try {
                val result = client.analyzeFrame(
                    apiKey = apiKey,
                    imageDataUrl = encoded.dataUrl,
                    prompt = LivePerceptionGate.PASSIVE_LOOK_PROMPT,
                    model = state.visionModel,
                    recentContext = emptyList(),
                    lastVisionAnswer = null,
                    mode = SarvamVisionClient.MODE_ASK,
                )
                if (result is AppResult.Success && _uiState.value.mediaMode.toVisualSource() == source) {
                    visionContextHolder.updateLiveScene(result.value.answer)
                    voiceSessionManager.refreshSystemPrompt()
                }
            } finally {
                _uiState.update { it.copy(isAutoLooking = false) }
            }
        } catch (_: Exception) {
            _uiState.update { it.copy(isAutoLooking = false) }
        } finally {
            if (!rawBitmap.isRecycled) {
                rawBitmap.recycle()
            }
        }
    }

    /**
     * Unified Lively text input: feeds typed messages into the exact same
     * LLM -> tools (`see`/`read_text`/`translate_text`/etc.) -> DualVoiceResponseParser -> TTS
     * pipeline used for spoken turns.
     */
    fun submitMessage() {
        val state = _uiState.value
        val prompt = state.visionPrompt.trim()
        if (prompt.isEmpty()) {
            val hint = if (state.mediaMode == LivelyMediaMode.VOICE) {
                "Type a message first."
            } else {
                "Type a message or ask a question about what you're showing."
            }
            _uiState.update { it.copy(visionError = hint) }
            return
        }
        _uiState.update {
            it.copy(
                visionPrompt = "",
                visionError = null,
                showTextInput = false,
                recentUserTranscript = prompt,
                recentAssistantReply = null,
                recentToolCount = 0,
            )
        }
        voiceSessionManager.submitTextTurn(
            text = prompt,
            callbacks = buildTurnCallbacks(),
        )
    }

    /** Kept for compatibility with existing call sites; delegates to [submitMessage]. */
    fun askVisionNow() {
        submitMessage()
    }

    private suspend fun captureCurrentFrame(mode: LivelyMediaMode): EncodedVisionFrame? =
        withContext(Dispatchers.IO) {
            when (mode) {
                LivelyMediaMode.VOICE -> null
                LivelyMediaMode.PHOTO -> selectedPhotoFrame
                LivelyMediaMode.CAMERA -> {
                    val bmp = withContext(Dispatchers.Main) { cameraSnapshotProvider?.invoke() }
                        ?: return@withContext null
                    try {
                        VisionFrameEncoder.encode(bmp)
                    } finally {
                        bmp.recycle()
                    }
                }
                LivelyMediaMode.SCREEN -> {
                    val bmp = screenCaptureManager.captureSnapshot() ?: return@withContext null
                    try {
                        VisionFrameEncoder.encode(bmp)
                    } finally {
                        bmp.recycle()
                    }
                }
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
                mediaMode = if (it.mediaMode == LivelyMediaMode.CAMERA) LivelyMediaMode.VOICE else it.mediaMode,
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

    private suspend fun ensureConversationId(): String = conversationMutex.withLock {
        _uiState.value.conversationId?.let { return@withLock it }
        // M6: When opened from the drawer (no initial conversationId), create a dedicated
        // Lively conversation instead of appending into an unrelated recent chat.
        val created = chatRepository.createConversation(
            title = formatLivelyConversationTitle(System.currentTimeMillis()),
        )
        conversationIdFlow.value = created.id
        _uiState.update { it.copy(conversationId = created.id) }
        created.id
    }

    fun selectSpeaker(speakerId: String) {
        val cleaned = speakerId.trim()
        if (cleaned.isEmpty()) return
        voiceSessionManager.setSpeaker(cleaned)
        _uiState.update { it.copy(ttsSpeaker = cleaned, previewError = null) }
        val convId = _uiState.value.conversationId
        viewModelScope.launch {
            if (!convId.isNullOrBlank()) {
                chatRepository.updateVoiceSettings(convId) { current ->
                    current.copy(ttsSpeaker = cleaned)
                }
            } else {
                settingsRepository.setTtsSpeaker(cleaned)
            }
        }
    }

    fun previewSpeaker(speakerId: String) {
        val player = localPreviewPlayer ?: return
        val current = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(previewError = null) }
            val error = player.preview(
                modelId = current.activeTtsModel,
                speakerId = speakerId,
                languageCode = current.activeLanguageCode,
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
        // L4: Never leak a stale visual source from Lively into plain text chat.
        if (!screenCaptureManager.isActive) {
            onStopExternalSpeech?.invoke()
            visionContextHolder.registerFrameProvider(null)
            visionContextHolder.updateSource(VisualSource.NONE)
            visionContextHolder.updateLiveScene(null)
            voiceSessionManager.stop()
            LivelyVoiceService.stop(appContext)
        }
    }

    class Factory(
        private val context: Context,
        private val chatRepository: ChatRepository,
        private val settingsRepository: SettingsRepository,
        private val voiceSessionManager: VoiceSessionManager,
        private val localPreviewPlayer: LocalVoicePreviewPlayer? = null,
        private val visionClient: SarvamVisionClient? = null,
        private val screenCaptureManager: ScreenCaptureManager? = null,
        private val visionContextHolder: VisionContextHolder? = null,
        private val initialConversationId: String? = null,
        private val onStopExternalSpeech: (() -> Unit)? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            LivelyViewModel(
                appContext = context.applicationContext,
                chatRepository = chatRepository,
                settingsRepository = settingsRepository,
                voiceSessionManager = voiceSessionManager,
                localPreviewPlayer = localPreviewPlayer,
                visionClient = visionClient,
                screenCaptureManager = screenCaptureManager ?: ScreenCaptureManager(context.applicationContext),
                visionContextHolder = visionContextHolder ?: VisionContextHolder(),
                initialConversationId = initialConversationId,
                onStopExternalSpeech = onStopExternalSpeech,
            ) as T
    }
    companion object {
        private const val LIVE_LOOP_POLL_MS = 900L

        internal fun formatLivelyConversationTitle(nowMs: Long): String {
            val stamp = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(nowMs))
            return "Lively · $stamp"
        }
    }
}

private fun LivelyMediaMode.toVisualSource(): VisualSource = when (this) {
    LivelyMediaMode.VOICE -> VisualSource.NONE
    LivelyMediaMode.CAMERA -> VisualSource.CAMERA
    LivelyMediaMode.SCREEN -> VisualSource.SCREEN
    LivelyMediaMode.PHOTO -> VisualSource.PHOTO
}
