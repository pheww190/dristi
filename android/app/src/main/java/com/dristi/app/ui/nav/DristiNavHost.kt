package com.dristi.app.ui.nav

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.net.Uri
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.dristi.app.DristiApp
import com.dristi.app.domain.scheduler.TaskType
import com.dristi.app.ui.chat.ChatScreen
import com.dristi.app.ui.chat.ChatViewModel
import com.dristi.app.ui.lively.LivelyScreen
import com.dristi.app.ui.lively.LivelySettingsScreen
import com.dristi.app.ui.lively.LivelySettingsViewModel
import com.dristi.app.ui.lively.LivelyViewModel
import com.dristi.app.ui.notes.NotesScreen
import com.dristi.app.ui.notes.NotesViewModel
import com.dristi.app.ui.permissions.PermissionsScreen
import com.dristi.app.ui.permissions.PermissionsViewModel
import com.dristi.app.ui.scheduled.ScheduledTasksScreen
import com.dristi.app.ui.scheduled.ScheduledTasksViewModel
import com.dristi.app.ui.settings.SettingsScreen
import com.dristi.app.ui.settings.SettingsViewModel
import com.dristi.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.first

sealed class DristiRoute(val route: String) {
    data object Chat : DristiRoute("chat")
    data object Permissions : DristiRoute("permissions")
    data object ScheduledTasks : DristiRoute("scheduled_tasks")
    data object Lively : DristiRoute("lively?conversationId={conversationId}") {
        const val BASE_ROUTE = "lively"
        const val ARG_CONVERSATION_ID = "conversationId"
        fun createRoute(conversationId: String? = null): String =
            if (conversationId.isNullOrBlank()) BASE_ROUTE
            else "$BASE_ROUTE?$ARG_CONVERSATION_ID=${Uri.encode(conversationId)}"
    }
    data object LivelySettings : DristiRoute("lively_settings")
    data object Notes : DristiRoute("notes")
    data object Settings : DristiRoute("settings")
}

private fun NavHostController.safeNavigate(route: String) {
    val entry = currentBackStackEntry ?: return
    if (entry.lifecycle.currentState != Lifecycle.State.RESUMED) return
    if (currentDestination?.route == route) return
    navigate(route) {
        launchSingleTop = true
    }
}

private fun NavHostController.safePopBackStack() {
    val entry = currentBackStackEntry ?: return
    if (entry.lifecycle.currentState != Lifecycle.State.RESUMED) return
    if (previousBackStackEntry == null) return
    if (currentDestination?.route == DristiRoute.Chat.route) return
    popBackStack()
}

private fun NavHostController.safePopToChat() {
    val entry = currentBackStackEntry ?: return
    if (entry.lifecycle.currentState != Lifecycle.State.RESUMED) return
    if (currentDestination?.route == DristiRoute.Chat.route) return
    popBackStack(DristiRoute.Chat.route, inclusive = false)
}

