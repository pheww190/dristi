package com.dristi.app.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.dristi.app.data.chat.AttachmentRouteDecision
import com.dristi.app.data.chat.AttachmentRouteMode
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.chat.ChatModelCatalog
import com.dristi.app.data.chat.ChatModelOption
import com.dristi.app.data.chat.ChatModelProviderGroup
import com.dristi.app.data.chat.MessageAttachment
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dristi.app.R
import com.dristi.app.data.chat.MessageStatus
import com.dristi.app.data.documents.DocumentStatus
import com.dristi.app.data.scheduler.DeviceItemKind
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.SttSessionFactory
import com.dristi.app.domain.lively.SttEngine
import com.dristi.app.domain.scheduler.ScheduleCalculator
import com.dristi.app.domain.tools.ConfirmationCoordinator
import com.dristi.app.domain.voice.DictationEngine
import com.dristi.app.platform.audio.OneShotDictation
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.dristi.app.ui.components.AssistantAvatar
import com.dristi.app.ui.components.AttachmentPreviewDialog
import com.dristi.app.ui.components.ConfirmDialog
import com.dristi.app.ui.components.ErrorBanner
import com.dristi.app.ui.components.MessageBubble
import com.dristi.app.ui.components.ToolTraceDropdown
import com.dristi.app.ui.components.TypingBubble
import com.dristi.app.ui.history.HistoryDrawerContent
import com.dristi.app.ui.theme.DristiRadii
import com.dristi.app.ui.theme.LocalIsDarkTheme
import com.dristi.app.ui.theme.dristiLogoRes
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    uiState: ChatUiState,
    sttSessionFactory: SttSessionFactory? = null,
    dictateEngine: DictationEngine? = null,
    apiKeyProvider: (suspend () -> String)? = null,
    confirmationCoordinator: ConfirmationCoordinator? = null,
    onInputChange: (String) -> Unit,
    onSuggestionClick: (String) -> Unit,
    onSendClick: () -> Unit,
    onStopClick: () -> Unit = {},
    onStopSpeakingClick: () -> Unit = {},
    onReplyToMessage: (ChatMessage) -> Unit = {},
    onClearReplyTarget: () -> Unit = {},
    onRetryClick: (String) -> Unit,
    onNewChatClick: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onRenameConversation: (String, String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenScheduledTasks: () -> Unit,
    onOpenLively: () -> Unit,
    onContinueInLively: (String?) -> Unit = { onOpenLively() },
    onOpenNotes: () -> Unit = {},
    onOpenDocuments: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onAttachDocumentUri: (Uri) -> Unit = {},
    onAttachDocumentById: (String) -> Unit = {},
    onDeleteChatDocument: (String) -> Unit = {},
    onClearAttachedDocument: () -> Unit = {},
    onSetAttachmentRouteMode: (AttachmentRouteMode) -> Unit = {},
    onParseAttachedWithDocumentAi: () -> Unit = {},
    onSelectSttEngine: (SttEngine) -> Unit = {},
    onSetDictating: (Boolean) -> Unit = {},
    onDictationResult: (String) -> Unit = {},
    onDictationError: (String) -> Unit = {},
    onDismissDictationError: () -> Unit = {},
    onMicPermissionDenied: () -> Unit = {},
    onDismissMicPermissionBanner: () -> Unit = {},
    onSetChatVoiceLanguage: (String, Boolean?) -> Unit = { _, _ -> },
    onSetChatVoiceLanguageLocked: (Boolean) -> Unit = {},
    onSetChatVoiceModel: (String) -> Unit = {},
    onSetChatVoiceSpeaker: (String) -> Unit = {},
    onResetChatVoiceSettings: () -> Unit = {},
    onSelectChatModel: (String?) -> Unit = {},
    onRefreshModels: () -> Unit = {},
    attachmentTextFallbackLoader: (suspend (String) -> String?)? = null,
    onTranslateMessage: (messageId: String, targetLanguageCode: String) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val dictation = remember(context, sttSessionFactory, dictateEngine, apiKeyProvider) {
        OneShotDictation(
            context = context,
            sttSessionFactory = sttSessionFactory,
            dictateEngine = dictateEngine,
            apiKeyProvider = apiKeyProvider,
        )
    }

    val startDictation: () -> Unit = {
        onSetDictating(true)
        dictation.start(
            engine = uiState.sttEngine,
            languageCode = uiState.languageCode,
            onResult = onDictationResult,
            onError = onDictationError,
            onFinished = { onSetDictating(false) },
        )
    }

    val stopDictation: () -> Unit = {
        dictation.stop()
        onSetDictating(false)
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startDictation()
        } else {
            onMicPermissionDenied()
        }
    }

    var showAttachSheet by remember { mutableStateOf(false) }
    var showChatMenu by remember { mutableStateOf(false) }
    var showChatFilesSheet by remember { mutableStateOf(false) }
    var showChatSchedulesSheet by remember { mutableStateOf(false) }
    var showChatVoiceSheet by remember { mutableStateOf(false) }
    var showModelSheet by remember { mutableStateOf(false) }
    var previewAttachment by remember { mutableStateOf<MessageAttachment?>(null) }
    var pendingCameraPath by rememberSaveable { mutableStateOf<String?>(null) }

    val attachDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onAttachDocumentUri(uri)
        }
    }

    val pickPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            onAttachDocumentUri(uri)
        }
    }

    val takePhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { saved ->
        val path = pendingCameraPath
        pendingCameraPath = null
        val file = path?.let { File(it) }
        if (saved && file != null && file.exists()) {
            onAttachDocumentUri(Uri.fromFile(file))
        } else {
            file?.delete()
        }
    }

    val launchCamera: () -> Unit = {
        try {
            val dir = File(context.cacheDir, "camera").apply { mkdirs() }
            val photoFile = File(dir, "capture_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                photoFile,
            )
            pendingCameraPath = photoFile.absolutePath
            takePhotoLauncher.launch(uri)
        } catch (e: Exception) {
            pendingCameraPath = null
            onDictationError(e.message ?: "Unable to open camera")
        }
    }

    val cameraPermissionDeniedMsg = stringResource(R.string.attach_camera_permission_denied)
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            launchCamera()
        } else {
            onDictationError(cameraPermissionDeniedMsg)
        }
    }

    val handleMicClick: () -> Unit = {
        if (uiState.isDictating) {
            stopDictation()
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                startDictation()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    DisposableEffect(confirmationCoordinator) {
        confirmationCoordinator?.setUiAttached(true)
        onDispose {
            confirmationCoordinator?.setUiAttached(false)
        }
    }

    val pendingConfirmation = confirmationCoordinator?.pending?.collectAsStateWithLifecycle()?.value

    val currentIsDictating by rememberUpdatedState(uiState.isDictating)
    DisposableEffect(lifecycleOwner, dictation) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && currentIsDictating) {
                stopDictation()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            dictation.release()
        }
    }

    val showTyping = uiState.isSending && uiState.messages.firstOrNull()?.status != MessageStatus.STREAMING

    LaunchedEffect(uiState.messages.size, showTyping) {
        if (uiState.messages.isNotEmpty() || showTyping) {
            listState.animateScrollToItem(0)
        }
    }

    var drawerBusy by remember { mutableStateOf(false) }
    var translateTargetMessageId by remember { mutableStateOf<String?>(null) }

    fun closeDrawerAndRun(action: (() -> Unit)? = null) {
        if (drawerBusy) return
        drawerBusy = true
        scope.launch {
            try {
                if (!drawerState.isClosed) {
                    drawerState.close()
                }
                action?.invoke()
            } finally {
                drawerBusy = false
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            HistoryDrawerContent(
                conversations = uiState.conversations,
                activeConversationId = uiState.conversationId,
                onNewChat = {
                    closeDrawerAndRun { onNewChatClick() }
                },
                onSelectConversation = { id ->
                    closeDrawerAndRun { onSelectConversation(id) }
                },
                onRenameConversation = onRenameConversation,
                onDeleteConversation = onDeleteConversation,
                onOpenPermissions = {
                    closeDrawerAndRun { onOpenPermissions() }
                },
                onOpenScheduledTasks = {
                    closeDrawerAndRun { onOpenScheduledTasks() }
                },
                onOpenLively = {
                    closeDrawerAndRun { onOpenLively() }
                },
                onOpenNotes = {
                    closeDrawerAndRun { onOpenNotes() }
                },
                onOpenDocuments = {
                    closeDrawerAndRun { onOpenDocuments() }
                },
                onOpenSettings = {
                    closeDrawerAndRun { onOpenSettings() }
                },
            )
        },
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(56.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(
                        onClick = {
                            if (drawerBusy || drawerState.isAnimationRunning || drawerState.isOpen) return@IconButton
                            drawerBusy = true
                            scope.launch {
                                try {
                                    drawerState.open()
                                } finally {
                                    drawerBusy = false
                                }
                            }
                        },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Menu,
                            contentDescription = stringResource(R.string.cd_history),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { showChatMenu = true },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = stringResource(R.string.chat_menu_more),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = showChatMenu,
                            onDismissRequest = { showChatMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_menu_files)) },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_description),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                onClick = {
                                    showChatMenu = false
                                    showChatFilesSheet = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_menu_schedules)) },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_schedule),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                onClick = {
                                    showChatMenu = false
                                    showChatSchedulesSheet = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_menu_voice)) },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_record_voice_over),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                onClick = {
                                    showChatMenu = false
                                    showChatVoiceSheet = true
                                },
                            )
                        }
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
                    uiState.dictationError?.let { err ->
                        ErrorBanner(
                            message = err,
                            onClick = onDismissDictationError,
                        )
                    }
                    if (uiState.isDictating) {
                        Surface(
                            shape = RoundedCornerShape(DristiRadii.Pill),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ) {
                            Text(
                                text = "${stringResource(R.string.dictation_listening)} · ${engineDisplayLabel(uiState.sttEngine)}",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                    if (uiState.isAttachingDocument || uiState.attachedDocument != null) {
                        val pendingDoc = uiState.attachedDocument
                        val routeDecision = uiState.activeAttachmentRouteDecision
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(DristiRadii.Pill),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = (if (pendingDoc != null) {
                                        Modifier
                                            .weight(1f, fill = false)
                                            .clip(RoundedCornerShape(DristiRadii.Pill))
                                            .clickable(role = Role.Button) {
                                                previewAttachment = MessageAttachment(
                                                    id = pendingDoc.id,
                                                    title = pendingDoc.title,
                                                    mimeType = pendingDoc.mimeType,
                                                    localPath = pendingDoc.localPath,
                                                )
                                            }
                                    } else {
                                        Modifier
                                    }),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (uiState.isAttachingDocument) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = stringResource(R.string.documents_status_processing),
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                        } else {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_description),
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "${stringResource(R.string.documents_attached_prefix)} ${pendingDoc?.title.orEmpty()}",
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            IconButton(
                                                onClick = onClearAttachedDocument,
                                                modifier = Modifier.size(28.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Close,
                                                    contentDescription = stringResource(R.string.documents_cd_remove_attachment),
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                if (!uiState.isAttachingDocument && pendingDoc != null && routeDecision != null) {
                                    when (routeDecision) {
                                        AttachmentRouteDecision.SEND_DIRECT_VISION -> {
                                            RouteStatusPill(
                                                label = "Vision",
                                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                            RouteActionPill(
                                                label = "Use Doc AI",
                                                onClick = onParseAttachedWithDocumentAi,
                                            )
                                        }
                                        AttachmentRouteDecision.PARSE_WITH_DOCUMENT_AI -> {
                                            RouteStatusPill(
                                                label = if (!pendingDoc.markdown.isNullOrBlank()) "Doc AI ✓" else "Doc AI",
                                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                            )
                                        }
                                        AttachmentRouteDecision.READ_LOCAL_TEXT -> {
                                            RouteStatusPill(
                                                label = "Local",
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            RouteActionPill(
                                                label = "Use Doc AI",
                                                onClick = onParseAttachedWithDocumentAi,
                                            )
                                        }
                                        AttachmentRouteDecision.NEEDS_VISION_OR_DOC_AI -> Unit
                                    }
                                }
                            }

                            if (
                                !uiState.isAttachingDocument &&
                                routeDecision == AttachmentRouteDecision.NEEDS_VISION_OR_DOC_AI
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f),
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "${ChatModelCatalog.shortLabel(uiState.activeModel)} has no vision",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        RouteActionPill(
                                            label = "Use Doc AI",
                                            onClick = onParseAttachedWithDocumentAi,
                                            emphasized = true,
                                        )
                                        RouteActionPill(
                                            label = "Switch model",
                                            onClick = {
                                                onRefreshModels()
                                                showModelSheet = true
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (uiState.isSpeaking) {
                        val stopTint = MaterialTheme.colorScheme.onErrorContainer
                        Surface(
                            shape = RoundedCornerShape(DristiRadii.Pill),
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = stopTint,
                            modifier = Modifier
                                .clip(RoundedCornerShape(DristiRadii.Pill))
                                .clickable(role = Role.Button, onClick = onStopSpeakingClick),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Canvas(modifier = Modifier.size(10.dp)) {
                                    drawRoundRect(
                                        color = stopTint,
                                        topLeft = Offset.Zero,
                                        size = Size(size.width, size.height),
                                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                                    )
                                }
                                Text(
                                    text = "Stop speaking",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                )
                            }
                        }
                    }
                    uiState.replyToMessage?.let { target ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(28.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (target.role == com.dristi.app.data.chat.Role.USER) "Replying to you" else "Replying to Dristi",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = target.text.replace(Regex("\\s+"), " ").trim(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = onClearReplyTarget,
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "Cancel reply",
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                    ChatComposer(
                        value = uiState.input,
                        isSending = uiState.isSending,
                        isDictating = uiState.isDictating,
                        selectedEngine = uiState.sttEngine,
                        activeModel = uiState.activeModel,
                        isModelOverridden = uiState.isModelOverridden,
                        canSendAttachment = uiState.attachedDocument != null,
                        onValueChange = onInputChange,
                        onAttachClick = { showAttachSheet = true },
                        onModelClick = {
                            showModelSheet = true
                            onRefreshModels()
                        },
                        onLivelyClick = { onContinueInLively(uiState.conversationId) },
                        onMicClick = handleMicClick,
                        onSelectSttEngine = onSelectSttEngine,
                        onSendClick = onSendClick,
                        onStopClick = onStopClick,
                    )
                }
            },
        ) { innerPadding ->
            if (uiState.messages.isEmpty() && !showTyping) {
                val logoAlpha = if (LocalIsDarkTheme.current) 0.40f else 0.26f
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
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = {
                                        if (message.status == MessageStatus.COMPLETE && message.text.isNotBlank()) {
                                            translateTargetMessageId = message.id
                                        }
                                    },
                                ),
                        ) {
                            MessageBubble(
                                message = message,
                                onRetry = if (message.status == MessageStatus.ERROR) {
                                    { onRetryClick(message.id) }
                                } else {
                                    null
                                },
                                onReply = if (message.status == MessageStatus.COMPLETE && message.text.isNotBlank()) {
                                    { onReplyToMessage(message) }
                                } else {
                                    null
                                },
                                onAttachmentClick = { attachment ->
                                    previewAttachment = attachment
                                },
                            )
                            if (!message.translatedText.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(DristiRadii.Card),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                    modifier = Modifier
                                        .padding(top = 4.dp, start = 12.dp, end = 12.dp),
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                        Text(
                                            text = message.translatedLanguage?.let {
                                                com.dristi.app.domain.translate.TranslateLanguageCatalog.displayNameFor(it)
                                            } ?: "Translation",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                        Text(
                                            text = message.translatedText,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAttachSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAttachSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            AttachDrawerSheetContent(
                routeMode = uiState.attachmentRouteMode,
                activeModelSupportsVision = uiState.activeModelSupportsVision,
                activeModelLabel = ChatModelCatalog.shortLabel(uiState.activeModel),
                onSelectRouteMode = onSetAttachmentRouteMode,
                onPickPhotos = {
                    showAttachSheet = false
                    pickPhotoLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onTakePhoto = {
                    showAttachSheet = false
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        launchCamera()
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                onPickFiles = {
                    showAttachSheet = false
                    attachDocumentLauncher.launch(
                        arrayOf(
                            "application/pdf",
                            "image/*",
                            "image/tiff",
                            "text/plain",
                            "text/markdown",
                            "text/x-markdown",
                            "application/octet-stream",
                        ),
                    )
                },
            )
        }
    }

    if (showChatFilesSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showChatFilesSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            ChatFilesSheetContent(
                uiState = uiState,
                onUploadClick = {
                    showChatFilesSheet = false
                    attachDocumentLauncher.launch(
                        arrayOf(
                            "application/pdf",
                            "image/*",
                            "image/tiff",
                            "text/plain",
                            "text/markdown",
                            "text/x-markdown",
                            "application/octet-stream",
                        ),
                    )
                },
                onAskDocument = { id ->
                    onAttachDocumentById(id)
                    showChatFilesSheet = false
                },
                onDeleteDocument = onDeleteChatDocument,
            )
        }
    }

    if (showChatSchedulesSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showChatSchedulesSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            ChatSchedulesSheetContent(
                uiState = uiState,
                onOpenScheduledTasks = {
                    showChatSchedulesSheet = false
                    onOpenScheduledTasks()
                },
            )
        }
    }

    if (showChatVoiceSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showChatVoiceSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            ChatVoiceSettingsSheetContent(
                uiState = uiState,
                onSetLanguage = onSetChatVoiceLanguage,
                onSetLanguageLocked = onSetChatVoiceLanguageLocked,
                onSetModel = onSetChatVoiceModel,
                onSetSpeaker = onSetChatVoiceSpeaker,
                onResetToGlobal = onResetChatVoiceSettings,
            )
        }
    }

    if (showModelSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showModelSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            ChatModelPickerSheetContent(
                defaultModelId = uiState.defaultModel,
                activeModelId = uiState.activeModel,
                isOverridden = uiState.isModelOverridden,
                options = uiState.availableModels,
                isLoading = uiState.isLoadingModels,
                onSelectModel = { modelId ->
                    onSelectChatModel(modelId)
                    showModelSheet = false
                },
                onRefresh = onRefreshModels,
            )
        }
    }

    previewAttachment?.let { attachment ->
        AttachmentPreviewDialog(
            attachment = attachment,
            onDismiss = { previewAttachment = null },
            fallbackTextLoader = attachmentTextFallbackLoader,
        )
    }

    translateTargetMessageId?.let { targetId ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { translateTargetMessageId = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.chat_translate_sheet_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                com.dristi.app.domain.translate.TranslateLanguageCatalog.ALL_LANGUAGES.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                onTranslateMessage(targetId, option.code)
                                translateTargetMessageId = null
                            }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(option.displayName, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = if (option.supportsMayura) "Mayura" else "Sarvam",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    pendingConfirmation?.let { req ->
        ConfirmDialog(
            title = req.title,
            message = req.message,
            confirmLabel = req.confirmLabel,
            dismissLabel = stringResource(R.string.action_cancel),
            onConfirm = { confirmationCoordinator?.respond(req.id, true) },
            onDismiss = { confirmationCoordinator?.respond(req.id, false) },
        )
    }
}

@Composable
private fun AttachDrawerSheetContent(
    routeMode: AttachmentRouteMode,
    activeModelSupportsVision: Boolean,
    activeModelLabel: String,
    onSelectRouteMode: (AttachmentRouteMode) -> Unit,
    onPickPhotos: () -> Unit,
    onTakePhoto: () -> Unit,
    onPickFiles: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.attach_sheet_title),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Image & file routing",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (routeMode == AttachmentRouteMode.DOCUMENT_AI) {
                        "Always parse with Sarvam Document AI"
                    } else if (activeModelSupportsVision) {
                        "$activeModelLabel has Vision — images skip Doc AI"
                    } else {
                        "$activeModelLabel has no vision — you'll be asked"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(AttachmentRouteMode.AUTO, AttachmentRouteMode.DOCUMENT_AI).forEach { mode ->
                    val selected = routeMode == mode ||
                        (mode == AttachmentRouteMode.AUTO && routeMode == AttachmentRouteMode.DIRECT_VISION)
                    Surface(
                        shape = RoundedCornerShape(DristiRadii.Pill),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier
                            .clip(RoundedCornerShape(DristiRadii.Pill))
                            .clickable(role = Role.Button) { onSelectRouteMode(mode) },
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AttachOptionTile(
                iconRes = R.drawable.ic_photo,
                title = stringResource(R.string.attach_photos_title),
                subtitle = stringResource(R.string.attach_photos_subtitle),
                onClick = onPickPhotos,
                modifier = Modifier.weight(1f),
            )
            AttachOptionTile(
                iconRes = R.drawable.ic_camera,
                title = stringResource(R.string.attach_camera_title),
                subtitle = stringResource(R.string.attach_camera_subtitle),
                onClick = onTakePhoto,
                modifier = Modifier.weight(1f),
            )
            AttachOptionTile(
                iconRes = R.drawable.ic_folder,
                title = stringResource(R.string.attach_files_title),
                subtitle = stringResource(R.string.attach_files_subtitle),
                onClick = onPickFiles,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun RouteStatusPill(
    label: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(DristiRadii.Pill),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun RouteActionPill(
    label: String,
    onClick: () -> Unit,
    emphasized: Boolean = false,
) {
    Surface(
        shape = RoundedCornerShape(DristiRadii.Pill),
        color = if (emphasized) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        contentColor = if (emphasized) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        modifier = Modifier
            .clip(RoundedCornerShape(DristiRadii.Pill))
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun AttachOptionTile(
    iconRes: Int,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChatFilesSheetContent(
    uiState: ChatUiState,
    onUploadClick: () -> Unit,
    onAskDocument: (String) -> Unit,
    onDeleteDocument: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.chat_menu_files),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            TextButton(onClick = onUploadClick) {
                Text(stringResource(R.string.chat_files_upload))
            }
        }
        if (uiState.chatDocuments.isEmpty()) {
            Text(
                text = stringResource(R.string.chat_files_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        } else {
            uiState.chatDocuments.forEach { doc ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_description),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = doc.title,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = doc.statusEnum().name.lowercase().replaceFirstChar { it.uppercase() } +
                                    (doc.pageCount?.let { " · $it p" } ?: ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (doc.statusEnum() == DocumentStatus.DONE) {
                            TextButton(onClick = { onAskDocument(doc.id) }) {
                                Text(stringResource(R.string.chat_files_ask))
                            }
                        }
                        IconButton(onClick = { onDeleteDocument(doc.id) }) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = stringResource(R.string.action_delete),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatSchedulesSheetContent(
    uiState: ChatUiState,
    onOpenScheduledTasks: () -> Unit,
) {
    val formatter = remember { SimpleDateFormat("EEE, MMM d · HH:mm", Locale.getDefault()) }
    val hasAny = uiState.chatScheduledTasks.isNotEmpty() ||
        uiState.chatOfflineTasks.isNotEmpty() ||
        uiState.chatDeviceItems.isNotEmpty() ||
        uiState.chatNotes.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.chat_menu_schedules),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (!hasAny) {
            Text(
                text = stringResource(R.string.chat_schedules_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            if (uiState.chatDeviceItems.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.chat_schedules_section_device),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                uiState.chatDeviceItems.forEach { item ->
                    val kindLabel = when (item.kindEnum()) {
                        DeviceItemKind.ALARM -> stringResource(R.string.device_item_kind_alarm)
                        DeviceItemKind.TIMER -> stringResource(R.string.device_item_kind_timer)
                        DeviceItemKind.CALENDAR_EVENT -> stringResource(R.string.device_item_kind_calendar)
                        DeviceItemKind.REMINDER -> stringResource(R.string.device_item_kind_reminder)
                    }
                    val subtitle = buildString {
                        append(kindLabel)
                        item.timeMs?.let { append(" · ").append(formatter.format(Date(it))) }
                        append(" · ").append(item.status.lowercase().replaceFirstChar { it.uppercase() })
                    }
                    ChatScheduleRow(title = item.title, subtitle = subtitle)
                }
            }
            if (uiState.chatScheduledTasks.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.chat_schedules_section_ai),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                uiState.chatScheduledTasks.forEach { task ->
                    ChatScheduleRow(
                        title = task.title,
                        subtitle = ScheduleCalculator.formatSummary(task.scheduleSpec()),
                    )
                }
            }
            if (uiState.chatOfflineTasks.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.chat_schedules_section_offline),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                uiState.chatOfflineTasks.forEach { task ->
                    ChatScheduleRow(
                        title = task.title,
                        subtitle = "${task.toolName} · ${ScheduleCalculator.formatSummary(task.scheduleSpec())}",
                    )
                }
            }
            if (uiState.chatNotes.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.chat_schedules_section_notes),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                uiState.chatNotes.forEach { note ->
                    val subtitle = note.remindAt?.let { formatter.format(Date(it)) } ?: note.reminderState
                    ChatScheduleRow(title = note.title, subtitle = subtitle)
                }
            }
        }
        Button(
            onClick = onOpenScheduledTasks,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.chat_schedules_open_all))
        }
    }
}

@Composable
private fun ChatScheduleRow(title: String, subtitle: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatComposer(
    value: String,
    isSending: Boolean,
    isDictating: Boolean,
    selectedEngine: SttEngine,
    activeModel: String,
    isModelOverridden: Boolean,
    canSendAttachment: Boolean,
    onValueChange: (String) -> Unit,
    onAttachClick: () -> Unit,
    onModelClick: () -> Unit,
    onLivelyClick: () -> Unit,
    onMicClick: () -> Unit,
    onSelectSttEngine: (SttEngine) -> Unit,
    onSendClick: () -> Unit,
    onStopClick: () -> Unit = {},
) {
    val canSend = (value.isNotBlank() || canSendAttachment) && !isSending
    val sendDesc = stringResource(R.string.cd_send)
    val micDesc = stringResource(if (isDictating) R.string.cd_dictate_stop else R.string.cd_dictate_start)
    val placeholderText = stringResource(R.string.chat_composer_placeholder)
    val textStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        color = MaterialTheme.colorScheme.onSurface,
    )
    var showEngineMenu by remember { mutableStateOf(false) }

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
                    onClick = onAttachClick,
                    enabled = !isSending,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = stringResource(R.string.cd_attach),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }

                // Per-chat model selector chip next to (+) button
                val modelLabel = remember(activeModel) { ChatModelCatalog.shortLabel(activeModel) }
                Surface(
                    shape = RoundedCornerShape(DristiRadii.Pill),
                    color = if (isModelOverridden) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    border = BorderStroke(
                        0.5.dp,
                        if (isModelOverridden) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                    ),
                    modifier = Modifier
                        .heightIn(min = 34.dp)
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(DristiRadii.Pill))
                        .clickable(enabled = !isSending, role = Role.Button, onClick = onModelClick)
                        .semantics { contentDescription = "Model: $modelLabel. Tap to change for this chat" },
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = modelLabel,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = if (isModelOverridden) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(
                            imageVector = Icons.Outlined.KeyboardArrowDown,
                            contentDescription = null,
                            tint = if (isModelOverridden) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                IconButton(
                    onClick = onLivelyClick,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_live),
                        contentDescription = stringResource(R.string.chat_continue_in_lively),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }

                Box {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (isDictating) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            )
                            .combinedClickable(
                                role = Role.Button,
                                onClick = onMicClick,
                                onLongClick = { showEngineMenu = true },
                            )
                            .semantics { contentDescription = micDesc },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_mic),
                            contentDescription = null,
                            tint = if (isDictating) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(24.dp),
                        )
                    }

                    DropdownMenu(
                        expanded = showEngineMenu,
                        onDismissRequest = { showEngineMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(R.string.dictation_picker_title),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            onClick = {},
                            enabled = false,
                        )
                        SttEngine.entries.forEach { engine ->
                            val isSelected = engine == selectedEngine
                            DropdownMenuItem(
                                text = { Text(engineDisplayLabel(engine)) },
                                trailingIcon = if (isSelected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = {
                                    onSelectSttEngine(engine)
                                    showEngineMenu = false
                                },
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(
                            enabled = isSending || canSend,
                            role = Role.Button,
                            onClick = if (isSending) onStopClick else onSendClick,
                        )
                        .semantics { contentDescription = if (isSending) "Stop" else sendDesc },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSending) {
                        val stopIconColor = MaterialTheme.colorScheme.onErrorContainer
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.errorContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.size(14.dp)) {
                                drawRoundRect(
                                    color = stopIconColor,
                                    topLeft = Offset.Zero,
                                    size = Size(size.width, size.height),
                                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                                )
                            }
                        }
                    } else {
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
}

@Composable
private fun engineDisplayLabel(engine: SttEngine): String = stringResource(
    when (engine) {
        SttEngine.ANDROID_ON_DEVICE -> R.string.dictation_engine_android
        SttEngine.GOOGLE -> R.string.dictation_engine_google
        SttEngine.SARVAM -> R.string.dictation_engine_sarvam
        SttEngine.SARVAM_DICTATE -> R.string.dictation_engine_sarvam_dictate
    },
)

@Composable
private fun ChatVoiceSettingsSheetContent(
    uiState: ChatUiState,
    onSetLanguage: (String, Boolean?) -> Unit,
    onSetLanguageLocked: (Boolean) -> Unit,
    onSetModel: (String) -> Unit,
    onSetSpeaker: (String) -> Unit,
    onResetToGlobal: () -> Unit,
) {
    val effective = uiState.effectiveVoiceSettings
    val hasOverride = uiState.chatVoiceOverride?.hasAnyOverride == true
    val hasConversation = !uiState.conversationId.isNullOrBlank()
    val speakers = remember(effective.ttsModel) {
        SarvamVoiceConfig.speakersForModel(effective.ttsModel)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.chat_voice_sheet_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(
                        when {
                            !hasConversation -> R.string.chat_voice_new_chat_note
                            hasOverride -> R.string.chat_voice_using_custom
                            else -> R.string.chat_voice_using_global
                        },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (hasOverride && hasConversation) {
                TextButton(onClick = onResetToGlobal) {
                    Text(stringResource(R.string.chat_voice_use_global))
                }
            }
        }

        // Language + Lock
        Text(
            text = stringResource(R.string.chat_voice_language_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = hasConversation, role = Role.Switch) {
                        onSetLanguageLocked(!effective.languageLocked)
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = if (effective.languageLocked) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.lively_lang_lock_toggle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = effective.languageLocked,
                    onCheckedChange = onSetLanguageLocked,
                    enabled = hasConversation,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 180.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SarvamVoiceConfig.LANGUAGE_CATALOG.forEach { lang ->
                val selected = effective.languageCode.equals(lang.code, ignoreCase = true)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = hasConversation, role = Role.Button) {
                            onSetLanguage(lang.code, effective.languageLocked)
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${lang.nativeName} · ${lang.englishName}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // TTS Model (shows supported languages)
        Text(
            text = stringResource(R.string.chat_voice_model_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SarvamVoiceConfig.SUPPORTED_TTS_MODELS.forEach { model ->
                val selected = effective.ttsModel == model.id
                val langNames = model.supportedLanguages.joinToString(", ") {
                    SarvamVoiceConfig.languageDisplayName(it)
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = hasConversation, role = Role.Button) {
                            onSetModel(model.id)
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = model.displayName,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.lively_model_languages_fmt, langNames),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Speaker picker
        Text(
            text = stringResource(R.string.chat_voice_speaker_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 220.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            speakers.forEach { speaker ->
                val selected = effective.ttsSpeaker == speaker.id
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = hasConversation, role = Role.Button) {
                            onSetSpeaker(speaker.id)
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = speaker.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${speaker.gender} · ${SarvamVoiceConfig.languageDisplayName(speaker.languageHint)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatModelPickerSheetContent(
    defaultModelId: String,
    activeModelId: String,
    isOverridden: Boolean,
    options: List<ChatModelOption>,
    isLoading: Boolean,
    onSelectModel: (String?) -> Unit,
    onRefresh: () -> Unit,
) {
    val grouped = remember(options) {
        ChatModelProviderGroup.entries.mapNotNull { group ->
            val items = options.filter { it.group == group }
            if (items.isEmpty()) null else group to items
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Model for this chat",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Default from Settings: $defaultModelId",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isLoading) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(20.dp),
                )
            } else {
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Refresh models from API",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Explicit "Use Settings default" row
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (!isOverridden) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(role = Role.Button) { onSelectModel(null) },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Use Settings default",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = defaultModelId,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!isOverridden) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 380.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            grouped.forEach { (group, groupOptions) ->
                Text(
                    text = group.label.uppercase(Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp, top = 4.dp),
                )
                groupOptions.forEach { option ->
                    val isSelected = isOverridden && option.id == activeModelId
                    val isDefaultMatch = !isOverridden && option.id == defaultModelId
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected || isDefaultMatch) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(role = Role.Button) { onSelectModel(option.id) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = option.displayName,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (isSelected || isDefaultMatch) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (option.supportsVision) {
                                        Surface(
                                            shape = RoundedCornerShape(DristiRadii.Pill),
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        ) {
                                            Text(
                                                text = "Vision",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${option.id} · ${option.subtitle}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isSelected || isDefaultMatch) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}


