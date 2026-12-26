package com.dristi.app.di

import android.content.Context
import com.dristi.app.data.chat.ChatDatabase
import com.dristi.app.data.chat.ChatRepository
import com.dristi.app.data.chat.OpenAiChatService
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
import com.dristi.app.domain.tools.ToolRegistry
import com.dristi.app.domain.voice.VoiceSessionManager
import com.dristi.app.platform.audio.AudioPlayer
import com.dristi.app.platform.audio.AudioRecorder
import com.dristi.app.platform.audio.LocalVoicePreviewPlayer
import com.dristi.app.platform.permissions.PermissionChecker
import com.dristi.app.platform.tools.AlarmTool
import com.dristi.app.platform.tools.CallLogTool
import com.dristi.app.platform.tools.ContactsTool
import com.dristi.app.platform.tools.DismissNotificationTool
import com.dristi.app.platform.tools.DndTool
import com.dristi.app.platform.tools.ListNotificationsTool
import com.dristi.app.platform.tools.ReadSmsTool
import com.dristi.app.platform.tools.SendNotificationTool
import com.dristi.app.platform.tools.SendSmsTool
import com.dristi.app.platform.tools.SettingsTool
import com.dristi.app.platform.tools.TimerTool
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

    val chatDatabase: ChatDatabase by lazy {
        ChatDatabase.create(appContext)
    }

    val chatRepository: ChatRepository by lazy {
        ChatRepository(chatDatabase.chatDao())
    }

    val permissionChecker: PermissionChecker by lazy {
        PermissionChecker(appContext)
    }

    val toolRegistry: ToolRegistry by lazy {
        ToolRegistry(
            tools = listOf(
                AlarmTool(appContext),
                TimerTool(appContext),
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
            ),
            permissionGate = toolPermissionStore,
        )
    }

    val chatService: ChatService by lazy {
        OpenAiChatService(
            apiSettingsFlow = settingsRepository.apiSettings,
            toolSchemasProvider = { toolRegistry.schemas() },
            toolExecutor = toolRegistry::execute,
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
        OpenAiChatService(
            settingsProvider = {
                val base = settingsRepository.apiSettings.first()
                val voice = settingsRepository.voiceSettings.first()
                ApiSettings(
                    apiKey = base.apiKey,
                    endpointUrl = base.endpointUrl,
                    model = voice.voiceModel.ifBlank { SarvamVoiceConfig.VOICE_LLM_MODEL },
                )
            },
            includeTools = false,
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