@Composable
fun DristiNavHost(
    themeMode: ThemeMode,
    onCycleTheme: () -> Unit,
    deepLinkTaskId: String? = null,
    deepLinkTaskType: TaskType? = null,
    onConsumeDeepLink: () -> Unit = {},
    deepLinkNoteId: String? = null,
    onConsumeNoteDeepLink: () -> Unit = {},
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val container = (context.applicationContext as DristiApp).container

    var pendingOpenTask by remember { mutableStateOf<Pair<String, TaskType>?>(null) }
    var pendingOpenNoteId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(deepLinkTaskId, deepLinkTaskType) {
        if (!deepLinkTaskId.isNullOrBlank()) {
            pendingOpenTask = deepLinkTaskId to (deepLinkTaskType ?: TaskType.AI)
            navController.navigate(DristiRoute.ScheduledTasks.route) {
                launchSingleTop = true
            }
            onConsumeDeepLink()
        }
    }

    LaunchedEffect(deepLinkNoteId) {
        if (!deepLinkNoteId.isNullOrBlank()) {
            pendingOpenNoteId = deepLinkNoteId
            navController.navigate(DristiRoute.Notes.route) {
                launchSingleTop = true
            }
            onConsumeNoteDeepLink()
        }
    }

    // Explicit full-screen slide transitions replace Navigation Compose's default
    // predictive scaleOut animation, preventing shrunk/clipped screen overlays on back swipe.
    NavHost(
        navController = navController,
        startDestination = DristiRoute.Chat.route,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        enterTransition = {
            slideInHorizontally(animationSpec = tween(220)) { it / 6 } + fadeIn(animationSpec = tween(180))
        },
        exitTransition = {
            fadeOut(animationSpec = tween(160))
        },
        popEnterTransition = {
            fadeIn(animationSpec = tween(180))
        },
        popExitTransition = {
            slideOutHorizontally(animationSpec = tween(220)) { it } + fadeOut(animationSpec = tween(180))
        },
        predictivePopEnterTransition = { _ ->
            fadeIn(animationSpec = tween(180))
        },
        predictivePopExitTransition = { _ ->
            slideOutHorizontally(animationSpec = tween(220)) { it }
        },
        sizeTransform = null,
    ) {
        composable(DristiRoute.Chat.route) {
            val viewModel: ChatViewModel = viewModel(
                factory = ChatViewModel.Factory(
                    context = context,
                    chatRepository = container.chatRepository,
                    settingsRepository = container.settingsRepository,
                    chatService = container.chatService,
                    documentRepository = container.documentRepository,
                    documentPreprocessor = container.documentPreprocessor,
                    taskRepository = container.taskRepository,
                    noteRepository = container.noteRepository,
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
                confirmationCoordinator = container.confirmationCoordinator,
                onInputChange = viewModel::onInputChange,
                onSuggestionClick = viewModel::onSuggestionSelected,
                onSendClick = viewModel::sendMessage,
                onRetryClick = viewModel::retryMessage,
                onNewChatClick = viewModel::startNewChat,
                onSelectConversation = viewModel::selectConversation,
                onRenameConversation = viewModel::renameConversation,
                onDeleteConversation = viewModel::deleteConversation,
                onOpenPermissions = { navController.safeNavigate(DristiRoute.Permissions.route) },
                onOpenScheduledTasks = { navController.safeNavigate(DristiRoute.ScheduledTasks.route) },
                onOpenLively = { navController.safeNavigate(DristiRoute.Lively.createRoute(null)) },
                onContinueInLively = { id ->
                    navController.safeNavigate(DristiRoute.Lively.createRoute(id))
                },
                onOpenNotes = { navController.safeNavigate(DristiRoute.Notes.route) },
                onOpenSettings = { navController.safeNavigate(DristiRoute.Settings.route) },
                onAttachDocumentUri = viewModel::attachDocumentFromUri,
                onAttachDocumentById = viewModel::attachDocumentById,
                onDeleteChatDocument = viewModel::deleteChatDocument,
                onClearAttachedDocument = viewModel::clearAttachedDocument,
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
                onBackClick = { navController.safePopBackStack() },
            )
        }

        composable(DristiRoute.ScheduledTasks.route) {
            val viewModel: ScheduledTasksViewModel = viewModel(
                factory = ScheduledTasksViewModel.Factory(
                    taskRepository = container.taskRepository,
                    taskScheduler = container.taskScheduler,
                    toolRegistry = container.toolRegistry,
                    toolPermissionStore = container.toolPermissionStore,
                    calendarHelper = container.calendarHelper,
                    permissionChecker = container.permissionChecker,
                    noteRepository = container.noteRepository,
                    reminderScheduler = container.reminderScheduler,
                ),
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val deepLink = pendingOpenTask
            ScheduledTasksScreen(
                uiState = uiState,
                initialOpenTaskId = deepLink?.first,
                initialOpenTaskType = deepLink?.second,
                onSelectTaskForDetail = viewModel::selectTaskForDetail,
                onSaveAiTask = viewModel::saveAiTask,
                onToggleAiTask = viewModel::toggleAiTask,
                onRunAiTaskNow = viewModel::runAiTaskNow,
                onDeleteAiTask = viewModel::deleteAiTask,
                onSaveOfflineTask = viewModel::saveOfflineTask,
                onToggleOfflineTask = viewModel::toggleOfflineTask,
                onRunOfflineTaskNow = viewModel::runOfflineTaskNow,
                onDeleteOfflineTask = viewModel::deleteOfflineTask,
                onRefreshUpcoming = viewModel::refreshUpcomingEvents,
                onDismissDeviceItem = { item -> viewModel.dismissOrDeleteDeviceItem(context, item) },
                onOpenClockForItem = { item -> viewModel.openClockForItem(context, item) },
                onOpenCalendarEvent = { event ->
                    val intent = viewModel.buildOpenEventIntent(event)
                    if (intent != null && intent.resolveActivity(context.packageManager) != null) {
                        try {
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            // Ignore if target calendar app cannot be launched.
                        }
                    }
                },
                onClearFormError = viewModel::clearFormError,
                onBackClick = {
                    pendingOpenTask = null
                    navController.safePopBackStack()
                },
            )
        }

        composable(DristiRoute.Notes.route) {
            val viewModel: NotesViewModel = viewModel(
                factory = NotesViewModel.Factory(
                    noteRepository = container.noteRepository,
                    reminderScheduler = container.reminderScheduler,
                    taskRepository = container.taskRepository,
                ),
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            NotesScreen(
                uiState = uiState,
                initialOpenNoteId = pendingOpenNoteId,
                onSaveNote = viewModel::saveNote,
                onDeleteNote = viewModel::deleteNote,
                onClearFormError = viewModel::clearFormError,
                onBackClick = {
                    pendingOpenNoteId = null
                    navController.safePopBackStack()
                },
            )
        }

        composable(
            route = DristiRoute.Lively.route,
            arguments = listOf(
                navArgument(DristiRoute.Lively.ARG_CONVERSATION_ID) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { backStackEntry ->
            val conversationId = backStackEntry.arguments?.getString(DristiRoute.Lively.ARG_CONVERSATION_ID)
            val viewModel: LivelyViewModel = viewModel(
                factory = LivelyViewModel.Factory(
                    context = context,
                    chatRepository = container.chatRepository,
                    settingsRepository = container.settingsRepository,
                    voiceSessionManager = container.voiceSessionManager,
                    localPreviewPlayer = container.localVoicePreviewPlayer,
                    initialConversationId = conversationId,
                ),
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            LivelyScreen(
                uiState = uiState,
                onStartSession = viewModel::startSession,
                onStopSession = viewModel::stopSession,
                onToggleLiveText = viewModel::toggleLiveText,
                onSetVideoEnabled = viewModel::setVideoEnabled,
                onSelectSpeaker = viewModel::selectSpeaker,
                onPreviewSpeaker = viewModel::previewSpeaker,
                onStopPreview = viewModel::stopPreview,
                onMicPermissionDenied = viewModel::onMicPermissionDenied,
                onDismissMicPermissionBanner = viewModel::dismissMicPermissionBanner,
                onCameraPermissionDenied = viewModel::onCameraPermissionDenied,
                onDismissCameraPermissionBanner = viewModel::dismissCameraPermissionBanner,
                onCameraUnavailable = viewModel::onCameraUnavailable,
                onDismissCameraUnavailableBanner = viewModel::dismissCameraUnavailableBanner,
                onOpenSettings = { navController.safeNavigate(DristiRoute.LivelySettings.route) },
                onBackClick = { navController.safePopBackStack() },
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
                onSelectSttMode = viewModel::selectSttMode,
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
                onBackClick = { navController.safePopBackStack() },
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
                onOpenLivelySettings = { navController.safeNavigate(DristiRoute.LivelySettings.route) },
                onConsumeFeedback = viewModel::consumeFeedback,
                onBackClick = { navController.safePopBackStack() },
                onTestConnectionClick = { viewModel.testConnection(context) },
                onResetUsageStats = viewModel::resetUsageStats,
            )
        }
    }
}
