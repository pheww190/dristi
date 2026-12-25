package com.dristi.app.di

import android.content.Context
import com.dristi.app.data.chat.ChatDatabase
import com.dristi.app.data.chat.ChatRepository
import com.dristi.app.data.chat.OpenAiChatService
import com.dristi.app.data.settings.SettingsRepository
import com.dristi.app.data.settings.ToolPermissionStore
import com.dristi.app.domain.chat.ChatService
import com.dristi.app.domain.tools.ToolRegistry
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

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(appContext)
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
}
