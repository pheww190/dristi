package com.dristi.app.ui.lively

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.dristi.app.R
import com.dristi.app.core.error.toUserMessage
import com.dristi.app.data.vision.VisionModel
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.domain.voice.SpeechTextSync
import com.dristi.app.domain.voice.VoiceSessionState
import com.dristi.app.platform.vision.VisionCameraPreview
import com.dristi.app.ui.components.ErrorBanner
import com.dristi.app.ui.components.ToolTraceDropdown
import com.dristi.app.ui.theme.DristiRadii

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LivelyScreen(
    uiState: LivelyUiState,
    onStartSession: () -> Unit,
    onStopSession: () -> Unit,
    onToggleLiveText: () -> Unit,
    onSetVideoEnabled: (Boolean) -> Unit,
    onSelectMediaMode: (LivelyMediaMode) -> Unit = {},
    onFlipCamera: () -> Unit = {},
    onRegisterCameraSnapshot: (() -> Bitmap?) -> Unit = {},
    onStartScreenShare: (Int, Intent) -> Unit = { _, _ -> },
    onScreenShareCancelled: () -> Unit = {},
    onPhotoSelected: (Uri) -> Unit = {},
    onSelectVisionModel: (VisionModel) -> Unit = {},
    onVisionPromptChange: (String) -> Unit = {},
    onAskVisionNow: () -> Unit = {},
    onClearVisionError: () -> Unit = {},
    onSelectSpeaker: (String) -> Unit = {},
    onSelectLanguage: (String, Boolean?) -> Unit = { _, _ -> },
    onSetLanguageLocked: (Boolean) -> Unit = {},
    onPreviewSpeaker: (String) -> Unit = {},
    onStopPreview: () -> Unit = {},
    onMicPermissionDenied: () -> Unit,
    onDismissMicPermissionBanner: () -> Unit,
    onCameraPermissionDenied: () -> Unit,
    onDismissCameraPermissionBanner: () -> Unit,
    onCameraUnavailable: () -> Unit,
    onDismissCameraUnavailableBanner: () -> Unit,
    onOpenSettings: () -> Unit,
    onBackClick: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val isActive = uiState.voice.state.isActive
    var showVoicePickerSheet by remember { mutableStateOf(false) }
    var showLanguageSheet by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) onStartSession() else onMicPermissionDenied()
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) onSelectMediaMode(LivelyMediaMode.CAMERA) else onCameraPermissionDenied()
    }

    val screenCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            onStartScreenShare(result.resultCode, data)
        } else {
            onScreenShareCancelled()
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) onPhotoSelected(uri)
    }

    val handleStartStop: () -> Unit = {
        if (isActive) {
            onStopSession()
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                onStartSession()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val handleSelectCamera: () -> Unit = {
        if (uiState.mediaMode == LivelyMediaMode.CAMERA) {
            onSelectMediaMode(LivelyMediaMode.VOICE)
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                onSelectMediaMode(LivelyMediaMode.CAMERA)
            } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
    }

    val handleToggleVideo: () -> Unit = {
        handleSelectCamera()
    }

    val handleStartScreen: () -> Unit = {
        if (uiState.mediaMode == LivelyMediaMode.SCREEN) {
            onSelectMediaMode(LivelyMediaMode.VOICE)
        } else {
            val mgr = context.getSystemService(MediaProjectionManager::class.java)
            if (mgr != null) {
                screenCaptureLauncher.launch(mgr.createScreenCaptureIntent())
            }
        }
    }

    // Keep the screen awake while a Lively session is active.
    // Sessions continue across ON_STOP / screen-off via LivelyVoiceService until explicitly stopped.
    DisposableEffect(view, isActive) {
        view.keepScreenOn = isActive
        onDispose {
            view.keepScreenOn = false
        }
    }

    val hasCameraPermission = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.CAMERA,
    ) == PackageManager.PERMISSION_GRANTED

    val stateLabel = when (uiState.voice.state) {
        VoiceSessionState.IDLE -> stringResource(R.string.lively_state_idle)
        VoiceSessionState.CONNECTING -> stringResource(R.string.voice_state_connecting)
        VoiceSessionState.LISTENING -> stringResource(R.string.voice_state_listening)
        VoiceSessionState.PROCESSING -> stringResource(R.string.voice_state_processing)
        VoiceSessionState.SPEAKING -> stringResource(R.string.voice_state_speaking)
        VoiceSessionState.STOPPED -> stringResource(R.string.voice_state_stopped)
        VoiceSessionState.ERROR -> uiState.voice.error?.toUserMessage(context)
            ?: stringResource(R.string.voice_state_error)
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(56.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        // Keep voice + screen share alive when navigating back during Screen Share.
                        if (isActive && uiState.mediaMode != LivelyMediaMode.SCREEN) {
                            onStopSession()
                        }
                        onBackClick()
                    },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.lively_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { showVoicePickerSheet = true },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_record_voice_over),
                        contentDescription = stringResource(R.string.cd_lively_change_voice),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = stringResource(R.string.cd_lively_settings),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        },
        bottomBar = {
            LivelyBottomBar(
                isActive = isActive,
                liveTextEnabled = uiState.liveTextEnabled,
                videoEnabled = uiState.videoEnabled,
                onToggleLiveText = onToggleLiveText,
                onStartStopClick = handleStartStop,
                onToggleVideo = handleToggleVideo,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Language chip + lock status line (updates live when LLM voice tools run)
            val activeLangCode = uiState.activeLanguageCode
            val activeLangNative = SarvamVoiceConfig.languageNativeName(activeLangCode)
            val activeLangEnglish = SarvamVoiceConfig.languageDisplayName(activeLangCode)
            val isLangLocked = uiState.activeLanguageLocked
            val chipLabel = when {
                isLangLocked -> stringResource(R.string.lively_lang_chip_locked, activeLangNative)
                !uiState.voice.detectedLanguageCode.isNullOrBlank() ->
                    stringResource(R.string.lively_lang_chip_auto_detected, activeLangNative)
                else -> stringResource(R.string.lively_lang_chip_auto, activeLangNative)
            }
            val chipCd = stringResource(R.string.cd_lively_language_chip)
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(DristiRadii.Pill),
                    color = if (isLangLocked) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    contentColor = if (isLangLocked) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier
                        .clip(RoundedCornerShape(DristiRadii.Pill))
                        .clickable(role = Role.Button) { showLanguageSheet = true }
                        .semantics { contentDescription = "$chipCd: $chipLabel" },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isLangLocked) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = chipLabel,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                            maxLines = 1,
                        )
                    }
                }
                if (isLangLocked) {
                    val altLang = if (activeLangCode.equals("ta-IN", ignoreCase = true)) "Hindi" else "Tamil"
                    Text(
                        text = stringResource(R.string.lively_lang_locked_hint, activeLangEnglish, altLang),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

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
            if (uiState.cameraPermissionDeniedBanner) {
                ErrorBanner(
                    message = stringResource(R.string.lively_camera_permission_denied),
                    onClick = onDismissCameraPermissionBanner,
                )
            }
            if (uiState.cameraUnavailableBanner) {
                ErrorBanner(
                    message = stringResource(R.string.lively_camera_unavailable),
                    onClick = onDismissCameraUnavailableBanner,
                )
            }
            if (!uiState.visionError.isNullOrBlank()) {
                ErrorBanner(
                    message = uiState.visionError,
                    onClick = onClearVisionError,
                )
            }

            // Voice is always active as the base layer in Lively.
            // These pills toggle an optional visual context on top of Voice (tap active Camera/Screen to return to voice-only).
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LivelyModePill(
                    label = "Camera",
                    selected = uiState.mediaMode == LivelyMediaMode.CAMERA,
                    modifier = Modifier.weight(1f),
                    onClick = handleSelectCamera,
                )
                LivelyModePill(
                    label = "Screen",
                    selected = uiState.mediaMode == LivelyMediaMode.SCREEN,
                    modifier = Modifier.weight(1f),
                    onClick = handleStartScreen,
                )
                LivelyModePill(
                    label = "Photo",
                    selected = uiState.mediaMode == LivelyMediaMode.PHOTO,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                )
            }

            // Vision model toggle appears whenever a visual source is active
            if (uiState.mediaMode != LivelyMediaMode.VOICE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    VisionModel.entries.forEach { option ->
                        FilterChip(
                            selected = uiState.visionModel == option,
                            onClick = { onSelectVisionModel(option) },
                            label = {
                                Text(
                                    text = "${option.label} · ${option.subtitle}",
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Center stage: camera preview, screen snapshot, photo, or ambient voice orb
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(DristiRadii.Card))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
                contentAlignment = Alignment.Center,
            ) {
                when (uiState.mediaMode) {
                    LivelyMediaMode.CAMERA -> if (hasCameraPermission) {
                        VisionCameraPreview(
                            lensFacing = uiState.lensFacing,
                            modifier = Modifier.fillMaxSize(),
                            onSnapshotProviderReady = onRegisterCameraSnapshot,
                            onUnavailable = onCameraUnavailable,
                        )
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                                .clip(RoundedCornerShape(DristiRadii.Pill))
                                .clickable(onClick = onFlipCamera),
                            shape = RoundedCornerShape(DristiRadii.Pill),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
                        ) {
                            Text(
                                text = "Flip camera",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(DristiRadii.Pill),
                            color = when (uiState.voice.state) {
                                VoiceSessionState.LISTENING -> MaterialTheme.colorScheme.primary.copy(alpha = 0.90f)
                                VoiceSessionState.SPEAKING -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.90f)
                                VoiceSessionState.ERROR -> MaterialTheme.colorScheme.error.copy(alpha = 0.90f)
                                else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.82f)
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp),
                        ) {
                            Text(
                                text = stateLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = when (uiState.voice.state) {
                                    VoiceSessionState.LISTENING -> MaterialTheme.colorScheme.onPrimary
                                    VoiceSessionState.SPEAKING -> MaterialTheme.colorScheme.onTertiary
                                    VoiceSessionState.ERROR -> MaterialTheme.colorScheme.onError
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    } else {
                        LivelyVoiceOrb(
                            voiceState = uiState.voice.state,
                            statusText = stateLabel,
                        )
                    }
                    LivelyMediaMode.SCREEN -> {
                        val screenBmp = uiState.latestScreenPreview
                        if (screenBmp != null && !screenBmp.isRecycled) {
                            Image(
                                bitmap = screenBmp.asImageBitmap(),
                                contentDescription = "Screen preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            LivelyVoiceOrb(
                                voiceState = uiState.voice.state,
                                statusText = "Screen share ready",
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(DristiRadii.Pill),
                            color = Color.Black.copy(alpha = 0.72f),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(12.dp),
                        ) {
                            Text(
                                text = "Screen + Voice · snapshot sent only on turn",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            )
                        }
                    }
                    LivelyMediaMode.PHOTO -> {
                        val photoBmp = uiState.selectedPhotoPreview
                        if (photoBmp != null && !photoBmp.isRecycled) {
                            Image(
                                bitmap = photoBmp.asImageBitmap(),
                                contentDescription = "Selected photo",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Surface(
                                shape = RoundedCornerShape(DristiRadii.Pill),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(12.dp),
                            ) {
                                Text(
                                    text = "Photo + Voice",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(DristiRadii.Pill),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(12.dp)
                                    .clip(RoundedCornerShape(DristiRadii.Pill))
                                    .clickable(role = Role.Button) {
                                        onSelectMediaMode(LivelyMediaMode.VOICE)
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "Remove photo",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "Remove",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        } else {
                            LivelyVoiceOrb(
                                voiceState = uiState.voice.state,
                                statusText = "Pick a photo to inspect",
                            )
                        }
                    }
                    else -> {
                        LivelyVoiceOrb(
                            voiceState = uiState.voice.state,
                            statusText = stateLabel,
                        )
                    }
                }

                // Live transcript / speech-synced reply overlay (always saved to DB)
                androidx.compose.animation.AnimatedVisibility(
                    visible = uiState.liveTextEnabled && (
                        uiState.voice.partialTranscript.isNotBlank() ||
                            !uiState.recentUserTranscript.isNullOrBlank() ||
                            !uiState.recentAssistantReply.isNullOrBlank() ||
                            !uiState.voice.activeToolName.isNullOrBlank() ||
                            uiState.voice.toolCalls.isNotEmpty() ||
                            !uiState.voice.assistantReasoning.isNullOrBlank() ||
                            uiState.voice.state == VoiceSessionState.ERROR
                        ),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(12.dp),
                ) {
                    val captionScrollState = rememberScrollState()
                    val fullAssistantText = uiState.voice.assistantFullText
                        .ifBlank { uiState.recentAssistantReply.orEmpty() }
                    val syncedAssistantText = if (
                        uiState.voice.state == VoiceSessionState.SPEAKING &&
                        uiState.voice.assistantFullText.isNotBlank()
                    ) {
                        SpeechTextSync.revealAtProgress(
                            fullText = fullAssistantText,
                            progress = uiState.voice.assistantSpokenProgress,
                        )
                    } else {
                        fullAssistantText
                    }

                    LaunchedEffect(syncedAssistantText) {
                        if (syncedAssistantText.isNotEmpty()) {
                            captionScrollState.animateScrollTo(captionScrollState.maxValue)
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                                .verticalScroll(captionScrollState)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val userText = uiState.voice.partialTranscript.ifBlank {
                                uiState.recentUserTranscript.orEmpty()
                            }
                            if (userText.isNotBlank()) {
                                Text(
                                    text = stringResource(R.string.lively_you_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = userText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (
                                !uiState.voice.assistantReasoning.isNullOrBlank() ||
                                uiState.voice.toolCalls.isNotEmpty() ||
                                !uiState.voice.activeToolName.isNullOrBlank()
                            ) {
                                ToolTraceDropdown(
                                    reasoning = uiState.voice.assistantReasoning,
                                    toolCalls = uiState.voice.toolCalls,
                                    activeToolName = uiState.voice.activeToolName,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (fullAssistantText.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    val thumb = uiState.lastCapturedThumbnail
                                    if (thumb != null && !thumb.isRecycled && uiState.mediaMode != LivelyMediaMode.VOICE) {
                                        Image(
                                            bitmap = thumb.asImageBitmap(),
                                            contentDescription = "Captured frame",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(RoundedCornerShape(6.dp)),
                                        )
                                    }
                                    Text(
                                        text = buildString {
                                            append(stringResource(R.string.lively_assistant_label))
                                            if (uiState.mediaMode != LivelyMediaMode.VOICE && uiState.lastVisionLatencyMs != null) {
                                                append(" · ${uiState.visionModel.label} · ${uiState.lastVisionLatencyMs} ms")
                                            }
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                if (syncedAssistantText.isNotBlank()) {
                                    Text(
                                        text = syncedAssistantText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                } else if (uiState.voice.state == VoiceSessionState.SPEAKING) {
                                    Text(
                                        text = stringResource(R.string.voice_state_speaking),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (uiState.voice.state == VoiceSessionState.ERROR) {
                                Text(
                                    text = stateLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }

            // Unified text input bar available in ALL media modes (Voice, Camera, Screen, Photo).
            // Routes through VoiceSessionManager so replies speak aloud via TTS like voice turns.
            val isProcessingTurn = uiState.voice.state == VoiceSessionState.PROCESSING || uiState.isAnalyzingView
            val inputPlaceholder = if (uiState.mediaMode == LivelyMediaMode.VOICE) {
                "Type a message (replies aloud)…"
            } else {
                "Type a message or ask about this view…"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = uiState.visionPrompt,
                    onValueChange = onVisionPromptChange,
                    placeholder = { Text(inputPlaceholder, maxLines = 1) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onAskVisionNow() }),
                    shape = RoundedCornerShape(DristiRadii.Pill),
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onAskVisionNow,
                    enabled = !isProcessingTurn && uiState.visionPrompt.isNotBlank(),
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                ) {
                    if (isProcessingTurn) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_up),
                            contentDescription = "Send message",
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
        }
    }

    if (showVoicePickerSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                onStopPreview()
                showVoicePickerSheet = false
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            LivelyVoicePickerSheetContent(
                ttsModel = uiState.activeTtsModel,
                selectedSpeakerId = uiState.activeTtsSpeaker,
                clonedVoiceId = uiState.clonedVoiceId,
                loadingSpeakerId = uiState.loadingSpeakerId,
                playingSpeakerId = uiState.playingSpeakerId,
                previewError = uiState.previewError,
                onSelectSpeaker = { speakerId ->
                    onSelectSpeaker(speakerId)
                    onStopPreview()
                    showVoicePickerSheet = false
                },
                onPreviewSpeaker = onPreviewSpeaker,
                onStopPreview = onStopPreview,
            )
        }
    }

    if (showLanguageSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showLanguageSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            LivelyLanguageSheetContent(
                selectedLanguageCode = uiState.activeLanguageCode,
                languageLocked = uiState.activeLanguageLocked,
                onToggleLock = { locked -> onSetLanguageLocked(locked) },
                onSelectAuto = {
                    onSelectLanguage("auto", false)
                    showLanguageSheet = false
                },
                onSelectLanguage = { code ->
                    onSelectLanguage(code, uiState.activeLanguageLocked)
                    showLanguageSheet = false
                },
                onOpenSettings = {
                    showLanguageSheet = false
                    onOpenSettings()
                },
            )
        }
    }
}

@Composable
private fun LivelyVoiceOrb(
    voiceState: VoiceSessionState,
    statusText: String,
) {
    val isPulsing = voiceState == VoiceSessionState.LISTENING ||
        voiceState == VoiceSessionState.SPEAKING ||
        voiceState == VoiceSessionState.CONNECTING ||
        voiceState == VoiceSessionState.PROCESSING

    val infiniteTransition = rememberInfiniteTransition(label = "lively_orb")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "lively_orb_scale",
    )

    val orbColor = when (voiceState) {
        VoiceSessionState.LISTENING -> MaterialTheme.colorScheme.primary
        VoiceSessionState.SPEAKING -> MaterialTheme.colorScheme.tertiary
        VoiceSessionState.PROCESSING, VoiceSessionState.CONNECTING -> MaterialTheme.colorScheme.secondary
        VoiceSessionState.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.padding(24.dp),
    ) {
        Box(
            modifier = Modifier
                .size(136.dp)
                .scale(if (isPulsing) pulse else 1f)
                .clip(CircleShape)
                .background(orbColor.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(CircleShape)
                    .background(orbColor),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_live),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.titleMedium,
            color = if (voiceState == VoiceSessionState.ERROR) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

@Composable
private fun LivelyBottomBar(
    isActive: Boolean,
    liveTextEnabled: Boolean,
    videoEnabled: Boolean,
    onToggleLiveText: () -> Unit,
    onStartStopClick: () -> Unit,
    onToggleVideo: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left: Live text toggle
        val textCd = stringResource(
            if (liveTextEnabled) R.string.cd_lively_live_text_on else R.string.cd_lively_live_text_off,
        )
        LivelySecondaryControl(
            iconRes = R.drawable.ic_description,
            label = stringResource(R.string.lively_label_text),
            contentDescription = textCd,
            selected = liveTextEnabled,
            onClick = onToggleLiveText,
        )

        // Center (big): Start / Stop
        val centerCd = stringResource(if (isActive) R.string.cd_lively_stop else R.string.cd_lively_start)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(
                        if (isActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                    .clickable(role = Role.Button, onClick = onStartStopClick)
                    .semantics { contentDescription = centerCd },
                contentAlignment = Alignment.Center,
            ) {
                if (isActive) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onError,
                        modifier = Modifier.size(32.dp),
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_mic),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            Text(
                text = stringResource(if (isActive) R.string.lively_label_stop else R.string.lively_label_start),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        // Right: Audio / Audio+Video toggle (back camera only)
        val videoCd = stringResource(
            if (videoEnabled) R.string.cd_lively_audio_video else R.string.cd_lively_audio_only,
        )
        LivelySecondaryControl(
            iconRes = if (videoEnabled) R.drawable.ic_videocam else R.drawable.ic_live,
            label = stringResource(if (videoEnabled) R.string.lively_label_video else R.string.lively_label_audio),
            contentDescription = videoCd,
            selected = videoEnabled,
            onClick = onToggleVideo,
        )
    }
}

@Composable
private fun LivelySecondaryControl(
    iconRes: Int,
    label: String,
    contentDescription: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.width(84.dp),
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(
                    if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                )
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { this.contentDescription = contentDescription },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(24.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LivelyModePill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(DristiRadii.Pill))
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(DristiRadii.Pill),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LivelyVoicePickerSheetContent(
    ttsModel: String,
    selectedSpeakerId: String,
    clonedVoiceId: String = "",
    loadingSpeakerId: String?,
    playingSpeakerId: String?,
    previewError: String?,
    onSelectSpeaker: (String) -> Unit,
    onPreviewSpeaker: (String) -> Unit,
    onStopPreview: () -> Unit,
) {
    val speakers = remember(ttsModel, clonedVoiceId) {
        val base = SarvamVoiceConfig.speakersForModel(ttsModel)
        if (clonedVoiceId.isNotBlank()) {
            listOf(
                SarvamVoiceConfig.TtsSpeakerOption(
                    id = SarvamVoiceConfig.MY_VOICE_SPEAKER_ID,
                    displayName = "My voice (Clone)",
                    gender = "custom",
                    languageHint = "en-IN",
                ),
            ) + base
        } else {
            base
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.lively_voice_picker_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = SarvamVoiceConfig.modelDisplayName(ttsModel),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (!previewError.isNullOrBlank()) {
            Text(
                text = previewError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            speakers.forEach { option ->
                val isSelected = option.id == selectedSpeakerId
                val isLoading = option.id == loadingSpeakerId
                val isPlaying = option.id == playingSpeakerId
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(role = Role.Button) { onSelectSpeaker(option.id) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = option.displayName,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${option.gender} · ${SarvamVoiceConfig.languageDisplayName(option.languageHint)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                if (isPlaying) onStopPreview() else onPreviewSpeaker(option.id)
                            },
                            modifier = Modifier.size(40.dp),
                        ) {
                            when {
                                isLoading -> CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp),
                                )
                                isPlaying -> Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.lively_voice_stop_preview),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                else -> Icon(
                                    imageVector = Icons.Outlined.PlayArrow,
                                    contentDescription = stringResource(R.string.lively_voice_preview),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LivelyLanguageSheetContent(
    selectedLanguageCode: String,
    languageLocked: Boolean,
    onToggleLock: (Boolean) -> Unit,
    onSelectAuto: () -> Unit,
    onSelectLanguage: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.lively_lang_sheet_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            TextButton(onClick = onOpenSettings) {
                Text(stringResource(R.string.lively_lang_open_settings))
            }
        }

        // Lock language switch
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Switch) { onToggleLock(!languageLocked) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = if (languageLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.lively_lang_lock_toggle),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.lively_lang_lock_toggle_desc),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = languageLocked,
                    onCheckedChange = onToggleLock,
                )
            }
        }

        // Auto-detect row
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (!languageLocked) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(role = Role.Button, onClick = onSelectAuto),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.lively_lang_auto_detect),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.lively_lang_auto_detect_desc),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!languageLocked) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SarvamVoiceConfig.LANGUAGE_CATALOG.forEach { info ->
                val isSelected = selectedLanguageCode.equals(info.code, ignoreCase = true)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(role = Role.Button) { onSelectLanguage(info.code) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = info.nativeName,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${info.englishName} · ${info.code}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (isSelected) {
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

