package com.dristi.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dristi.app.R
import com.dristi.app.data.settings.SettingsRepository
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.ui.components.ConfirmDialog
import com.dristi.app.ui.theme.DristiRadii
import com.dristi.app.ui.theme.ThemeMode
import com.dristi.app.ui.theme.dristiLogoRes
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    themeMode: ThemeMode,
    onCycleTheme: () -> Unit,
    onApiKeyChange: (String) -> Unit,
    onRevealApiKey: () -> Unit,
    onHideDecryptedKey: () -> Unit,
    onCopyApiKey: (clipboardLabel: String) -> Unit,
    onEndpointUrlChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onResetDefaults: () -> Unit,
    onSaveClick: (blankKeyError: String, invalidEndpointError: String, blankModelError: String) -> Unit,
    onClearClick: () -> Unit,
    onSelectLanguage: (String) -> Unit,
    onOpenLivelySettings: () -> Unit,
    onConsumeFeedback: () -> Unit,
    onBackClick: () -> Unit,
    onTestConnectionClick: () -> Unit = {},
    onResetUsageStats: () -> Unit = {},
    onTogglePrismRouter: (Boolean) -> Unit = {},
    onToggleMayuraDisplayText: (Boolean) -> Unit = {},
    onStartVoiceCloneRecording: () -> Unit = {},
    onStopAndCloneVoice: () -> Unit = {},
    onClearClonedVoice: () -> Unit = {},
    onSaveVoiceAgentsConfig: (com.dristi.app.data.settings.VoiceAgentsConfig) -> Unit = {},
    onSaveCoworkAgentId: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showVoiceAgentsDialog by remember { mutableStateOf(false) }
    var showCoworkDialog by remember { mutableStateOf(false) }
    val micPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) onStartVoiceCloneRecording()
    }

    var showProfileSheet by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }

    val savedMessage = stringResource(R.string.settings_saved)
    val clearedMessage = stringResource(R.string.settings_cleared)
    val copiedMessage = stringResource(R.string.settings_copied_clears)
    val nothingToCopyMessage = stringResource(R.string.settings_nothing_to_copy)
    val openLinkError = stringResource(R.string.settings_open_link_error)
    val clipboardLabel = stringResource(R.string.settings_clipboard_label)
    val blankKeyError = stringResource(R.string.settings_api_key_blank_error)
    val invalidEndpointError = stringResource(R.string.settings_endpoint_invalid_error)
    val blankModelError = stringResource(R.string.settings_model_blank_error)
    val termsUrl = stringResource(R.string.settings_terms_url)
    val privacyUrl = stringResource(R.string.settings_privacy_url)

    LaunchedEffect(uiState.feedbackEvent) {
        when (uiState.feedbackEvent) {
            SettingsFeedback.SAVED -> {
                showProfileSheet = false
                snackbarHostState.showSnackbar(savedMessage)
                onConsumeFeedback()
            }
            SettingsFeedback.CLEARED -> {
                snackbarHostState.showSnackbar(clearedMessage)
                onConsumeFeedback()
            }
            SettingsFeedback.COPIED -> {
                snackbarHostState.showSnackbar(copiedMessage)
                onConsumeFeedback()
            }
            SettingsFeedback.NOTHING_TO_COPY -> {
                snackbarHostState.showSnackbar(nothingToCopyMessage)
                onConsumeFeedback()
            }
            null -> Unit
        }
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
                    onClick = onBackClick,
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
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Header card
            GroupedCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 68.dp)
                        .clickable(role = Role.Button, onClick = { showProfileSheet = true })
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(dristiLogoRes()),
                        contentDescription = stringResource(R.string.app_name),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(DristiRadii.Avatar)),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_profile_name),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(
                                if (uiState.hasKey) {
                                    R.string.settings_profile_subtitle_configured
                                } else {
                                    R.string.settings_profile_subtitle_missing
                                },
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // 2. "You"
            SettingsSection(title = stringResource(R.string.settings_section_you)) {
                SettingsRow(
                    leadingIcon = Icons.Outlined.Person,
                    label = stringResource(R.string.settings_row_profile),
                    onClick = { showProfileSheet = true },
                    trailingIcon = painterResource(R.drawable.ic_chevron_right),
                )
            }

            // 3. "Organisation"
            SettingsSection(title = stringResource(R.string.settings_section_organisation)) {
                SettingsRow(
                    leadingPainter = painterResource(R.drawable.ic_tune),
                    label = stringResource(R.string.settings_row_general),
                    value = uiState.languageCode,
                    onClick = { showLanguageDialog = true },
                    trailingIcon = painterResource(R.drawable.ic_chevron_right),
                )
            }

            // 3b. "Lively" (merges all voice, audio, video, detection & crop settings)
            GroupedCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .clickable(role = Role.Button, onClick = onOpenLivelySettings)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_live),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_row_lively),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.settings_row_lively_subtitle),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // 3b-2. "AI & Services" (Phase F)
            SettingsSection(title = stringResource(R.string.settings_section_ai_services)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .clickable(role = Role.Switch) { onTogglePrismRouter(!uiState.prismRouterEnabled) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_prism_router_title),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.settings_prism_router_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = uiState.prismRouterEnabled,
                        onCheckedChange = onTogglePrismRouter,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .clickable(role = Role.Switch) { onToggleMayuraDisplayText(!uiState.mayuraDisplayText) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_mayura_display_title),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.settings_mayura_display_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = uiState.mayuraDisplayText,
                        onCheckedChange = onToggleMayuraDisplayText,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_my_voice_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (uiState.clonedVoiceId.isNotBlank()) {
                            "Active voice ID: ${uiState.clonedVoiceId.take(16)}…"
                        } else {
                            stringResource(R.string.settings_my_voice_desc)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    uiState.voiceCloneStatus?.let { status ->
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (uiState.voiceCloneIsError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                    }
                    if (uiState.isRecordingVoiceSample) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val secs = uiState.recordingSeconds.coerceIn(0, 15)
                            Text(
                                text = String.format(
                                    java.util.Locale.US,
                                    "Recording %02d:%02d / 00:15 (min 5s clear speech)",
                                    secs / 60,
                                    secs % 60,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = { uiState.recordingLevel.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(6.dp),
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !uiState.isCloningVoice,
                            onClick = {
                                if (uiState.isRecordingVoiceSample) {
                                    onStopAndCloneVoice()
                                } else {
                                    val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                                        context,
                                        android.Manifest.permission.RECORD_AUDIO,
                                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        onStartVoiceCloneRecording()
                                    } else {
                                        micPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            },
                        ) {
                            Text(
                                when {
                                    uiState.isCloningVoice -> "Cloning…"
                                    uiState.isRecordingVoiceSample -> stringResource(R.string.settings_my_voice_stop)
                                    else -> stringResource(R.string.settings_my_voice_record)
                                },
                            )
                        }
                        if (uiState.clonedVoiceId.isNotBlank() && !uiState.isRecordingVoiceSample) {
                            OutlinedButton(onClick = onClearClonedVoice) {
                                Text(stringResource(R.string.settings_my_voice_clear))
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsRow(
                    leadingPainter = painterResource(R.drawable.ic_tune),
                    label = stringResource(R.string.settings_voice_agents_title),
                    value = if (uiState.voiceAgentsConfig.isConfigured) "Configured" else "Not set",
                    onClick = { showVoiceAgentsDialog = true },
                    trailingIcon = painterResource(R.drawable.ic_chevron_right),
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsRow(
                    leadingPainter = painterResource(R.drawable.ic_tune),
                    label = stringResource(R.string.settings_cowork_title),
                    value = uiState.coworkAgentId.ifBlank { "Not set" },
                    onClick = { showCoworkDialog = true },
                    trailingIcon = painterResource(R.drawable.ic_chevron_right),
                )
            }

            // 3c. "Credits & Usage"
            SettingsSection(title = stringResource(R.string.settings_credits_section)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (uiState.usageStats.creditsExhausted) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.settings_credits_exhausted_warning),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.settings_credits_balance_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_usage_turns),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = uiState.usageStats.voiceTurns.toString(),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_usage_stt_seconds),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = stringResource(
                                R.string.settings_usage_seconds_fmt,
                                uiState.usageStats.sttAudioSeconds,
                            ),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_usage_tts_chars),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = uiState.usageStats.ttsCharacters.toString(),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = onResetUsageStats) {
                            Text(stringResource(R.string.settings_usage_reset))
                        }
                    }
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(start = 56.dp),
                )
                SettingsRow(
                    leadingPainter = painterResource(R.drawable.ic_open_in_new),
                    label = stringResource(R.string.settings_credits_open_dashboard),
                    trailingIcon = painterResource(R.drawable.ic_chevron_right),
                    trailingContentDescription = stringResource(R.string.cd_open_external),
                    onClick = {
                        if (!openExternalUrl(context, SarvamVoiceConfig.BILLING_DASHBOARD_URL)) {
                            scope.launch { snackbarHostState.showSnackbar(openLinkError) }
                        }
                    },
                )
            }

            // 4. "App"
            SettingsSection(title = stringResource(R.string.settings_section_app)) {
                SettingsRow(
                    leadingPainter = painterResource(R.drawable.ic_palette),
                    label = stringResource(R.string.settings_row_theme),
                    value = stringResource(
                        when (themeMode) {
                            ThemeMode.SYSTEM -> R.string.theme_system
                            ThemeMode.LIGHT -> R.string.theme_light
                            ThemeMode.DARK -> R.string.theme_dark
                        },
                    ),
                    onClick = onCycleTheme,
                )
            }

            // 5. "Legal"
            SettingsSection(title = stringResource(R.string.settings_section_legal)) {
                SettingsRow(
                    leadingPainter = painterResource(R.drawable.ic_description),
                    label = stringResource(R.string.settings_row_terms),
                    trailingIcon = painterResource(R.drawable.ic_open_in_new),
                    trailingContentDescription = stringResource(R.string.cd_open_external),
                    onClick = {
                        if (!openExternalUrl(context, termsUrl)) {
                            scope.launch { snackbarHostState.showSnackbar(openLinkError) }
                        }
                    },
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(start = 56.dp),
                )
                SettingsRow(
                    leadingPainter = painterResource(R.drawable.ic_shield),
                    label = stringResource(R.string.settings_row_privacy),
                    trailingIcon = painterResource(R.drawable.ic_open_in_new),
                    trailingContentDescription = stringResource(R.string.cd_open_external),
                    onClick = {
                        if (!openExternalUrl(context, privacyUrl)) {
                            scope.launch { snackbarHostState.showSnackbar(openLinkError) }
                        }
                    },
                )
            }

            // 6. "Danger Zone"
            SettingsSection(title = stringResource(R.string.settings_section_danger_zone)) {
                SettingsRow(
                    leadingPainter = painterResource(R.drawable.ic_logout),
                    label = stringResource(R.string.settings_row_sign_out),
                    labelColor = MaterialTheme.colorScheme.error,
                    iconTint = MaterialTheme.colorScheme.error,
                    onClick = { showSignOutConfirm = true },
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showProfileSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var showKey by remember { mutableStateOf(false) }

        ModalBottomSheet(
            onDismissRequest = {
                showKey = false
                onHideDecryptedKey()
                showProfileSheet = false
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_section_api),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                OutlinedTextField(
                    value = uiState.apiKey,
                    onValueChange = onApiKeyChange,
                    label = { Text(stringResource(R.string.settings_api_key_label)) },
                    placeholder = if (uiState.hasKey && !uiState.apiKeyLoaded) {
                        { Text("••••••••••••••••") }
                    } else {
                        null
                    },
                    supportingText = {
                        Text(
                            text = uiState.apiKeyError ?: stringResource(R.string.settings_api_key_helper),
                        )
                    },
                    isError = uiState.apiKeyError != null,
                    singleLine = true,
                    visualTransformation = if (showKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        Row {
                            IconButton(
                                onClick = {
                                    if (!showKey) {
                                        onRevealApiKey()
                                    }
                                    showKey = !showKey
                                },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    painter = painterResource(
                                        if (showKey) R.drawable.ic_visibility_off else R.drawable.ic_visibility,
                                    ),
                                    contentDescription = stringResource(
                                        if (showKey) R.string.cd_hide_key else R.string.cd_show_key,
                                    ),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = { onCopyApiKey(clipboardLabel) },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_copy),
                                    contentDescription = stringResource(R.string.cd_copy_key),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = uiState.endpointUrl,
                    onValueChange = onEndpointUrlChange,
                    label = { Text(stringResource(R.string.settings_endpoint_label)) },
                    supportingText = {
                        Text(
                            text = uiState.endpointError ?: stringResource(R.string.settings_endpoint_helper),
                        )
                    },
                    isError = uiState.endpointError != null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = uiState.model,
                    onValueChange = onModelChange,
                    label = { Text(stringResource(R.string.settings_model_label)) },
                    supportingText = uiState.modelError?.let { error -> { Text(error) } },
                    isError = uiState.modelError != null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            onSaveClick(blankKeyError, invalidEndpointError, blankModelError)
                        },
                        shape = RoundedCornerShape(DristiRadii.Pill),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                    OutlinedButton(
                        onClick = onClearClick,
                        shape = RoundedCornerShape(DristiRadii.Pill),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.action_clear))
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onResetDefaults,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.action_reset_defaults))
                    }
                    OutlinedButton(
                        onClick = onTestConnectionClick,
                        enabled = !uiState.isTestingConnection,
                        shape = RoundedCornerShape(DristiRadii.Pill),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (uiState.isTestingConnection) {
                                    R.string.settings_testing_connection
                                } else {
                                    R.string.action_test_connection
                                },
                            ),
                        )
                    }
                }

                when (val status = uiState.connectionTestStatus) {
                    is ConnectionTestStatus.Success -> Text(
                        text = stringResource(R.string.settings_connection_ok, status.model),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    is ConnectionTestStatus.Failure -> Text(
                        text = stringResource(R.string.settings_connection_failed, status.message),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    null -> Unit
                }

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.settings_language_label),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    SettingsRepository.SUPPORTED_LANGUAGE_CODES.forEach { code ->
                        val selected = code == uiState.languageCode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onSelectLanguage(code)
                                    showLanguageDialog = false
                                }
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = {
                                    onSelectLanguage(code)
                                    showLanguageDialog = false
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = languageDisplayLabel(code),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }

    if (showVoiceAgentsDialog) {
        var vaAgentPhone by remember(uiState.voiceAgentsConfig) { mutableStateOf(uiState.voiceAgentsConfig.agentPhoneNumber) }
        var vaUserPhone by remember(uiState.voiceAgentsConfig) { mutableStateOf(uiState.voiceAgentsConfig.userPhoneNumber) }
        var vaOrgId by remember(uiState.voiceAgentsConfig) { mutableStateOf(uiState.voiceAgentsConfig.orgId) }
        var vaWorkspaceId by remember(uiState.voiceAgentsConfig) { mutableStateOf(uiState.voiceAgentsConfig.workspaceId) }
        var vaAppId by remember(uiState.voiceAgentsConfig) { mutableStateOf(uiState.voiceAgentsConfig.appId) }
        var vaAppVersion by remember(uiState.voiceAgentsConfig) { mutableStateOf(uiState.voiceAgentsConfig.appVersion) }
        var vaConnectionId by remember(uiState.voiceAgentsConfig) { mutableStateOf(uiState.voiceAgentsConfig.connectionId) }
        AlertDialog(
            onDismissRequest = { showVoiceAgentsDialog = false },
            title = { Text(stringResource(R.string.settings_voice_agents_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_voice_agents_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(value = vaAgentPhone, onValueChange = { vaAgentPhone = it }, label = { Text("Agent phone (+91...)") }, singleLine = true)
                    OutlinedTextField(value = vaUserPhone, onValueChange = { vaUserPhone = it }, label = { Text("Your phone (+91...)") }, singleLine = true)
                    OutlinedTextField(value = vaOrgId, onValueChange = { vaOrgId = it }, label = { Text("Org ID (optional)") }, singleLine = true)
                    OutlinedTextField(value = vaWorkspaceId, onValueChange = { vaWorkspaceId = it }, label = { Text("Workspace ID (optional)") }, singleLine = true)
                    OutlinedTextField(value = vaAppId, onValueChange = { vaAppId = it }, label = { Text("App ID (optional)") }, singleLine = true)
                    OutlinedTextField(value = vaAppVersion, onValueChange = { vaAppVersion = it }, label = { Text("App version (optional)") }, singleLine = true)
                    OutlinedTextField(value = vaConnectionId, onValueChange = { vaConnectionId = it }, label = { Text("Connection ID (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveVoiceAgentsConfig(
                            com.dristi.app.data.settings.VoiceAgentsConfig(
                                orgId = vaOrgId.trim(),
                                workspaceId = vaWorkspaceId.trim(),
                                appId = vaAppId.trim(),
                                appVersion = vaAppVersion.trim().ifEmpty { "1" },
                                connectionId = vaConnectionId.trim(),
                                agentPhoneNumber = vaAgentPhone.trim(),
                                userPhoneNumber = vaUserPhone.trim(),
                            ),
                        )
                        showVoiceAgentsDialog = false
                    },
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showVoiceAgentsDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showCoworkDialog) {
        var agentIdDraft by remember(uiState.coworkAgentId) { mutableStateOf(uiState.coworkAgentId) }
        AlertDialog(
            onDismissRequest = { showCoworkDialog = false },
            title = { Text(stringResource(R.string.settings_cowork_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_cowork_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = agentIdDraft,
                        onValueChange = { agentIdDraft = it },
                        label = { Text("Managed Agent ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveCoworkAgentId(agentIdDraft.trim())
                        showCoworkDialog = false
                    },
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showCoworkDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showSignOutConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.settings_sign_out_title),
            message = stringResource(R.string.settings_sign_out_message),
            confirmLabel = stringResource(R.string.action_sign_out),
            dismissLabel = stringResource(R.string.action_cancel),
            destructive = true,
            onConfirm = {
                showSignOutConfirm = false
                onClearClick()
            },
            onDismiss = { showSignOutConfirm = false },
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        GroupedCard(content = content)
    }
}

@Composable
private fun GroupedCard(
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(DristiRadii.Card),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun SettingsRow(
    label: String,
    onClick: () -> Unit,
    leadingPainter: Painter? = null,
    leadingIcon: ImageVector? = null,
    value: String? = null,
    trailingIcon: Painter? = null,
    trailingContentDescription: String? = null,
    labelColor: Color = MaterialTheme.colorScheme.onSurface,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            leadingPainter != null -> Icon(
                painter = leadingPainter,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(24.dp),
            )
            leadingIcon != null -> Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!value.isNullOrEmpty()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailingIcon != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                painter = trailingIcon,
                contentDescription = trailingContentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private fun openExternalUrl(context: Context, url: String): Boolean {
    return try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: Exception) {
        false
    }
}

@Composable
private fun languageDisplayLabel(code: String): String {
    val nameRes = when (code) {
        "en-IN" -> R.string.lang_en_in
        "hi-IN" -> R.string.lang_hi_in
        "bn-IN" -> R.string.lang_bn_in
        "ta-IN" -> R.string.lang_ta_in
        "te-IN" -> R.string.lang_te_in
        "mr-IN" -> R.string.lang_mr_in
        "gu-IN" -> R.string.lang_gu_in
        "kn-IN" -> R.string.lang_kn_in
        "ml-IN" -> R.string.lang_ml_in
        "pa-IN" -> R.string.lang_pa_in
        "or-IN" -> R.string.lang_or_in
        else -> R.string.lang_en_in
    }
    return "${stringResource(nameRes)} ($code)"
}
