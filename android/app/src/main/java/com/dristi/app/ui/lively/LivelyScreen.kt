package com.dristi.app.ui.lively

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dristi.app.R
import com.dristi.app.core.error.toUserMessage
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.domain.voice.SpeechTextSync
import com.dristi.app.domain.voice.VoiceSessionState
import com.dristi.app.platform.audio.BackCameraPreview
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
    onSelectSpeaker: (String) -> Unit = {},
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
    val lifecycleOwner = LocalLifecycleOwner.current
    val isActive = uiState.voice.state.isActive
    var showVoicePickerSheet by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) onStartSession() else onMicPermissionDenied()
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) onSetVideoEnabled(true) else onCameraPermissionDenied()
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

    val handleToggleVideo: () -> Unit = {
        if (uiState.videoEnabled) {
            onSetVideoEnabled(false)
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                onSetVideoEnabled(true)
            } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
    }

    val currentIsActive by rememberUpdatedState(isActive)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && currentIsActive) {
                onStopSession()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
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
            ) {
                IconButton(
                    onClick = {
                        if (isActive) onStopSession()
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

            // Center stage: back camera preview (Audio+Video) or ambient voice orb (Audio only)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(DristiRadii.Card))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
                contentAlignment = Alignment.Center,
            ) {
                if (uiState.videoEnabled && hasCameraPermission) {
                    BackCameraPreview(
                        modifier = Modifier.fillMaxSize(),
                        onUnavailable = onCameraUnavailable,
                    )
                    Surface(
                        shape = RoundedCornerShape(DristiRadii.Pill),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.lively_back_camera_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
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
                                Text(
                                    text = stringResource(R.string.lively_assistant_label),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary,
                                )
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
                ttsModel = uiState.ttsModel,
                selectedSpeakerId = uiState.ttsSpeaker,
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
private fun LivelyVoicePickerSheetContent(
    ttsModel: String,
    selectedSpeakerId: String,
    loadingSpeakerId: String?,
    playingSpeakerId: String?,
    previewError: String?,
    onSelectSpeaker: (String) -> Unit,
    onPreviewSpeaker: (String) -> Unit,
    onStopPreview: () -> Unit,
) {
    val speakers = remember(ttsModel) { SarvamVoiceConfig.speakersForModel(ttsModel) }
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
                                text = "${option.gender} · ${option.languageHint}",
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
