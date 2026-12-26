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
import com.dristi.app.data.scheduler.TaskDatabase
import com.dristi.app.data.scheduler.TaskRepository
import com.dristi.app.data.settings.ApiSettings
import com.dristi.app.data.settings.SettingsRepository
import com.dristi.app.data.settings.ToolPermissionStore
import com.dristi.app.data.settings.UsageStatsStore
import com.dristi.app.data.voice.ApiConnectionTester
import com.dristi.app.data.voice.SarvamSttClient
import com.dristi.app.data.voice.SarvamTtsClient
import com.dristi.app.data.voice.SarvamTtsPreviewClient
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.data.voice.VoicePreviewDatabase
import com.dristi.app.domain.chat.ChatService
import com.dristi.app.domain.tools.ConfirmationCoordinator
import com.dristi.app.domain.tools.ToolOrigin
import com.dristi.app.domain.tools.ToolRegistry
import com.dristi.app.domain.voice.VoiceSessionManager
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
import com.dristi.app.platform.tools.DismissNotificationTool
import com.dristi.app.platform.tools.DndTool
import com.dristi.app.platform.tools.ExtractDocumentTool
import com.dristi.app.platform.tools.GetDeviceStatusTool
import com.dristi.app.platform.tools.GetDeviceTimeTool
import com.dristi.app.platform.tools.GetDocumentTool
import com.dristi.app.platform.tools.GetNextAlarmTool
import com.dristi.app.platform.tools.GetNoteTool
import com.dristi.app.platform.tools.ListDocumentsTool
import com.dristi.app.platform.tools.ListEventsTool
import com.dristi.app.platform.tools.ListNotesTool
import com.dristi.app.platform.tools.ListNotificationsTool
import com.dristi.app.platform.tools.ListOfflineTasksTool
import com.dristi.app.platform.tools.ListRemindersTool
import com.dristi.app.platform.tools.ListScheduledTasksTool
import com.dristi.app.platform.tools.OpenSettingsPanelTool
import com.dristi.app.platform.tools.ReadSmsTool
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
import com.dristi.app.platform.tools.SettingsTool
import com.dristi.app.platform.tools.SnoozeReminderTool
import com.dristi.app.platform.tools.TimerTool
import com.dristi.app.platform.tools.UpdateEventTool
import com.dristi.app.platform.tools.UpdateNoteTool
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
                AlarmTool(appContext, taskRepository),
                TimerTool(appContext, taskRepository),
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
            ),
            permissionGate = toolPermissionStore,
        )
    }

    private fun buildInteractiveChatService(
        settingsProvider: suspend () -> ApiSettings,
        systemPromptProvider: (() -> String?)? = null,
    ): ChatService = OpenAiChatService(
        settingsProvider = settingsProvider,
        toolSchemasProvider = { toolRegistry.schemas() },
        toolExecutor = { name, args ->
            toolRegistry.execute(name, args, origin = ToolOrigin.INTERACTIVE)
        },
        includeTools = true,
        systemPromptProvider = systemPromptProvider,
    )

    val chatService: ChatService by lazy {
        buildInteractiveChatService(
            settingsProvider = { settingsRepository.apiSettings.first() },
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
            toolExecutor = { name, args ->
                toolRegistry.execute(name, args, origin = ToolOrigin.AGENT)
            },
            includeTools = true,
        )
    }

    val voiceOkHttpClient: OkHttpClient by lazy {
        SarvamSttClient.defaultOkHttpClient()
    }

    val apiConnectionTester: ApiConnectionTester by lazy {
        ApiConnectionTester()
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
            systemPromptProvider = { dynamicVoiceSystemPrompt },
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
        )
    }
}
