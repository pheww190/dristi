package com.dristi.app.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dristi.app.R
import com.dristi.app.data.chat.MessageStatus
import com.dristi.app.domain.voice.VoiceSessionState
import com.dristi.app.ui.components.AssistantAvatar
import com.dristi.app.ui.components.ErrorBanner
import com.dristi.app.ui.components.MessageBubble
import com.dristi.app.ui.components.ToolTraceDropdown
import com.dristi.app.ui.components.TypingBubble
import com.dristi.app.ui.components.VoiceSessionBar
import com.dristi.app.ui.history.HistoryDrawerContent
import com.dristi.app.ui.theme.DristiRadii
import com.dristi.app.ui.theme.LocalIsDarkTheme
import com.dristi.app.ui.theme.dristiLogoRes
import kotlinx.coroutines.launch

@Composable
fun ChatScreen(
    uiState: ChatUiState,
    onInputChange: (String) -> Unit,
    onSuggestionClick: (String) -> Unit,
    onSendClick: () -> Unit,
    onRetryClick: (String) -> Unit,
    onNewChatClick: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onRenameConversation: (String, String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenScheduledTasks: () -> Unit,
    onOpenLively: () -> Unit,
    onOpenSettings: () -> Unit,
    onStartVoiceClick: () -> Unit = {},
    onStopVoiceClick: () -> Unit = {},
    onDismissVoiceBar: () -> Unit = {},
    onToggleVoiceOutputMode: () -> Unit = {},
    onMicPermissionDenied: () -> Unit = {},
    onDismissMicPermissionBanner: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val isVoiceActive = uiState.voice.state.isActive
    val showVoiceBar = isVoiceActive || uiState.voice.state == VoiceSessionState.ERROR

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            onStartVoiceClick()
        } else {
            onMicPermissionDenied()
        }
    }

    val handleMicClick: () -> Unit = {
        if (isVoiceActive) {
            onStopVoiceClick()
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                onStartVoiceClick()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val currentIsVoiceActive by rememberUpdatedState(isVoiceActive)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && currentIsVoiceActive) {
                onStopVoiceClick()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val showTyping = uiState.isSending && uiState.messages.firstOrNull()?.status != MessageStatus.STREAMING

    LaunchedEffect(uiState.messages.size, showTyping) {
        if (uiState.messages.isNotEmpty() || showTyping) {
            listState.animateScrollToItem(0)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            HistoryDrawerContent(
                conversations = uiState.conversations,
                activeConversationId = uiState.conversationId,
                onNewChat = {
                    onNewChatClick()
                    scope.launch { drawerState.close() }
                },
                onSelectConversation = { id ->
                    onSelectConversation(id)
                    scope.launch { drawerState.close() }
                },
                onRenameConversation = onRenameConversation,
                onDeleteConversation = onDeleteConversation,
                onOpenPermissions = {
                    scope.launch {
                        drawerState.close()
                        onOpenPermissions()
                    }
                },
                onOpenScheduledTasks = {
                    scope.launch {
                        drawerState.close()
                        onOpenScheduledTasks()
                    }
                },
                onOpenLively = {
                    scope.launch {
                        drawerState.close()
                        onOpenLively()
                    }
                },
                onOpenSettings = {
                    scope.launch {
                        drawerState.close()
                        onOpenSettings()
                    }
                },
            )
        },
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(56.dp)
                        .padding(start = 4.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    IconButton(
                        onClick = { scope.launch { drawerState.open() } },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Menu,
                            contentDescription = stringResource(R.string.cd_history),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!uiState.hasApiKey) {
                        ErrorBanner(
                            message = stringResource(R.string.chat_no_key_banner),
                            onClick = onOpenSettings,
                        )
                    }
                    if (uiState.micPermissionDeniedBanner) {
                        ErrorBanner(
                            message = stringResource(R.string.voice_mic_permission_denied),
                            onClick = onDismissMicPermissionBanner,
                        )
                    }
                    if (showVoiceBar) {
                        VoiceSessionBar(
                            snapshot = uiState.voice,
                            onStopClick = onDismissVoiceBar,
                            onRetryClick = handleMicClick,
                            onToggleOutputMode = onToggleVoiceOutputMode,
                        )
                    }
                    ChatComposer(
                        value = uiState.input,
                        isSending = uiState.isSending,
                        isVoiceActive = isVoiceActive,
                        onValueChange = onInputChange,
                        onMicClick = handleMicClick,
                        onSendClick = onSendClick,
                    )
                }
            },
        ) { innerPadding ->
            if (uiState.messages.isEmpty() && !showTyping) {
                val logoAlpha = if (LocalIsDarkTheme.current) 0.28f else 0.20f
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(modifier = Modifier.weight(0.42f))
                    Image(
                        painter = painterResource(dristiLogoRes()),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(260.dp)
                            .alpha(logoAlpha),
                    )
                    Spacer(modifier = Modifier.weight(0.58f))
                }
            } else {
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 12.dp,
                        bottom = 12.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (showTyping) {
                        item(key = "typing_indicator") {
                            val hasLiveTrace = !uiState.pendingReasoning.isNullOrBlank() ||
                                uiState.pendingToolCalls.isNotEmpty() ||
                                !uiState.activeToolName.isNullOrBlank()
                            if (hasLiveTrace) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Start,
                                    verticalAlignment = Alignment.Bottom,
                                ) {
                                    AssistantAvatar()
                                    Spacer(modifier = Modifier.size(8.dp))
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.weight(1f, fill = false),
                                    ) {
                                        ToolTraceDropdown(
                                            reasoning = uiState.pendingReasoning,
                                            toolCalls = uiState.pendingToolCalls,
                                            activeToolName = uiState.activeToolName,
                                        )
                                        TypingBubble(showAvatar = false)
                                    }
                                }
                            } else {
                                TypingBubble()
                            }
                        }
                    }
                    items(uiState.messages, key = { it.id }) { message ->
                        MessageBubble(
                            message = message,
                            onRetry = if (message.status == MessageStatus.ERROR) {
                                { onRetryClick(message.id) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatComposer(
    value: String,
    isSending: Boolean,
    isVoiceActive: Boolean,
    onValueChange: (String) -> Unit,
    onMicClick: () -> Unit,
    onSendClick: () -> Unit,
) {
    val canSend = value.isNotBlank() && !isSending
    val sendDesc = stringResource(R.string.cd_send)
    val placeholderText = stringResource(R.string.chat_composer_placeholder)
    val textStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        color = MaterialTheme.colorScheme.onSurface,
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(DristiRadii.Composer),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .heightIn(min = 28.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholderText,
                        style = textStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    textStyle = textStyle,
                    maxLines = 5,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = placeholderText },
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = stringResource(R.string.cd_attach),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.size(24.dp),
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                IconButton(
                    onClick = onMicClick,
                    enabled = true,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (isVoiceActive) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                        ),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_mic),
                        contentDescription = stringResource(
                            if (isVoiceActive) R.string.cd_voice_stop else R.string.cd_voice_start,
                        ),
                        tint = if (isVoiceActive) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(24.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(
                            enabled = canSend,
                            role = Role.Button,
                            onClick = onSendClick,
                        )
                        .semantics { contentDescription = sendDesc },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .alpha(if (canSend) 1f else 0.45f)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.outline),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_up),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}
