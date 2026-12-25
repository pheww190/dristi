package com.dristi.app.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.dristi.app.DristiApp
import com.dristi.app.ui.chat.ChatScreen
import com.dristi.app.ui.chat.ChatViewModel
import com.dristi.app.ui.settings.SettingsScreen
import com.dristi.app.ui.settings.SettingsViewModel
import com.dristi.app.ui.theme.ThemeMode
import com.dristi.app.ui.tools.ToolsScreen
import com.dristi.app.ui.tools.ToolsViewModel

sealed class DristiRoute(val route: String) {
    data object Chat : DristiRoute("chat")
    data object Settings : DristiRoute("settings")
    data object Tools : DristiRoute("tools")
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
            ChatScreen(
                uiState = uiState,
                onInputChange = viewModel::onInputChange,
                onSuggestionClick = viewModel::onSuggestionSelected,
                onSendClick = viewModel::sendMessage,
                onRetryClick = viewModel::retryMessage,
                onNewChatClick = viewModel::startNewChat,
                onSelectConversation = viewModel::selectConversation,
                onRenameConversation = viewModel::renameConversation,
                onDeleteConversation = viewModel::deleteConversation,
                onOpenTools = { navController.navigate(DristiRoute.Tools.route) },
                onOpenSettings = { navController.navigate(DristiRoute.Settings.route) },
            )
        }

        composable(DristiRoute.Settings.route) {
            val viewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(
                    settingsRepository = container.settingsRepository,
                ),
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            SettingsScreen(
                uiState = uiState,
                themeMode = themeMode,
                tools = container.toolRegistry.all(),
                permissionChecker = container.permissionChecker,
                onCycleTheme = onCycleTheme,
                onOpenTools = { navController.navigate(DristiRoute.Tools.route) },
                onApiKeyChange = viewModel::onApiKeyChange,
                onEndpointUrlChange = viewModel::onEndpointUrlChange,
                onModelChange = viewModel::onModelChange,
                onResetDefaults = viewModel::resetConnectionDefaults,
                onSaveClick = viewModel::saveApiSettings,
                onClearClick = viewModel::clearApiKey,
                onSelectLanguage = viewModel::selectLanguage,
                onConsumeFeedback = viewModel::consumeFeedback,
                onBackClick = { navController.popBackStack() },
            )
        }

        composable(DristiRoute.Tools.route) {
            val viewModel: ToolsViewModel = viewModel(
                factory = ToolsViewModel.Factory(
                    context = context,
                    toolRegistry = container.toolRegistry,
                    permissionChecker = container.permissionChecker,
                ),
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            ToolsScreen(
                uiState = uiState,
                permissionChecker = container.permissionChecker,
                onRefreshPermissions = viewModel::refreshPermissions,
                onPermissionRequested = viewModel::markPermissionAsked,
                onParamChange = viewModel::onParamChange,
                onFormatArgsSummary = viewModel::formatArgsSummary,
                onRunTool = viewModel::runTool,
                onBackClick = { navController.popBackStack() },
            )
        }
    }
}
