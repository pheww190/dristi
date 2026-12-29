package com.dristi.app.di

import android.content.Context
import com.dristi.app.data.chat.ChatDatabase
import com.dristi.app.data.chat.ChatRepository
import com.dristi.app.data.chat.OpenAiChatService
import com.dristi.app.data.documents.DocumentApi
import com.dristi.app.data.documents.DocumentDatabase
import com.dristi.app.data.documents.DocumentRepository
import com.dristi.app.data.notes.NoteDatabase
import com.dristi.app.data.notes.NoteRepository
import com.dristi.app.data.routing.PrismRouter
import com.dristi.app.data.scheduler.TaskDatabase
import com.dristi.app.data.scheduler.TaskRepository
import com.dristi.app.data.settings.ApiSettings
import com.dristi.app.data.settings.SettingsRepository
import com.dristi.app.data.settings.ToolPermissionStore
import com.dristi.app.data.settings.UsageStatsStore
import com.dristi.app.data.vision.SarvamVisionClient
import com.dristi.app.data.voice.ApiConnectionTester
import com.dristi.app.data.voice.SarvamDictateClient
import com.dristi.app.data.voice.SarvamSttClient
import com.dristi.app.data.voice.SarvamTtsClient
import com.dristi.app.data.voice.SarvamTtsPreviewClient
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.data.voice.VoicePreviewDatabase
import com.dristi.app.domain.chat.ChatService
import com.dristi.app.domain.routing.IntentRouter
import com.dristi.app.domain.routing.TurnContext
import com.dristi.app.domain.routing.TurnModality
import com.dristi.app.domain.routing.TurnPlan
import com.dristi.app.domain.tools.ActiveConversationElement
import com.dristi.app.domain.tools.ConfirmationCoordinator
import com.dristi.app.domain.tools.ToolOrigin
import com.dristi.app.domain.tools.ToolRegistry
import kotlin.coroutines.coroutineContext
import com.dristi.app.domain.vision.VisionContextHolder
import com.dristi.app.domain.voice.VoiceController
import com.dristi.app.domain.voice.VoiceSessionManager
import com.dristi.app.domain.voice.VoiceSettingsResolver
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.chat.Role
import com.dristi.app.data.vision.VisionModel
import com.dristi.app.platform.audio.AudioPlayer
import com.dristi.app.platform.audio.AudioRecorder
import com.dristi.app.platform.audio.LocalVoicePreviewPlayer
import com.dristi.app.platform.calendar.CalendarHelper
import com.dristi.app.platform.documents.DocumentPreprocessor
import com.dristi.app.platform.notes.ReminderScheduler
import com.dristi.app.platform.permissions.PermissionChecker
import com.dristi.app.platform.scheduler.TaskScheduler
import com.dristi.app.platform.tools.AlarmTool
import com.dristi.app.platform.tools.CallLogTool
import com.dristi.app.platform.tools.ChatInternalsTool
import com.dristi.app.platform.tools.ClearNoteReminderTool
import com.dristi.app.platform.tools.CompleteReminderTool
import com.dristi.app.platform.tools.ContactsTool
import com.dristi.app.platform.tools.CreateEventTool
import com.dristi.app.platform.tools.CreateNoteTool
import com.dristi.app.platform.tools.CreateOfflineTaskTool
import com.dristi.app.platform.tools.CreateReminderTool
import com.dristi.app.platform.tools.CreateScheduledTaskTool
import com.dristi.app.platform.tools.DeleteEventTool
import com.dristi.app.platform.tools.DeleteNoteTool
import com.dristi.app.platform.tools.DeleteOfflineTaskTool
import com.dristi.app.platform.tools.DeleteReminderTool
import com.dristi.app.platform.tools.DeleteScheduledTaskTool
import com.dristi.app.platform.tools.DismissAlarmTool
import com.dristi.app.platform.tools.DismissNotificationTool
import com.dristi.app.platform.tools.DismissTimerTool
import com.dristi.app.platform.tools.DndTool
import com.dristi.app.platform.tools.ExtractDocumentTool
import com.dristi.app.platform.tools.GetDeviceStatusTool
import com.dristi.app.platform.tools.GetDeviceTimeTool
import com.dristi.app.platform.tools.GetDocumentTool
import com.dristi.app.platform.tools.GetNextAlarmTool
import com.dristi.app.platform.tools.GetNoteTool
import com.dristi.app.platform.tools.GetVoiceStateTool
import com.dristi.app.platform.tools.ListDocumentsTool
import com.dristi.app.platform.tools.ListEventsTool
import com.dristi.app.platform.tools.ListNotesTool
import com.dristi.app.platform.tools.ListNotificationsTool
import com.dristi.app.platform.tools.ListOfflineTasksTool
import com.dristi.app.platform.tools.ListRemindersTool
import com.dristi.app.platform.tools.ListScheduledTasksTool
import com.dristi.app.platform.tools.ListVoiceModelsTool
import com.dristi.app.platform.tools.OpenSettingsPanelTool
import com.dristi.app.platform.tools.ReadSmsTool
import com.dristi.app.platform.tools.RepositoryVoiceToolStore
import com.dristi.app.platform.tools.RunOfflineTaskNowTool
import com.dristi.app.platform.tools.RunScheduledTaskNowTool
import com.dristi.app.platform.tools.SearchEventsTool
import com.dristi.app.platform.tools.SendNotificationTool
import com.dristi.app.platform.tools.SendSmsTool
import com.dristi.app.platform.tools.SetAutoRotateTool
import com.dristi.app.platform.tools.SetBrightnessTool
import com.dristi.app.platform.tools.SetFlashlightTool
import com.dristi.app.platform.tools.SetNoteReminderTool
import com.dristi.app.platform.tools.SetRingerModeTool
import com.dristi.app.platform.tools.SetScreenTimeoutTool
import com.dristi.app.platform.tools.SetVoiceLanguageTool
import com.dristi.app.platform.tools.SetVoiceModelTool
import com.dristi.app.platform.tools.SetVoiceSpeakerTool
import com.dristi.app.platform.tools.SettingsTool
import com.dristi.app.platform.tools.ShowAlarmsTool
import com.dristi.app.platform.tools.ShowTimersTool
import com.dristi.app.platform.tools.SnoozeAlarmTool
import com.dristi.app.platform.tools.SnoozeReminderTool
import com.dristi.app.platform.tools.TimerTool
import com.dristi.app.platform.tools.UpdateEventTool
import com.dristi.app.platform.tools.UpdateNoteTool
import com.dristi.app.platform.tools.VoiceToolStore
import com.dristi.app.platform.tools.VolumeTool
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(appContext)
    }

    val usageStatsStore: UsageStatsStore by lazy {
        UsageStatsStore(appContext)
    }

    val toolPermissionStore: ToolPermissionStore by lazy {
        ToolPermissionStore(appContext)
    }

    val confirmationCoordinator: ConfirmationCoordinator by lazy {
        ConfirmationCoordinator()
    }

    val chatDatabase: ChatDatabase by lazy {
        ChatDatabase.create(appContext)
    }

    val chatRepository: ChatRepository by lazy {
        ChatRepository(chatDatabase.chatDao())
    }

    val taskDatabase: TaskDatabase by lazy {
        TaskDatabase.create(appContext)
    }

    val taskRepository: TaskRepository by lazy {
        TaskRepository(taskDatabase.taskDao())
    }

    val taskScheduler: TaskScheduler by lazy {
        TaskScheduler(appContext, taskRepository)
    }

    val documentDatabase: DocumentDatabase by lazy {
        DocumentDatabase.create(appContext)
    }

    val documentApi: DocumentApi by lazy {
        DocumentApi()
    }

    val documentPreprocessor: DocumentPreprocessor by lazy {
        DocumentPreprocessor(appContext)
    }

    val documentRepository: DocumentRepository by lazy {
        DocumentRepository(
            dao = documentDatabase.documentDao(),
            api = documentApi,
            apiKeyProvider = { settingsRepository.apiKey.first() },
            languageProvider = { settingsRepository.languageCode.first() },
        )
    }

    val permissionChecker: PermissionChecker by lazy {
        PermissionChecker(appContext)
    }

    val noteDatabase: NoteDatabase by lazy {
        NoteDatabase.create(appContext)
    }

    val noteRepository: NoteRepository by lazy {
        NoteRepository(noteDatabase.noteDao())
    }

    val reminderScheduler: ReminderScheduler by lazy {
        ReminderScheduler(appContext, noteRepository)
    }

    val calendarHelper: CalendarHelper by lazy {
        CalendarHelper(appContext)
    }

    val voiceSettingsResolver: VoiceSettingsResolver by lazy {
        VoiceSettingsResolver(
            settingsRepository = settingsRepository,
            chatRepository = chatRepository,
        )
    }

    val voiceToolStore: VoiceToolStore by lazy {
        RepositoryVoiceToolStore(
            settingsRepository = settingsRepository,
            chatRepository = chatRepository,
            resolver = voiceSettingsResolver,
        )
    }

    // Breaks circular lazy init between toolRegistry (voice tools) and voiceSessionManager.
    private val voiceControllerProxy: VoiceController = object : VoiceController {
        override fun voiceState() = voiceSessionManager.voiceState()
        override fun setLanguage(code: String, lock: Boolean?) = voiceSessionManager.setLanguage(code, lock)
        override fun setModel(modelId: String, speakerId: String?) = voiceSessionManager.setModel(modelId, speakerId)
        override fun setSpeaker(speakerId: String) = voiceSessionManager.setSpeaker(speakerId)
    }

    val visionContextHolder: VisionContextHolder by lazy {
        VisionContextHolder()
    }

    @Volatile
    private var latestTurnPlan: TurnPlan? = null

    val toolRegistry: ToolRegistry by lazy {
        ToolRegistry(
            tools = listOf(
                // Phase D: Always-available ungated tools
                GetDeviceTimeTool(appContext),
                ChatInternalsTool(
                    chatRepository = chatRepository,
                    taskRepository = taskRepository,
                    noteRepository = noteRepository,
                    documentRepository = documentRepository,
                ),
                AlarmTool(appContext),
                ShowAlarmsTool(appContext),
                DismissAlarmTool(appContext),
                SnoozeAlarmTool(appContext),
                TimerTool(appContext),
                ShowTimersTool(appContext),
                DismissTimerTool(appContext),
                DndTool(appContext),
                VolumeTool(appContext),
                SendNotificationTool(appContext, permissionChecker),
                ListNotificationsTool(permissionChecker),
                DismissNotificationTool(permissionChecker),
                SettingsTool(appContext),
                ContactsTool(appContext, permissionChecker),
                CallLogTool(appContext, permissionChecker),
                ReadSmsTool(appContext, permissionChecker),
                SendSmsTool(appContext, permissionChecker),
                // Scheduler & Offline tasks tools
                CreateScheduledTaskTool(taskRepository, taskScheduler, confirmationCoordinator),
                ListScheduledTasksTool(taskRepository),
                DeleteScheduledTaskTool(taskRepository, taskScheduler),
                RunScheduledTaskNowTool(taskRepository, taskScheduler),
                CreateOfflineTaskTool(
                    taskRepository = taskRepository,
                    taskScheduler = taskScheduler,
                    toolRegistryProvider = { toolRegistry },
                    confirmationCoordinator = confirmationCoordinator,
                ),
                ListOfflineTasksTool(taskRepository),
                DeleteOfflineTaskTool(taskRepository, taskScheduler),
                RunOfflineTaskNowTool(taskRepository, taskScheduler),
                // Documents tools
                ListDocumentsTool(documentRepository),
                GetDocumentTool(documentRepository),
                ExtractDocumentTool(documentRepository),
                com.dristi.app.platform.tools.TranslateDocumentTool(documentRepository),
                // Phase F: Translation & Content Studio
                com.dristi.app.platform.tools.TranslateTextTool(
                    translationProvider = translationProvider,
                    apiKeyProvider = { settingsRepository.apiKey.first() },
                ),
                com.dristi.app.platform.tools.DubMediaTool(
                    dubbingClient = contentStudioClient,
                    documentRepository = documentRepository,
                    apiKeyProvider = { settingsRepository.apiKey.first() },
                    outputDirProvider = {
                        java.io.File(appContext.filesDir, "dubbed").apply { mkdirs() }
                    },
                ),
                // Phase F: Voice Agents & Cowork
                com.dristi.app.platform.tools.CallMeTool(
                    callAgentClient = voiceAgentsClient,
                    configProvider = { settingsRepository.voiceAgentsConfig.first() },
                    apiKeyProvider = { settingsRepository.apiKey.first() },
                    defaultLanguageProvider = { settingsRepository.languageCode.first() },
                ),
                com.dristi.app.platform.tools.DeepResearchTool(
                    workAgentClient = coworkClient,
                    noteRepository = noteRepository,
                    apiKeyProvider = { settingsRepository.apiKey.first() },
                    agentIdProvider = { settingsRepository.coworkAgentId.first() },
                ),
                // Phase C: Clock & Reminders
                CreateReminderTool(noteRepository, reminderScheduler, taskRepository),
                ListRemindersTool(noteRepository),
                SnoozeReminderTool(noteRepository, reminderScheduler),
                CompleteReminderTool(noteRepository, reminderScheduler, taskRepository),
                DeleteReminderTool(noteRepository, reminderScheduler, taskRepository),
                GetNextAlarmTool(appContext),
                // Phase C: Notes
                CreateNoteTool(noteRepository, reminderScheduler, taskRepository),
                ListNotesTool(noteRepository),
                GetNoteTool(noteRepository),
                UpdateNoteTool(noteRepository),
                DeleteNoteTool(noteRepository, reminderScheduler, taskRepository),
                SetNoteReminderTool(noteRepository, reminderScheduler, taskRepository),
                ClearNoteReminderTool(noteRepository, reminderScheduler, taskRepository),
                // Phase C: System Controls & Status
                SetFlashlightTool(appContext),
                SetRingerModeTool(appContext, permissionChecker),
                SetBrightnessTool(appContext, permissionChecker),
                SetScreenTimeoutTool(appContext, permissionChecker),
                SetAutoRotateTool(appContext, permissionChecker),
                OpenSettingsPanelTool(appContext),
                GetDeviceStatusTool(appContext),
                // Phase C: Calendar
                ListEventsTool(calendarHelper, permissionChecker),
                SearchEventsTool(calendarHelper, permissionChecker),
                CreateEventTool(calendarHelper, permissionChecker, taskRepository),
                UpdateEventTool(calendarHelper, permissionChecker),
                DeleteEventTool(calendarHelper, permissionChecker, taskRepository),
                // Phase E: Voice control tools
                SetVoiceLanguageTool(voiceToolStore, voiceControllerProxy),
                GetVoiceStateTool(voiceToolStore, voiceControllerProxy),
                ListVoiceModelsTool(),
                SetVoiceModelTool(voiceToolStore, voiceControllerProxy),
                SetVoiceSpeakerTool(voiceToolStore, voiceControllerProxy),
                // Vision & audio tools (available across chat, Lively, and scheduled tasks)
                com.dristi.app.platform.tools.SeeTool(
                    visionClient = sarvamVisionClient,
                    visionContext = visionContextHolder,
                    apiKeyProvider = { settingsRepository.apiKey.first() },
                    modelOverrideProvider = { _ ->
                        latestTurnPlan?.models?.visionModel?.let { id ->
                            VisionModel.entries.firstOrNull { it.modelId == id }
                        }
                    },
                ),
                com.dristi.app.platform.tools.ReadTextTool(
                    visionClient = sarvamVisionClient,
                    visionContext = visionContextHolder,
                    apiKeyProvider = { settingsRepository.apiKey.first() },
                    modelOverrideProvider = { _ ->
                        latestTurnPlan?.models?.visionModel?.let { id ->
                            VisionModel.entries.firstOrNull { it.modelId == id }
                        }
                    },
                ),
                com.dristi.app.platform.tools.SpeakTool(
                    ttsSynthesizer = ttsClient,
                    audioPlayer = audioPlayer,
                    apiKeyProvider = { settingsRepository.apiKey.first() },
                    voiceSettingsProvider = { settingsRepository.voiceSettings.first() },
                    onTtsCharsUsed = { chars -> usageStatsStore.recordTtsCharacters(chars) },
                    playbackController = speakPlaybackController,
                    playbackScope = speakPlaybackScope,
                ),
                com.dristi.app.platform.tools.TranscribeTool(
                    dictationEngine = sarvamDictateClient,
                    apiKeyProvider = { settingsRepository.apiKey.first() },
                    defaultLanguageProvider = { settingsRepository.languageCode.first() },
                    allowedBaseDir = appContext.filesDir,
                ),
            ),
            permissionGate = toolPermissionStore,
        )
    }

    val mayuraClient: com.dristi.app.data.translate.MayuraClient by lazy {
        com.dristi.app.data.translate.MayuraClient()
    }

    val sarvamTranslateClient: com.dristi.app.data.translate.SarvamTranslateClient by lazy {
        com.dristi.app.data.translate.SarvamTranslateClient()
    }

    val translationProvider: com.dristi.app.domain.translate.TranslationProvider by lazy {
        com.dristi.app.data.translate.SmartTranslationProvider(
            mayuraClient = mayuraClient,
            sarvamTranslateClient = sarvamTranslateClient,
        )
    }

    val contentStudioClient: com.dristi.app.data.content.ContentStudioClient by lazy {
        com.dristi.app.data.content.ContentStudioClient()
    }

    val voiceCloneClient: com.dristi.app.data.voice.VoiceCloneClient by lazy {
        com.dristi.app.data.voice.VoiceCloneClient()
    }

    val voiceAgentsClient: com.dristi.app.data.agents.VoiceAgentsClient by lazy {
        com.dristi.app.data.agents.VoiceAgentsClient()
    }

    val coworkClient: com.dristi.app.data.agents.CoworkClient by lazy {
        com.dristi.app.data.agents.CoworkClient()
    }

    val intentRouter: IntentRouter by lazy {
        PrismRouter(
            apiKeyProvider = { settingsRepository.apiKey.first() },
            enabledProvider = { settingsRepository.prismRouterEnabled.first() },
        )
    }

    val sarvamDictateClient: SarvamDictateClient by lazy {
        SarvamDictateClient(okHttpClient = voiceOkHttpClient)
    }

    private suspend fun buildTurnContext(
        history: List<ChatMessage>,
        modality: TurnModality,
    ): TurnContext {
        val latestUserText = history.lastOrNull { it.role == Role.USER }?.text.orEmpty()
        val recentLines = history.takeLast(6).map { msg ->
            val roleLabel = if (msg.role == Role.USER) "User" else "Assistant"
            "$roleLabel: ${msg.text}"
        }
        val voice = runCatching { settingsRepository.voiceSettings.first() }.getOrNull()
        val activeLang = voice?.languageCode ?: runCatching { settingsRepository.languageCode.first() }.getOrNull()
        val effectiveVisualSource = if (modality == TurnModality.TEXT) {
            com.dristi.app.domain.vision.VisualSource.NONE
        } else {
            visionContextHolder.source.value
        }
        return TurnContext(
            text = latestUserText,
            modality = modality,
            visualSource = effectiveVisualSource,
            lastVisionAnswer = if (effectiveVisualSource != com.dristi.app.domain.vision.VisualSource.NONE) {
                visionContextHolder.lastVisionEntry?.answer
            } else {
                null
            },
            recentTurns = recentLines,
            availableTools = toolRegistry.all().map { it.name }.toSet(),
            activeLanguage = activeLang,
            visionModel = visionContextHolder.model.value.modelId,
            ttsSpeaker = voice?.ttsSpeaker,
        )
    }

    private fun buildInteractiveChatService(
        settingsProvider: suspend () -> ApiSettings,
        modality: TurnModality,
        systemPrompt: String? = null,
        systemPromptProvider: (() -> String?)? = null,
        requestSystemPromptProvider: (suspend (history: List<ChatMessage>, attachedToolNames: Set<String>) -> String?)? = null,
        alwaysIncludeVoiceTools: Boolean = true,
    ): ChatService = OpenAiChatService(
        settingsProvider = settingsProvider,
        toolSchemasProvider = { toolRegistry.schemas() },
        toolSchemasForHistoryProvider = { history ->
            val context = buildTurnContext(history, modality)
            visionContextHolder.setRecentTurns(context.recentTurns)
            val plan = intentRouter.plan(context)
            latestTurnPlan = plan
            toolRegistry.schemasForPlan(
                plan = plan,
                alwaysIncludeVoiceTools = alwaysIncludeVoiceTools,
                visualSourceAvailable = context.modality != TurnModality.TEXT &&
                    context.visualSource != com.dristi.app.domain.vision.VisualSource.NONE,
            )
        },
        toolExecutor = { name, args ->
            toolRegistry.execute(name, args, origin = ToolOrigin.INTERACTIVE)
        },
        includeTools = true,
        systemPrompt = systemPrompt,
        systemPromptProvider = systemPromptProvider,
        requestSystemPromptProvider = requestSystemPromptProvider,
        onTurnDiagnostics = { attachedTools, executedCalls ->
            val plan = latestTurnPlan
            val voiceState = voiceSessionManager.voiceState()
            com.dristi.app.core.log.Log.i(
                "TurnDebug",
                "modality=$modality source=${visionContextHolder.source.value} lang=${voiceState.language} intent=${plan?.decision?.intent} prob=${plan?.decision?.probability} tools=${attachedTools.sorted()} calls=$executedCalls",
            )
        },
    )

    val chatService: ChatService by lazy {
        buildInteractiveChatService(
            settingsProvider = {
                val base = settingsRepository.apiSettings.first()
                val convId = coroutineContext[ActiveConversationElement]?.conversationId
                val overrideModel = if (!convId.isNullOrBlank()) {
                    chatRepository.getVoiceSettings(convId)?.chatModel?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
                if (overrideModel != null) base.copy(model = overrideModel) else base
            },
            modality = TurnModality.TEXT,
            systemPrompt = TASK_DISTINCTION_SYSTEM_PROMPT,
            alwaysIncludeVoiceTools = true,
        )
    }

    /**
     * Background/scheduled agent chat service: always executes tools with [ToolOrigin.AGENT]
     * so user tool-permission gates are strictly enforced.
     */
    val agentChatService: ChatService by lazy {
        OpenAiChatService(
            settingsProvider = { settingsRepository.apiSettings.first() },
            toolSchemasProvider = { toolRegistry.schemas() },
            toolSchemasForHistoryProvider = { history ->
                val context = buildTurnContext(history, TurnModality.SCHEDULED)
                val plan = intentRouter.plan(context)
                toolRegistry.schemasForPlan(
                    plan = plan,
                    alwaysIncludeVoiceTools = true,
                    visualSourceAvailable = context.visualSource != com.dristi.app.domain.vision.VisualSource.NONE,
                )
            },
            toolExecutor = { name, args ->
                toolRegistry.execute(name, args, origin = ToolOrigin.AGENT)
            },
            includeTools = true,
            systemPrompt = TASK_DISTINCTION_SYSTEM_PROMPT,
        )
    }

    val voiceOkHttpClient: OkHttpClient by lazy {
        SarvamSttClient.defaultOkHttpClient()
    }

    val apiConnectionTester: ApiConnectionTester by lazy {
        ApiConnectionTester()
    }

    val sarvamVisionClient: SarvamVisionClient by lazy {
        SarvamVisionClient(okHttpClient = voiceOkHttpClient)
    }

    val screenCaptureManager: com.dristi.app.platform.vision.ScreenCaptureManager by lazy {
        com.dristi.app.platform.vision.ScreenCaptureManager(appContext)
    }

    val sttClient: SarvamSttClient by lazy {
        SarvamSttClient(okHttpClient = voiceOkHttpClient)
    }

    val ttsClient: SarvamTtsClient by lazy {
        SarvamTtsClient(okHttpClient = voiceOkHttpClient)
    }

    val audioRecorder: AudioRecorder by lazy {
        AudioRecorder()
    }

    val audioPlayer: AudioPlayer by lazy {
        AudioPlayer(appContext)
    }

    val speakPlaybackScope: kotlinx.coroutines.CoroutineScope by lazy {
        kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
        )
    }

    val speakPlaybackController: com.dristi.app.domain.voice.SpeakPlaybackController by lazy {
        com.dristi.app.domain.voice.SpeakPlaybackController(
            onStopAudio = { audioPlayer.stopImmediately() },
            onStartAudio = { audioPlayer.resetStopFlag() },
        )
    }

    val voicePreviewDatabase: VoicePreviewDatabase by lazy {
        VoicePreviewDatabase.create(appContext)
    }

    val ttsPreviewClient: SarvamTtsPreviewClient by lazy {
        SarvamTtsPreviewClient(okHttpClient = voiceOkHttpClient)
    }

    val localVoicePreviewPlayer: LocalVoicePreviewPlayer by lazy {
        LocalVoicePreviewPlayer(
            context = appContext,
            previewDao = voicePreviewDatabase.voicePreviewDao(),
            previewClient = ttsPreviewClient,
            apiKeyProvider = { settingsRepository.apiKey.first() },
            onTtsCharsUsed = { chars -> usageStatsStore.recordTtsCharacters(chars) },
            onQuotaExhausted = { usageStatsStore.markCreditsExhausted(true) },
        )
    }

    @Volatile
    private var dynamicVoiceSystemPrompt: String = SarvamVoiceConfig.buildVoiceSystemPrompt(
        outputMode = VoiceOutputMode.NATIVE,
        detectedLanguageCode = SettingsRepository.DEFAULT_LANGUAGE,
        visualSource = visionContextHolder.source.value,
    )

    val voiceChatService: ChatService by lazy {
        buildInteractiveChatService(
            settingsProvider = {
                val base = settingsRepository.apiSettings.first()
                val voice = settingsRepository.voiceSettings.first()
                ApiSettings(
                    apiKey = base.apiKey,
                    endpointUrl = base.endpointUrl,
                    model = voice.voiceModel.ifBlank { SarvamVoiceConfig.VOICE_LLM_MODEL },
                )
            },
            modality = TurnModality.VOICE,
            systemPromptProvider = { dynamicVoiceSystemPrompt },
            requestSystemPromptProvider = { _, attachedToolNames ->
                val snap = voiceSessionManager.state.value
                val voiceSettings = runCatching { settingsRepository.voiceSettings.first() }.getOrNull()
                val effectiveLang = if (snap.languageLocked || voiceSettings?.languageLocked == true) {
                    snap.effectiveLanguageCode
                } else {
                    snap.detectedLanguageCode ?: snap.effectiveLanguageCode
                }
                SarvamVoiceConfig.buildVoiceSystemPrompt(
                    outputMode = snap.outputMode,
                    detectedLanguageCode = effectiveLang,
                    sttMode = snap.sttMode,
                    languageLocked = snap.languageLocked,
                    visualSource = visionContextHolder.source.value,
                    attachedToolNames = attachedToolNames,
                    liveSceneSummary = visionContextHolder.freshLiveSceneSummary(),
                )
            },
            alwaysIncludeVoiceTools = true,
        )
    }

    val voiceSessionManager: VoiceSessionManager by lazy {
        VoiceSessionManager(
            apiKeyProvider = { settingsRepository.apiKey.first() },
            voiceSettingsProvider = { settingsRepository.voiceSettings.first() },
            sttSessionFactory = sttClient,
            voiceChatService = voiceChatService,
            ttsSynthesizer = ttsClient,
            audioCapture = audioRecorder,
            audioPlayer = audioPlayer,
            onSystemPromptUpdate = { prompt -> dynamicVoiceSystemPrompt = prompt },
            onUsageTurnCompleted = { usageStatsStore.recordVoiceTurn() },
            onUsageSttSeconds = { seconds -> usageStatsStore.recordSttSeconds(seconds) },
            onUsageTtsChars = { chars -> usageStatsStore.recordTtsCharacters(chars) },
            onQuotaExhausted = { usageStatsStore.markCreditsExhausted(true) },
            voiceSettingsResolver = voiceSettingsResolver,
            mayuraTranslator = mayuraClient,
            voiceCloneSynthesizer = { apiKey, text, lang, voiceId ->
                voiceCloneClient.cloneSynthesize(
                    apiKey = apiKey,
                    text = text,
                    languageCode = lang,
                    voiceId = voiceId,
                )
            },
            visualSourceProvider = { visionContextHolder.source.value },
            liveSceneProvider = { visionContextHolder.freshLiveSceneSummary() },
        )
    }

    companion object {
        const val TASK_DISTINCTION_SYSTEM_PROMPT =
            "You are Dristi, a helpful Android assistant.\n" +
                "Language rule: Reply STRICTLY in the language and script of the user's LATEST message " +
                "(ignore the language of earlier turns in the chat history). Never answer in a different " +
                "language because of a voice or TTS setting — voice language lock applies ONLY to spoken " +
                "TTS audio, never to text chat. Never call `get_voice_state` to detect what language the " +
                "user is speaking.\n" +
                "Conciseness & accuracy rule: Answer ONLY what the user asked — concisely and directly. " +
                "Do not restate or echo the user's message back. Tool results (such as `read_text`) may " +
                "include extra surrounding text; extract only the requested part and never dump or describe " +
                "the whole screen unless asked. Never claim 'I can see you' or describe visual content " +
                "without calling `see` or `read_text` in this turn.\n" +
                "Speech & tool-narration rule: Speak only what the user asked for. Never read the whole " +
                "text unless explicitly asked. Never print the full text before calling `speak` unless asked. " +
                "Never narrate your tool calls ('I'll use the speak tool…', 'Done — I've spoken…'). After " +
                "`speak`, reply with at most one short natural line, or nothing. On a failed tool call, " +
                "answer in one short line in the user's language — never quote raw tool errors. " +
                "`see` and `read_text` are ONLY for live camera/screen/photo in Lively — never call them in " +
                "plain text chat.\n" +
                "Translation rule: Call `translate_text` AT MOST ONCE per text. If the tool result " +
                "includes a transliteration or garbled-text note, do NOT retry with the same text — " +
                "tell the user clearly.\n" +
                "Task rule: Distinguish clearly between Offline Android system tasks (require NO " +
                "internet/LLM: alarms, timers, reminders, notes, calendar, DND, volume, flashlight, " +
                "ringer, display, contacts, call log, SMS, notifications, settings) and Online AI tasks " +
                "(require internet/LLM reasoning). Always manage alarms and timers directly in Android's " +
                "default Clock app via set_alarm, show_alarms, dismiss_alarm, snooze_alarm, " +
                "get_next_alarm, set_timer, show_timers, and dismiss_timer — never treat alarms or " +
                "timers as app-owned tasks. When scheduling future offline device actions, use " +
                "create_offline_task; reserve create_scheduled_task strictly for tasks that require " +
                "internet or LLM reasoning."
    }
}
