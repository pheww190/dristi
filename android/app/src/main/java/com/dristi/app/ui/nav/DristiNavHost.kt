package com.dristi.app.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.dristi.app.DristiApp
import com.dristi.app.ui.chat.ChatScreen
import com.dristi.app.ui.chat.ChatViewModel
import com.dristi.app.ui.lively.LivelyScreen
import com.dristi.app.ui.lively.LivelySettingsScreen
import com.dristi.app.ui.lively.LivelySettingsViewModel
import com.dristi.app.ui.lively.LivelyViewModel
import com.dristi.app.ui.permissions.PermissionsScreen
import com.dristi.app.ui.permissions.PermissionsViewModel
import com.dristi.app.ui.scheduled.ScheduledTasksScreen
import com.dristi.app.ui.settings.SettingsScreen
import com.dristi.app.ui.settings.SettingsViewModel
import com.dristi.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.first

sealed class DristiRoute(val route: String) {
    data object Chat : DristiRoute("chat")
    data object Permissions : DristiRoute("permissions")
    data object ScheduledTasks : DristiRoute("scheduled_tasks")
    data object Lively : DristiRoute("lively")
    data object LivelySettings : DristiRoute("lively_settings")
    data object Settings : DristiRoute("settings")
}

@Composable
fun DristiNavHost(
    themeMode: ThemeMode,
    onCycleTheme: () -> Unit,
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val container = (context.applicationContext as DristiApp).container

    NavHost(
        navController = navController,
        startDestination = DristiRoute.Chat.route,
    ) {
        composable(DristiRoute.Chat.route) {
            val viewModel: ChatViewModel = viewModel(
                factory = ChatViewModel.Factory(
                    context = context,
                    chatRepository = container.chatRepository,
                    settingsRepository = container.settingsRepository,
                    chatService = container.chatService,
                ),
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val apiKeyProvider: suspend () -> String = remember(container) {
                { container.settingsRepository.apiKey.first() }
            }
            ChatScreen(
                uiState = uiState,
                sttSessionFactory = container.sttClient,
                apiKeyProvider = apiKeyProvider,
                onInputChange = viewModel::onInputChange,
                onSuggestionClick = viewModel::onSuggestionSelected,
                onSendClick = viewModel::sendMessage,
                onRetryClick = viewModel::retryMessage,
                onNewChatClick = viewModel::startNewChat,
                onSelectConversation = viewModel::selectConversation,
                onRenameConversation = viewModel::renameConversation,
                onDeleteConversation = viewModel::deleteConversation,
                onOpenPermissions = { navController.navigate(DristiRoute.Permissions.route) },
                onOpenScheduledTasks = { navController.navigate(DristiRoute.ScheduledTasks.route) },
                onOpenLively = { navController.navigate(DristiRoute.Lively.route) },
                onOpenSettings = { navController.navigate(DristiRoute.Settings.route) },
                onSelectSttEngine = viewModel::selectSttEngine,
                onSetDictating = viewModel::setDictating,
                onDictationResult = viewModel::onDictationResult,
                onDictationError = viewModel::onDictationError,
                onDismissDictationError = viewModel::dismissDictationError,
                onMicPermissionDenied = viewModel::onMicPermissionDenied,
                onDismissMicPermissionBanner = viewModel::dismissMicPermissionBanner,
            )
        }

        composable(DristiRoute.Permissions.route) {
            val viewModel: PermissionsViewModel = viewModel(
                factory = PermissionsViewModel.Factory(
                    toolPermissionStore = container.toolPermissionStore,
                ),
            )
            val enabledIds by viewModel.enabledIds.collectAsStateWithLifecycle()
            PermissionsScreen(
                enabledToolPermissionIds = enabledIds,
                permissionChecker = container.permissionChecker,
                onSetToolPermission = viewModel::setToolPermission,
                onBackClick = { navController.popBackStack() },
            )
        }

        composable(DristiRoute.ScheduledTasks.route) {
            ScheduledTasksScreen(
                onBackClick = { navController.popBackStack() },
            )
        }

        composable(DristiRoute.Lively.route) {
            val viewModel: LivelyViewModel = viewModel(
                factory = LivelyViewModel.Factory(
                    context = context,
                    chatRepository = container.chatRepository,
                    settingsRepository = container.settingsRepository,
                    voiceSessionManager = container.voiceSessionManager,
                ),
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            LivelyScreen(
                uiState = uiState,
                onStartSession = viewModel::startSession,
                onStopSession = viewModel::stopSession,
                onToggleLiveText = viewModel::toggleLiveText,
                onSetVideoEnabled = viewModel::setVideoEnabled,
                onMicPermissionDenied = viewModel::onMicPermissionDenied,
                onDismissMicPermissionBanner = viewModel::dismissMicPermissionBanner,
                onCameraPermissionDenied = viewModel::onCameraPermissionDenied,
                onDismissCameraPermissionBanner = viewModel::dismissCameraPermissionBanner,
                onCameraUnavailable = viewModel::onCameraUnavailable,
                onDismissCameraUnavailableBanner = viewModel::dismissCameraUnavailableBanner,
                onOpenSettings = { navController.navigate(DristiRoute.LivelySettings.route) },
                onBackClick = { navController.popBackStack() },
            )
        }

        composable(DristiRoute.LivelySettings.route) {
            val viewModel: LivelySettingsViewModel = viewModel(
                factory = LivelySettingsViewModel.Factory(
                    settingsRepository = container.settingsRepository,
                    localPreviewPlayer = container.localVoicePreviewPlayer,
                ),
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            LivelySettingsScreen(
                uiState = uiState,
                onSelectTtsModel = viewModel::selectTtsModel,
                onSelectSpeaker = viewModel::selectSpeaker,
                onPreviewSpeaker = viewModel::previewSpeakerLocally,
                onStopPreview = viewModel::stopPreview,
                onToggleAutoDetectLanguage = viewModel::setAutoDetectLanguage,
                onSelectOutputMode = viewModel::selectOutputMode,
                onTtsPaceChange = viewModel::onTtsPaceChange,
                onTtsPitchChange = viewModel::onTtsPitchChange,
                onTtsLoudnessChange = viewModel::onTtsLoudnessChange,
                onTtsTemperatureChange = viewModel::onTtsTemperatureChange,
                onResetVoiceTuning = viewModel::resetVoiceTuningDefaults,
                onToggleBargeIn = viewModel::setBargeInEnabled,
                onSaveVoiceLlmModel = viewModel::saveVoiceLlmModel,
                onSaveVideoModel = viewModel::saveVideoModel,
                onToggleDocumentAi = viewModel::setDocumentAiEnabled,
                onSelectAiMode = viewModel::selectAiMode,
                onSelectDetectionMode = viewModel::selectDetectionMode,
                onSelectDetectionEngine = viewModel::selectDetectionEngine,
                onSelectCropMode = viewModel::selectCropMode,
                onBackClick = { navController.popBackStack() },
            )
        }

        composable(DristiRoute.Settings.route) {
            val viewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(
                    settingsRepository = container.settingsRepository,
                    connectionTester = container.apiConnectionTester,
                    usageStatsStore = container.usageStatsStore,
                ),
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            SettingsScreen(
                uiState = uiState,
                themeMode = themeMode,
                onCycleTheme = onCycleTheme,
                onApiKeyChange = viewModel::onApiKeyChange,
                onRevealApiKey = viewModel::revealApiKeyOnDemand,
                onHideDecryptedKey = viewModel::hideDecryptedKeyFromUi,
                onCopyApiKey = { label -> viewModel.copyApiKey(context, label) },
                onEndpointUrlChange = viewModel::onEndpointUrlChange,
                onModelChange = viewModel::onModelChange,
                onResetDefaults = viewModel::resetConnectionDefaults,
                onSaveClick = viewModel::saveApiSettings,
                onClearClick = viewModel::clearApiKey,
                onSelectLanguage = viewModel::selectLanguage,
                onOpenLivelySettings = { navController.navigate(DristiRoute.LivelySettings.route) },
                onConsumeFeedback = viewModel::consumeFeedback,
                onBackClick = { navController.popBackStack() },
                onTestConnectionClick = { viewModel.testConnection(context) },
                onResetUsageStats = viewModel::resetUsageStats,
            )
        }
    }
}
