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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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

private val LivelyBackdropTop = Color(0xFF0A0502)
private val LivelyBackdropMid = Color(0xFF1A0B04)
private val LivelyBackdropBottom = Color(0xFF060301)
private val LivelyAmbientBloom = Color(0xFFFF6B1A)
private val LivelyGlassSurface = Color(0x701B0D06)
private val LivelyGlassBorder = Color(0x40FF9E57)
private val LivelyAccentOrange = Color(0xFFFF6B1A)
private val LivelyLiveActive = Color(0xFFD93829)
private val LivelyAmberGlow = Color(0xFFFFB066)
private val LivelyPopupSurface = Color(0xF51A0D07)
private val LivelyPopupBorder = Color(0x55FF9E57)
private val LivelySheetSurface = Color(0xFF1A0E08)
private val LivelySheetCard = Color(0xFF28160D)

/**
 * K5: Full-screen Gemini Live-inspired interface for Lively.
 *
 * - Full-bleed edge-to-edge camera / screen / photo preview (or deep dark atmospheric gradient in voice mode)
 * - Minimal translucent top bar (back/exit, source + language pills, speaker mute, overflow menu)
 * - Subtle animated sparkle assistant glyph + fading scrim captions overlay (no heavy cards/boxes)
 * - Bottom control row: (+) text/attach, camera toggle, wide Live pill, mic mute, (X) end session
 */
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
    onClearPhotoUsedNotice: () -> Unit = {},
    onToggleLivePerception: () -> Unit = {},
    onToggleMicMute: () -> Unit = {},
    onToggleSpeakerMute: () -> Unit = {},
    onToggleTextInput: () -> Unit = {},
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
    val hasVisualSource = uiState.mediaMode != LivelyMediaMode.VOICE
    var showVoicePickerSheet by remember { mutableStateOf(false) }
    var showLanguageSheet by remember { mutableStateOf(false) }
    var showSourcePickerMenu by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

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

    val ensureMicAndStart: () -> Unit = {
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

    val handleStartStop: () -> Unit = {
        if (isActive) onStopSession() else ensureMicAndStart()
    }

    val handleSelectCameraSource: () -> Unit = {
        if (uiState.mediaMode != LivelyMediaMode.CAMERA) {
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

    val handleSelectScreenSource: () -> Unit = {
        if (uiState.mediaMode != LivelyMediaMode.SCREEN) {
            val mgr = context.getSystemService(MediaProjectionManager::class.java)
            if (mgr != null) {
                screenCaptureLauncher.launch(mgr.createScreenCaptureIntent())
            }
        }
    }

    val handleEndAndExit: () -> Unit = {
        if (isActive) onStopSession()
        if (uiState.mediaMode != LivelyMediaMode.VOICE) {
            onSelectMediaMode(LivelyMediaMode.VOICE)
        }
        onBackClick()
    }

    DisposableEffect(view, isActive, hasVisualSource) {
        view.keepScreenOn = isActive || hasVisualSource
        onDispose {
            view.keepScreenOn = false
        }
    }

    val hasCameraPermission = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.CAMERA,
    ) == PackageManager.PERMISSION_GRANTED

    val stateLabel = when (uiState.voice.state) {
        VoiceSessionState.IDLE -> if (hasVisualSource) "Ready" else stringResource(R.string.lively_state_idle)
        VoiceSessionState.CONNECTING -> stringResource(R.string.voice_state_connecting)
        VoiceSessionState.LISTENING -> if (uiState.voice.isMicMuted) "Mic muted" else stringResource(R.string.voice_state_listening)
        VoiceSessionState.PROCESSING -> stringResource(R.string.voice_state_processing)
        VoiceSessionState.SPEAKING -> if (uiState.voice.isSpeakerMuted) "Muted reply" else stringResource(R.string.voice_state_speaking)
        VoiceSessionState.STOPPED -> stringResource(R.string.voice_state_stopped)
        VoiceSessionState.ERROR -> uiState.voice.error?.toUserMessage(context)
            ?: stringResource(R.string.voice_state_error)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(LivelyBackdropTop, LivelyBackdropMid, LivelyBackdropBottom),
                ),
            ),
    ) {
        // 1. Full-bleed edge-to-edge background layer (camera / screen / photo / seamless ambient voice)
        when (uiState.mediaMode) {
            LivelyMediaMode.CAMERA -> if (hasCameraPermission) {
                VisionCameraPreview(
                    lensFacing = uiState.lensFacing,
                    modifier = Modifier.fillMaxSize(),
                    onSnapshotProviderReady = onRegisterCameraSnapshot,
                    onUnavailable = onCameraUnavailable,
                )
            }
            LivelyMediaMode.SCREEN -> {
                val screenBmp = uiState.latestScreenPreview
                if (screenBmp != null && !screenBmp.isRecycled) {
                    Image(
                        bitmap = screenBmp.asImageBitmap(),
                        contentDescription = "Screen preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 72.dp),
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
                }
            }
            LivelyMediaMode.VOICE -> Unit
        }

        // Seamless warm Sarvam-orange radial ambient bloom in Voice mode (zero horizontal band seams)
        if (!hasVisualSource || (uiState.mediaMode == LivelyMediaMode.CAMERA && !hasCameraPermission)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width * 0.5f
                val orbCy = size.height * 0.44f
                val outerR = maxOf(size.width, size.height) * 0.68f
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.00f to LivelyAmbientBloom.copy(alpha = 0.36f),
                            0.28f to Color(0xFFE05212).copy(alpha = 0.22f),
                            0.58f to Color(0xFF6B2206).copy(alpha = 0.10f),
                            1.00f to Color.Transparent,
                        ),
                        center = Offset(cx, orbCy),
                        radius = outerR,
                    ),
                    radius = outerR,
                    center = Offset(cx, orbCy),
                )
                // Soft warm ember wash near bottom control row
                val bottomR = size.width * 0.95f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFFF6B1A).copy(alpha = 0.14f),
                            Color.Transparent,
                        ),
                        center = Offset(cx, size.height * 0.96f),
                        radius = bottomR,
                    ),
                    radius = bottomR,
                    center = Offset(cx, size.height * 0.96f),
                )
            }
        }

        // 2. Soft top & bottom gradient scrims only over live visual feeds so chrome stays readable
        if (hasVisualSource && !(uiState.mediaMode == LivelyMediaMode.CAMERA && !hasCameraPermission)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0x990A0502),
                                0.55f to Color(0x400A0502),
                                1.0f to Color.Transparent,
                            ),
                        ),
                    ),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.35f to Color(0x400A0502),
                                0.72f to Color(0xB3080402),
                                1.0f to Color(0xE0060301),
                            ),
                        ),
                    ),
            )
        }

        // 3. Center Dristi voice indicator (prominent in voice mode, subtle floating dot when viewing)
        if (!hasVisualSource || (uiState.mediaMode == LivelyMediaMode.CAMERA && !hasCameraPermission)) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 84.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                DristiPulseOrb(
                    voiceState = uiState.voice.state,
                    size = 220.dp,
                )
                Text(
                    text = stateLabel,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = if (uiState.voice.state == VoiceSessionState.ERROR) {
                        Color(0xFFFF8A80)
                    } else {
                        Color.White.copy(alpha = 0.88f)
                    },
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            // Subtle floating status dot near upper-center so the video feed stays unobstructed
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 60.dp)
                    .clip(RoundedCornerShape(DristiRadii.Pill))
                    .background(LivelyGlassSurface)
                    .border(0.5.dp, LivelyGlassBorder, RoundedCornerShape(DristiRadii.Pill))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DristiPulseOrb(
                    voiceState = uiState.voice.state,
                    size = 16.dp,
                    compact = true,
                )
                Text(
                    text = when {
                        uiState.isAutoLooking -> "Observing…"
                        else -> stateLabel
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = Color.White.copy(alpha = 0.92f),
                    maxLines = 1,
                )
                if (uiState.mediaMode == LivelyMediaMode.CAMERA || uiState.mediaMode == LivelyMediaMode.SCREEN) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (uiState.livePerceptionEnabled) LivelyAmberGlow else Color.White.copy(alpha = 0.35f)),
                    )
                }
            }
        }

        // 4. Minimal translucent top bar (menu/back, source icon pill, language chip, speaker mute, overflow)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassCircleButton(
                    contentDescription = stringResource(R.string.cd_back),
                    onClick = {
                        // Keep voice + screen share alive when navigating back during Screen Share.
                        if (isActive && uiState.mediaMode != LivelyMediaMode.SCREEN) {
                            onStopSession()
                        }
                        onBackClick()
                    },
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }

                // Top-left pill = single source indicator + source picker (Voice / Camera / Screen / Photo)
                val sourceLabel = when (uiState.mediaMode) {
                    LivelyMediaMode.CAMERA -> "Camera"
                    LivelyMediaMode.SCREEN -> "Screen"
                    LivelyMediaMode.PHOTO -> "Photo"
                    LivelyMediaMode.VOICE -> "Voice"
                }
                val popupItemColors = MenuDefaults.itemColors(
                    textColor = Color.White,
                    leadingIconColor = Color.White.copy(alpha = 0.85f),
                    trailingIconColor = LivelyAccentOrange,
                )
                Box {
                    Surface(
                        shape = RoundedCornerShape(DristiRadii.Pill),
                        color = LivelyGlassSurface,
                        modifier = Modifier
                            .clip(RoundedCornerShape(DristiRadii.Pill))
                            .border(0.5.dp, LivelyGlassBorder, RoundedCornerShape(DristiRadii.Pill))
                            .clickable(role = Role.Button) { showSourcePickerMenu = true }
                            .semantics { contentDescription = "Visual source: $sourceLabel. Tap to switch" },
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            val sourceTint = if (hasVisualSource) LivelyAmberGlow else Color.White.copy(alpha = 0.90f)
                            when (uiState.mediaMode) {
                                LivelyMediaMode.SCREEN -> ScreenShareGlyph(
                                    tint = sourceTint,
                                    modifier = Modifier.size(15.dp),
                                )
                                LivelyMediaMode.CAMERA -> Icon(
                                    painter = painterResource(R.drawable.ic_videocam),
                                    contentDescription = null,
                                    tint = sourceTint,
                                    modifier = Modifier.size(15.dp),
                                )
                                LivelyMediaMode.PHOTO -> Icon(
                                    painter = painterResource(R.drawable.ic_photo),
                                    contentDescription = null,
                                    tint = sourceTint,
                                    modifier = Modifier.size(15.dp),
                                )
                                LivelyMediaMode.VOICE -> Icon(
                                    painter = painterResource(R.drawable.ic_mic),
                                    contentDescription = null,
                                    tint = sourceTint,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                            Text(
                                text = sourceLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Icon(
                                imageVector = Icons.Outlined.KeyboardArrowDown,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = showSourcePickerMenu,
                        onDismissRequest = { showSourcePickerMenu = false },
                        shape = RoundedCornerShape(18.dp),
                        containerColor = LivelyPopupSurface,
                        border = BorderStroke(0.5.dp, LivelyPopupBorder),
                        modifier = Modifier.widthIn(min = 188.dp),
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Voice",
                                    fontWeight = if (uiState.mediaMode == LivelyMediaMode.VOICE) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (uiState.mediaMode == LivelyMediaMode.VOICE) LivelyAmberGlow else Color.White,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_mic),
                                    contentDescription = null,
                                    tint = if (uiState.mediaMode == LivelyMediaMode.VOICE) LivelyAmberGlow else Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            trailingIcon = {
                                if (uiState.mediaMode == LivelyMediaMode.VOICE) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = "Selected",
                                        tint = LivelyAccentOrange,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            },
                            colors = popupItemColors,
                            onClick = {
                                showSourcePickerMenu = false
                                onSelectMediaMode(LivelyMediaMode.VOICE)
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Camera",
                                    fontWeight = if (uiState.mediaMode == LivelyMediaMode.CAMERA) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (uiState.mediaMode == LivelyMediaMode.CAMERA) LivelyAmberGlow else Color.White,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_videocam),
                                    contentDescription = null,
                                    tint = if (uiState.mediaMode == LivelyMediaMode.CAMERA) LivelyAmberGlow else Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            trailingIcon = {
                                if (uiState.mediaMode == LivelyMediaMode.CAMERA) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = "Selected",
                                        tint = LivelyAccentOrange,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            },
                            colors = popupItemColors,
                            onClick = {
                                showSourcePickerMenu = false
                                handleSelectCameraSource()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Screen",
                                    fontWeight = if (uiState.mediaMode == LivelyMediaMode.SCREEN) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (uiState.mediaMode == LivelyMediaMode.SCREEN) LivelyAmberGlow else Color.White,
                                )
                            },
                            leadingIcon = {
                                ScreenShareGlyph(
                                    tint = if (uiState.mediaMode == LivelyMediaMode.SCREEN) LivelyAmberGlow else Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            trailingIcon = {
                                if (uiState.mediaMode == LivelyMediaMode.SCREEN) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = "Selected",
                                        tint = LivelyAccentOrange,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            },
                            colors = popupItemColors,
                            onClick = {
                                showSourcePickerMenu = false
                                handleSelectScreenSource()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Photo",
                                    fontWeight = if (uiState.mediaMode == LivelyMediaMode.PHOTO) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (uiState.mediaMode == LivelyMediaMode.PHOTO) LivelyAmberGlow else Color.White,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_photo),
                                    contentDescription = null,
                                    tint = if (uiState.mediaMode == LivelyMediaMode.PHOTO) LivelyAmberGlow else Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            trailingIcon = {
                                if (uiState.mediaMode == LivelyMediaMode.PHOTO) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = "Selected",
                                        tint = LivelyAccentOrange,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            },
                            colors = popupItemColors,
                            onClick = {
                                showSourcePickerMenu = false
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                        )
                    }
                }

                // Compact language chip: show "Auto" until user actually speaks & a language is detected
                val isLangLocked = uiState.activeLanguageLocked
                val detectedCode = uiState.voice.detectedLanguageCode?.takeIf {
                    uiState.voice.state.isActive && it.isNotBlank()
                }
                val activeLangNative = SarvamVoiceConfig.languageNativeName(
                    if (isLangLocked) uiState.activeLanguageCode else (detectedCode ?: uiState.activeLanguageCode),
                )
                val langChipLabel = when {
                    isLangLocked -> activeLangNative
                    detectedCode != null -> "Auto · $activeLangNative"
                    else -> "Auto"
                }
                val chipCd = stringResource(R.string.cd_lively_language_chip)
                Surface(
                    shape = RoundedCornerShape(DristiRadii.Pill),
                    color = if (isLangLocked) LivelyAccentOrange.copy(alpha = 0.38f) else LivelyGlassSurface,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(DristiRadii.Pill))
                        .border(
                            0.5.dp,
                            if (isLangLocked) LivelyAccentOrange.copy(alpha = 0.80f) else LivelyGlassBorder,
                            RoundedCornerShape(DristiRadii.Pill),
                        )
                        .clickable(role = Role.Button) { showLanguageSheet = true }
                        .semantics { contentDescription = "$chipCd: $langChipLabel" },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (isLangLocked) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                        Text(
                            text = langChipLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Speaker mute / unmute toggle
                GlassCircleButton(
                    contentDescription = if (uiState.voice.isSpeakerMuted) "Unmute speaker" else "Mute speaker",
                    highlighted = uiState.voice.isSpeakerMuted,
                    highlightColor = LivelyLiveActive.copy(alpha = 0.78f),
                    onClick = onToggleSpeakerMute,
                ) {
                    SpeakerGlyph(
                        muted = uiState.voice.isSpeakerMuted,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }

                // Overflow menu (⋮)
                Box {
                    GlassCircleButton(
                        contentDescription = "More options",
                        onClick = { showOverflowMenu = true },
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MoreVert,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    val overflowColors = MenuDefaults.itemColors(
                        textColor = Color.White,
                        leadingIconColor = Color.White.copy(alpha = 0.85f),
                        trailingIconColor = LivelyAccentOrange,
                    )
                    val isLiveVisual = uiState.mediaMode == LivelyMediaMode.CAMERA ||
                        uiState.mediaMode == LivelyMediaMode.SCREEN
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                        shape = RoundedCornerShape(18.dp),
                        containerColor = LivelyPopupSurface,
                        border = BorderStroke(0.5.dp, LivelyPopupBorder),
                        modifier = Modifier.widthIn(min = 244.dp),
                    ) {
                        if (uiState.mediaMode == LivelyMediaMode.CAMERA) {
                            DropdownMenuItem(
                                text = { Text("Flip camera", color = Color.White) },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_camera),
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                colors = overflowColors,
                                onClick = {
                                    showOverflowMenu = false
                                    onFlipCamera()
                                },
                            )
                        }
                        if (isLiveVisual) {
                            DropdownMenuItem(
                                text = { Text("Live auto-look", color = Color.White) },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(
                                            if (uiState.livePerceptionEnabled) R.drawable.ic_visibility else R.drawable.ic_visibility_off,
                                        ),
                                        contentDescription = null,
                                        tint = if (uiState.livePerceptionEnabled) LivelyAmberGlow else Color.White.copy(alpha = 0.65f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                trailingIcon = {
                                    Surface(
                                        shape = RoundedCornerShape(DristiRadii.Pill),
                                        color = if (uiState.livePerceptionEnabled) {
                                            LivelyAccentOrange.copy(alpha = 0.28f)
                                        } else {
                                            Color.White.copy(alpha = 0.12f)
                                        },
                                        border = BorderStroke(
                                            0.5.dp,
                                            if (uiState.livePerceptionEnabled) {
                                                LivelyAccentOrange.copy(alpha = 0.72f)
                                            } else {
                                                Color.White.copy(alpha = 0.22f)
                                            },
                                        ),
                                    ) {
                                        Text(
                                            text = if (uiState.livePerceptionEnabled) "ON" else "OFF",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (uiState.livePerceptionEnabled) LivelyAmberGlow else Color.White.copy(alpha = 0.70f),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                },
                                colors = overflowColors,
                                onClick = {
                                    showOverflowMenu = false
                                    onToggleLivePerception()
                                },
                            )
                        }
                        if (hasVisualSource) {
                            if (isLiveVisual) {
                                HorizontalDivider(
                                    color = LivelyPopupBorder.copy(alpha = 0.35f),
                                    modifier = Modifier.padding(vertical = 4.dp),
                                )
                            }
                            Text(
                                text = "VISION MODEL",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White.copy(alpha = 0.50f),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                            VisionModel.entries.forEach { option ->
                                val selected = uiState.visionModel == option
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = option.label,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (selected) LivelyAmberGlow else Color.White,
                                            )
                                            Text(
                                                text = option.subtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White.copy(alpha = 0.60f),
                                            )
                                        }
                                    },
                                    trailingIcon = {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Outlined.Check,
                                                contentDescription = "Selected",
                                                tint = LivelyAccentOrange,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    },
                                    colors = overflowColors,
                                    onClick = {
                                        showOverflowMenu = false
                                        onSelectVisionModel(option)
                                    },
                                )
                            }
                            HorizontalDivider(
                                color = LivelyPopupBorder.copy(alpha = 0.45f),
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = "Voice",
                                        color = Color.White,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = SarvamVoiceConfig.modelDisplayName(uiState.activeTtsModel),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LivelyAmberGlow.copy(alpha = 0.90f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_record_voice_over),
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            colors = overflowColors,
                            onClick = {
                                showOverflowMenu = false
                                showVoicePickerSheet = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Lively settings", color = Color.White) },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_tune),
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            colors = overflowColors,
                            onClick = {
                                showOverflowMenu = false
                                onOpenSettings()
                            },
                        )
                    }
                }
            }
        }

        // 5. Compact error banners just below the top bar when needed
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 100.dp, start = 16.dp, end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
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
            if (!uiState.visionError.isNullOrBlank()) {
                ErrorBanner(
                    message = uiState.visionError,
                    onClick = onClearVisionError,
                )
            }
            if (uiState.photoUsedNotice) {
                LaunchedEffect(uiState.photoUsedNotice) {
                    delay(3_000L)
                    onClearPhotoUsedNotice()
                }
                Surface(
                    shape = RoundedCornerShape(DristiRadii.Pill),
                    color = LivelyGlassSurface,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .clip(RoundedCornerShape(DristiRadii.Pill))
                        .border(0.5.dp, LivelyAmberGlow.copy(alpha = 0.55f), RoundedCornerShape(DristiRadii.Pill))
                        .clickable { onClearPhotoUsedNotice() },
                ) {
                    Text(
                        text = "Photo used",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = LivelyAmberGlow,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // 6. Bottom stack: fading scrim captions, expandable text/attach overlay, Gemini-style control row
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Live captions overlay (no boxes/cards — clean fading scrim text directly over the video)
            AnimatedVisibility(
                visible = uiState.liveTextEnabled && (
                    uiState.voice.partialTranscript.isNotBlank() ||
                        !uiState.recentUserTranscript.isNullOrBlank() ||
                        !uiState.recentAssistantReply.isNullOrBlank() ||
                        !uiState.voice.activeToolName.isNullOrBlank() ||
                        uiState.voice.toolCalls.isNotEmpty() ||
                        !uiState.voice.assistantReasoning.isNullOrBlank() ||
                        uiState.voice.state == VoiceSessionState.ERROR
                    ),
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(180)),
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
                val textShadow = remember {
                    Shadow(
                        color = Color.Black.copy(alpha = 0.8f),
                        offset = Offset(0f, 1.5f),
                        blurRadius = 6f,
                    )
                }

                LaunchedEffect(syncedAssistantText) {
                    if (syncedAssistantText.isNotEmpty()) {
                        captionScrollState.animateScrollTo(captionScrollState.maxValue)
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .verticalScroll(captionScrollState)
                        .padding(horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val userText = uiState.voice.partialTranscript.ifBlank {
                        uiState.recentUserTranscript.orEmpty()
                    }
                    if (userText.isNotBlank()) {
                        Text(
                            text = userText,
                            style = MaterialTheme.typography.bodyMedium.copy(shadow = textShadow),
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (
                        !uiState.voice.assistantReasoning.isNullOrBlank() ||
                        uiState.voice.toolCalls.isNotEmpty() ||
                        !uiState.voice.activeToolName.isNullOrBlank()
                    ) {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            ToolTraceDropdown(
                                reasoning = uiState.voice.assistantReasoning,
                                toolCalls = uiState.voice.toolCalls,
                                activeToolName = uiState.voice.activeToolName,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    if (syncedAssistantText.isNotBlank()) {
                        Text(
                            text = syncedAssistantText,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.Medium,
                                shadow = textShadow,
                            ),
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else if (uiState.voice.state == VoiceSessionState.SPEAKING) {
                        Text(
                            text = stringResource(R.string.voice_state_speaking),
                            style = MaterialTheme.typography.bodySmall.copy(shadow = textShadow),
                            color = Color.White.copy(alpha = 0.78f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (uiState.voice.state == VoiceSessionState.ERROR) {
                        Text(
                            text = stateLabel,
                            style = MaterialTheme.typography.bodySmall.copy(shadow = textShadow),
                            color = Color(0xFFFF8A80),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // Expandable (+) text composer (clean glass field + send button; no duplicate source chips)
            AnimatedVisibility(
                visible = uiState.showTextInput,
                enter = fadeIn(tween(150)) + slideInVertically { it / 3 },
                exit = fadeOut(tween(120)) + slideOutVertically { it / 3 },
            ) {
                val isProcessingTurn = uiState.voice.state == VoiceSessionState.PROCESSING || uiState.isAnalyzingView
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = uiState.visionPrompt,
                        onValueChange = onVisionPromptChange,
                        placeholder = {
                            Text(
                                text = if (hasVisualSource) "Ask about this view…" else "Type a message…",
                                color = Color.White.copy(alpha = 0.55f),
                                maxLines = 1,
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onAskVisionNow() }),
                        shape = RoundedCornerShape(DristiRadii.Pill),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = LivelyGlassSurface,
                            unfocusedContainerColor = LivelyGlassSurface,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = LivelyAccentOrange.copy(alpha = 0.88f),
                            unfocusedBorderColor = LivelyGlassBorder,
                            cursorColor = LivelyAccentOrange,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (!isProcessingTurn && uiState.visionPrompt.isNotBlank()) LivelyAccentOrange
                                else LivelyGlassSurface,
                            )
                            .clickable(enabled = !isProcessingTurn && uiState.visionPrompt.isNotBlank()) {
                                onAskVisionNow()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isProcessingTurn) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_arrow_up),
                                contentDescription = "Send message",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            // Bottom control row:
            // Idle:   (+) / (⌄) text · [ Live ] · (CC) captions
            // Active: (+) / (⌄) text · [ Stop ] · (Mic) mute · (X) end everything & exit
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (isActive) Arrangement.SpaceBetween else Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
            ) {
                // (+) / (⌄) Toggle text composer (never shows a second X)
                GlassCircleButton(
                    size = 50.dp,
                    contentDescription = if (uiState.showTextInput) "Collapse message box" else "Type a message",
                    highlighted = uiState.showTextInput,
                    highlightColor = Color.White.copy(alpha = 0.25f),
                    onClick = onToggleTextInput,
                ) {
                    Icon(
                        imageVector = if (uiState.showTextInput) Icons.Outlined.KeyboardArrowDown else Icons.Outlined.Add,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }

                // Wide Live / Stop pill
                val pillCd = stringResource(if (isActive) R.string.cd_lively_stop else R.string.cd_lively_start)
                Surface(
                    shape = RoundedCornerShape(DristiRadii.Pill),
                    color = if (isActive) LivelyLiveActive else LivelyAccentOrange,
                    modifier = Modifier
                        .height(54.dp)
                        .width(if (isActive) 128.dp else 140.dp)
                        .clip(RoundedCornerShape(DristiRadii.Pill))
                        .clickable(role = Role.Button, onClick = handleStartStop)
                        .semantics { contentDescription = pillCd },
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_live),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isActive) "Stop" else "Live",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                }

                if (!isActive) {
                    // (CC) Captions toggle when idle
                    GlassCircleButton(
                        size = 50.dp,
                        contentDescription = if (uiState.liveTextEnabled) "Hide live captions" else "Show live captions",
                        highlighted = uiState.liveTextEnabled,
                        highlightColor = LivelyAccentOrange.copy(alpha = 0.34f),
                        onClick = onToggleLiveText,
                    ) {
                        Text(
                            text = "CC",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (uiState.liveTextEnabled) LivelyAmberGlow else Color.White.copy(alpha = 0.65f),
                            maxLines = 1,
                        )
                    }
                } else {
                    // (Mic) Mute / unmute only during an active session
                    GlassCircleButton(
                        size = 50.dp,
                        contentDescription = if (uiState.voice.isMicMuted) "Unmute microphone" else "Mute microphone",
                        highlighted = uiState.voice.isMicMuted,
                        highlightColor = LivelyLiveActive.copy(alpha = 0.85f),
                        onClick = onToggleMicMute,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_mic),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                            if (uiState.voice.isMicMuted) {
                                Canvas(modifier = Modifier.size(22.dp)) {
                                    drawLine(
                                        color = Color.White,
                                        start = Offset(size.width * 0.16f, size.height * 0.16f),
                                        end = Offset(size.width * 0.84f, size.height * 0.84f),
                                        strokeWidth = size.width * 0.095f,
                                        cap = StrokeCap.Round,
                                    )
                                }
                            }
                        }
                    }

                    // (X) Stop everything (including Screen Share) & exit
                    GlassCircleButton(
                        size = 50.dp,
                        contentDescription = "End session",
                        highlighted = true,
                        highlightColor = Color(0xCC2E1F16),
                        onClick = handleEndAndExit,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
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
            containerColor = LivelySheetSurface,
            contentColor = Color.White,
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
            containerColor = LivelySheetSurface,
            contentColor = Color.White,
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
            )
        }
    }
}

@Composable
private fun GlassCircleButton(
    contentDescription: String,
    size: Dp = 40.dp,
    highlighted: Boolean = false,
    highlightColor: Color = LivelyAccentOrange,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (highlighted) highlightColor else LivelyGlassSurface)
            .border(0.5.dp, if (highlighted) Color.Transparent else LivelyGlassBorder, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/**
 * Minimal display/screen glyph so Screen mode doesn't reuse the voice waveform icon.
 */
@Composable
private fun ScreenShareGlyph(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.085f
        // Monitor frame
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.10f, h * 0.16f),
            size = Size(w * 0.80f, h * 0.54f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            style = Stroke(width = stroke),
        )
        // Stand base
        drawLine(
            color = tint,
            start = Offset(w * 0.34f, h * 0.84f),
            end = Offset(w * 0.66f, h * 0.84f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.70f),
            end = Offset(w * 0.50f, h * 0.84f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        // Up arrow inside screen indicating share
        val arrow = Path().apply {
            moveTo(w * 0.50f, h * 0.31f)
            lineTo(w * 0.50f, h * 0.56f)
            moveTo(w * 0.38f, h * 0.42f)
            lineTo(w * 0.50f, h * 0.30f)
            lineTo(w * 0.62f, h * 0.42f)
        }
        drawPath(
            path = arrow,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/**
 * Organic 3-ring wavy audio orb matching the dark monochromatic flowing contour style.
 * Smoothly shifts wave amplitude and subtle tint across [VoiceSessionState] transitions.
 */
@Composable
private fun DristiPulseOrb(
    voiceState: VoiceSessionState,
    size: Dp,
    compact: Boolean = false,
) {
    val isActive = voiceState == VoiceSessionState.LISTENING ||
        voiceState == VoiceSessionState.SPEAKING ||
        voiceState == VoiceSessionState.CONNECTING ||
        voiceState == VoiceSessionState.PROCESSING

    val targetAmp = when (voiceState) {
        VoiceSessionState.SPEAKING -> 0.115f
        VoiceSessionState.LISTENING -> 0.082f
        VoiceSessionState.PROCESSING, VoiceSessionState.CONNECTING -> 0.068f
        VoiceSessionState.ERROR -> 0.036f
        else -> 0.052f
    }
    val waveAmp by animateFloatAsState(
        targetValue = targetAmp,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "lively_wave_amp",
    )

    val targetGlowAlpha = when (voiceState) {
        VoiceSessionState.SPEAKING -> 0.42f
        VoiceSessionState.LISTENING -> 0.36f
        VoiceSessionState.PROCESSING, VoiceSessionState.CONNECTING -> 0.32f
        VoiceSessionState.ERROR -> 0.28f
        else -> 0.28f
    }
    val glowAlpha by animateFloatAsState(
        targetValue = targetGlowAlpha,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "lively_glow_alpha",
    )

    val targetRingColor = when (voiceState) {
        VoiceSessionState.LISTENING -> Color(0xFFFF7A29)
        VoiceSessionState.SPEAKING -> Color(0xFFFFBE73)
        VoiceSessionState.PROCESSING, VoiceSessionState.CONNECTING -> Color(0xFFFFD09E)
        VoiceSessionState.ERROR -> Color(0xFFFF7A70)
        else -> Color(0xFFFF9A4D)
    }
    val ringColor by animateColorAsState(
        targetValue = targetRingColor,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "lively_ring_color",
    )

    val twoPi = (2.0 * PI).toFloat()
    val infiniteTransition = rememberInfiniteTransition(label = "lively_wavy_orb")
    val slowPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = twoPi,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "lively_slow_phase",
    )
    val midPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = twoPi,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4300, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "lively_mid_phase",
    )
    val breath by infiniteTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "lively_breath",
    )

    val wavePath = remember { Path() }

    Box(
        modifier = Modifier
            .size(size)
            .scale(if (isActive && !compact) breath else if (isActive) 1.08f else 1f),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val radius = minOf(this.size.width, this.size.height) / 2f

            if (compact) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ringColor.copy(alpha = if (isActive) 0.45f else 0.25f),
                            ringColor.copy(alpha = 0f),
                        ),
                        center = Offset(cx, cy),
                        radius = radius,
                    ),
                    radius = radius,
                    center = Offset(cx, cy),
                )
                drawCircle(
                    color = if (voiceState == VoiceSessionState.SPEAKING) Color(0xFFFFBE73)
                    else if (voiceState == VoiceSessionState.LISTENING) Color(0xFFFF7A29)
                    else if (voiceState == VoiceSessionState.ERROR) Color(0xFFFF7A70)
                    else ringColor,
                    radius = radius * 0.48f,
                    center = Offset(cx, cy),
                )
            } else {
                // Soft smoky luminous center glow inside the contours
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ringColor.copy(alpha = glowAlpha),
                            ringColor.copy(alpha = glowAlpha * 0.30f),
                            Color.Transparent,
                        ),
                        center = Offset(cx, cy),
                        radius = radius * 0.66f,
                    ),
                    radius = radius * 0.66f,
                    center = Offset(cx, cy),
                )

                val steps = 84
                val dTheta = (2.0 * PI) / steps

                fun buildOrganicRing(
                    baseRadius: Float,
                    amp: Float,
                    p1: Float,
                    p2: Float,
                    p3: Float,
                ) {
                    wavePath.reset()
                    for (i in 0..steps) {
                        val theta = (i * dTheta).toFloat()
                        val mod = 1f +
                            amp * 0.52f * sin(3f * theta + p1) +
                            amp * 0.32f * sin(5f * theta - p2) +
                            amp * 0.24f * cos(2f * theta + p3)
                        val r = baseRadius * mod
                        val x = cx + r * cos(theta)
                        val y = cy + r * sin(theta)
                        if (i == 0) {
                            wavePath.moveTo(x, y)
                        } else {
                            wavePath.lineTo(x, y)
                        }
                    }
                    wavePath.close()
                }

                // Outer faint wavy ring
                buildOrganicRing(
                    baseRadius = radius * 0.82f,
                    amp = waveAmp * 1.15f,
                    p1 = -slowPhase + 1.1f,
                    p2 = midPhase + 0.4f,
                    p3 = slowPhase * 1f + 2.2f,
                )
                drawPath(
                    path = wavePath,
                    color = ringColor.copy(alpha = 0.20f),
                    style = Stroke(
                        width = radius * 0.012f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                // Middle wavy ring
                buildOrganicRing(
                    baseRadius = radius * 0.67f,
                    amp = waveAmp * 1.05f,
                    p1 = midPhase + 2.4f,
                    p2 = -slowPhase + 1.7f,
                    p3 = -midPhase + 0.8f,
                )
                drawPath(
                    path = wavePath,
                    color = ringColor.copy(alpha = 0.42f),
                    style = Stroke(
                        width = radius * 0.016f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                // Inner crisp bright wavy ring with soft diagonal sheen
                buildOrganicRing(
                    baseRadius = radius * 0.51f,
                    amp = waveAmp,
                    p1 = slowPhase,
                    p2 = midPhase,
                    p3 = -slowPhase + 1.5f,
                )
                drawPath(
                    path = wavePath,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            ringColor.copy(alpha = 0.96f),
                            ringColor.copy(alpha = 0.68f),
                            ringColor.copy(alpha = 0.94f),
                        ),
                        start = Offset(cx - radius * 0.5f, cy - radius * 0.5f),
                        end = Offset(cx + radius * 0.5f, cy + radius * 0.5f),
                    ),
                    style = Stroke(
                        width = radius * 0.025f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }
        }
    }
}

/**
 * Minimal vector speaker glyph (with slash when muted) so we don't depend on material-icons-extended.
 */
@Composable
private fun SpeakerGlyph(
    muted: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.085f
        val body = Path().apply {
            moveTo(w * 0.16f, h * 0.38f)
            lineTo(w * 0.34f, h * 0.38f)
            lineTo(w * 0.56f, h * 0.20f)
            lineTo(w * 0.56f, h * 0.80f)
            lineTo(w * 0.34f, h * 0.62f)
            lineTo(w * 0.16f, h * 0.62f)
            close()
        }
        drawPath(body, color = tint)
        if (!muted) {
            drawArc(
                color = tint,
                startAngle = -45f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(w * 0.52f, h * 0.32f),
                size = Size(w * 0.26f, h * 0.36f),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            drawArc(
                color = tint,
                startAngle = -48f,
                sweepAngle = 96f,
                useCenter = false,
                topLeft = Offset(w * 0.50f, h * 0.18f),
                size = Size(w * 0.42f, h * 0.64f),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        } else {
            drawLine(
                color = tint,
                start = Offset(w * 0.66f, h * 0.36f),
                end = Offset(w * 0.90f, h * 0.64f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = tint,
                start = Offset(w * 0.90f, h * 0.36f),
                end = Offset(w * 0.66f, h * 0.64f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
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
                color = Color.White,
            )
            Text(
                text = SarvamVoiceConfig.modelDisplayName(ttsModel),
                style = MaterialTheme.typography.labelMedium,
                color = LivelyAmberGlow,
            )
        }

        if (!previewError.isNullOrBlank()) {
            Text(
                text = previewError,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFFF8A80),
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
                    color = if (isSelected) LivelyAccentOrange.copy(alpha = 0.22f) else LivelySheetCard,
                    border = BorderStroke(
                        0.5.dp,
                        if (isSelected) LivelyAccentOrange.copy(alpha = 0.72f) else LivelyPopupBorder.copy(alpha = 0.30f),
                    ),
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
                                color = if (isSelected) LivelyAmberGlow else Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${option.gender} · ${SarvamVoiceConfig.languageDisplayName(option.languageHint)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.62f),
                                maxLines = 1,
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = LivelyAccentOrange,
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
                                    color = LivelyAmberGlow,
                                    modifier = Modifier.size(18.dp),
                                )
                                isPlaying -> Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.lively_voice_stop_preview),
                                    tint = LivelyAmberGlow,
                                    modifier = Modifier.size(18.dp),
                                )
                                else -> Icon(
                                    imageVector = Icons.Outlined.PlayArrow,
                                    contentDescription = stringResource(R.string.lively_voice_preview),
                                    tint = Color.White.copy(alpha = 0.72f),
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
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.lively_lang_sheet_title),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = LivelySheetCard,
            border = BorderStroke(0.5.dp, LivelyPopupBorder.copy(alpha = 0.30f)),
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
                    tint = if (languageLocked) LivelyAmberGlow else Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.lively_lang_lock_toggle),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = Color.White,
                    )
                    Text(
                        text = stringResource(R.string.lively_lang_lock_toggle_desc),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.62f),
                    )
                }
                Switch(
                    checked = languageLocked,
                    onCheckedChange = onToggleLock,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = LivelyAccentOrange,
                        uncheckedThumbColor = Color.White.copy(alpha = 0.78f),
                        uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
                        uncheckedBorderColor = LivelyPopupBorder.copy(alpha = 0.4f),
                    ),
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (!languageLocked) LivelyAccentOrange.copy(alpha = 0.22f) else LivelySheetCard,
            border = BorderStroke(
                0.5.dp,
                if (!languageLocked) LivelyAccentOrange.copy(alpha = 0.72f) else LivelyPopupBorder.copy(alpha = 0.30f),
            ),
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
                        color = if (!languageLocked) LivelyAmberGlow else Color.White,
                    )
                    Text(
                        text = stringResource(R.string.lively_lang_auto_detect_desc),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.62f),
                    )
                }
                if (!languageLocked) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        tint = LivelyAccentOrange,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        HorizontalDivider(color = LivelyPopupBorder.copy(alpha = 0.35f))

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
                    color = if (isSelected) LivelyAccentOrange.copy(alpha = 0.22f) else LivelySheetCard,
                    border = BorderStroke(
                        0.5.dp,
                        if (isSelected) LivelyAccentOrange.copy(alpha = 0.72f) else LivelyPopupBorder.copy(alpha = 0.30f),
                    ),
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
                                color = if (isSelected) LivelyAmberGlow else Color.White,
                            )
                            Text(
                                text = "${info.englishName} · ${info.code}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.62f),
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = LivelyAccentOrange,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
