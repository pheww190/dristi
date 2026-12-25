package com.dristi.app.ui.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dristi.app.R
import com.dristi.app.data.settings.SettingsRepository
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.platform.permissions.PermissionChecker
import com.dristi.app.platform.permissions.PermissionState
import com.dristi.app.ui.components.ConfirmDialog
import com.dristi.app.ui.theme.DristiRadii
import com.dristi.app.ui.theme.ThemeMode
import kotlinx.coroutines.launch

private data class PermissionEntry(
    val permission: String?,
    val specialAccess: SpecialAccess,
    val usedByTools: List<String>,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    themeMode: ThemeMode,
    tools: List<Tool>,
    permissionChecker: PermissionChecker,
    onCycleTheme: () -> Unit,
    onOpenTools: () -> Unit,
    onApiKeyChange: (String) -> Unit,
    onEndpointUrlChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onResetDefaults: () -> Unit,
    onSaveClick: (blankKeyError: String, invalidEndpointError: String, blankModelError: String) -> Unit,
    onClearClick: () -> Unit,
    onSelectLanguage: (String) -> Unit,
    onConsumeFeedback: () -> Unit,
    onBackClick: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var showProfileSheet by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showPermissionsSheet by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var permissionRefreshTick by remember { mutableIntStateOf(0) }
    var pendingPermission by remember { mutableStateOf<String?>(null) }

    val permissionEntries = remember(tools) { buildPermissionEntries(tools) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        pendingPermission?.let { permissionChecker.markAsked(it) }
        pendingPermission = null
        permissionRefreshTick++
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionRefreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val grantedCount = remember(permissionEntries, permissionRefreshTick) {
        permissionEntries.count { entry ->
            entryState(entry, permissionChecker, activity) == PermissionState.Granted
        }
    }

    val savedMessage = stringResource(R.string.settings_saved)
    val clearedMessage = stringResource(R.string.settings_cleared)
    val copiedMessage = stringResource(R.string.settings_copied)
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
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(DristiRadii.Avatar))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.workspace_initials),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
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
                RowDivider()
                SettingsRow(
                    leadingPainter = painterResource(R.drawable.ic_group),
                    label = stringResource(R.string.settings_row_members),
                    value = stringResource(R.string.settings_members_count, tools.size),
                    onClick = onOpenTools,
                    trailingIcon = painterResource(R.drawable.ic_chevron_right),
                )
                RowDivider()
                SettingsRow(
                    leadingPainter = painterResource(R.drawable.ic_workspaces),
                    label = stringResource(R.string.settings_row_workspaces),
                    value = if (permissionEntries.isNotEmpty()) {
                        stringResource(
                            R.string.permissions_summary_granted,
                            grantedCount,
                            permissionEntries.size,
                        )
                    } else {
                        null
                    },
                    onClick = {
                        permissionRefreshTick++
                        showPermissionsSheet = true
                    },
                    trailingIcon = painterResource(R.drawable.ic_chevron_right),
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
                RowDivider()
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
            onDismissRequest = { showProfileSheet = false },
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
                                onClick = { showKey = !showKey },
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
                                onClick = {
                                    val key = uiState.apiKey.trim()
                                    if (key.isEmpty()) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar(nothingToCopyMessage)
                                        }
                                    } else {
                                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                                        val clip = ClipData.newPlainText(clipboardLabel, key).apply {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                description.extras = PersistableBundle().apply {
                                                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                                                }
                                            }
                                        }
                                        clipboard?.setPrimaryClip(clip)
                                        scope.launch {
                                            snackbarHostState.showSnackbar(copiedMessage)
                                        }
                                    }
                                },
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

                TextButton(
                    onClick = onResetDefaults,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.action_reset_defaults))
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

    if (showPermissionsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showPermissionsSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.permissions_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                if (permissionEntries.isEmpty()) {
                    Text(
                        text = stringResource(R.string.permissions_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                } else {
                    GroupedCard {
                        permissionEntries.forEachIndexed { index, entry ->
                            val state = remember(entry, permissionRefreshTick) {
                                entryState(entry, permissionChecker, activity)
                            }
                            if (index > 0) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                            PermissionSheetRow(
                                entry = entry,
                                state = state,
                                onActionClick = {
                                    when {
                                        entry.specialAccess != SpecialAccess.NONE -> {
                                            permissionChecker.buildSpecialAccessIntent(entry.specialAccess)
                                                ?.let { context.startActivity(it) }
                                        }
                                        entry.permission != null && state == PermissionState.PermanentlyDenied -> {
                                            context.startActivity(permissionChecker.buildAppSettingsIntent())
                                        }
                                        entry.permission != null -> {
                                            pendingPermission = entry.permission
                                            permissionLauncher.launch(entry.permission)
                                        }
                                    }
                                },
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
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
private fun RowDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant,
        modifier = Modifier.padding(start = 56.dp),
    )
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

@Composable
private fun PermissionSheetRow(
    entry: PermissionEntry,
    state: PermissionState,
    onActionClick: () -> Unit,
) {
    val name = when (entry.specialAccess) {
        SpecialAccess.DND -> stringResource(R.string.tools_special_dnd)
        SpecialAccess.NOTIFICATION_LISTENER -> stringResource(R.string.tools_special_notifications)
        SpecialAccess.NONE -> entry.permission.orEmpty().substringAfterLast('.')
    }
    val statusText = when (state) {
        PermissionState.Granted -> stringResource(R.string.permissions_status_granted)
        PermissionState.PermanentlyDenied -> stringResource(R.string.permissions_status_permanently_denied)
        PermissionState.Denied,
        PermissionState.NotAsked,
        -> stringResource(R.string.permissions_status_denied)
    }
    val statusColor = if (state == PermissionState.Granted) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.error
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = statusColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.usedByTools.isNotEmpty()) {
                Text(
                    text = stringResource(
                        R.string.permissions_used_by,
                        entry.usedByTools.joinToString(", "),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (state != PermissionState.Granted) {
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
                onClick = onActionClick,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    text = stringResource(
                        if (entry.specialAccess != SpecialAccess.NONE ||
                            state == PermissionState.PermanentlyDenied
                        ) {
                            R.string.action_open_settings
                        } else {
                            R.string.action_grant
                        },
                    ),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

private fun buildPermissionEntries(tools: List<Tool>): List<PermissionEntry> {
    val runtimeMap = linkedMapOf<String, MutableList<String>>()
    val specialMap = linkedMapOf<SpecialAccess, MutableList<String>>()

    for (tool in tools) {
        tool.permission?.let { perm ->
            runtimeMap.getOrPut(perm) { mutableListOf() }.add(tool.name)
        }
        if (tool.specialAccess != SpecialAccess.NONE) {
            specialMap.getOrPut(tool.specialAccess) { mutableListOf() }.add(tool.name)
        }
    }

    val entries = mutableListOf<PermissionEntry>()
    runtimeMap.forEach { (perm, names) ->
        entries.add(PermissionEntry(permission = perm, specialAccess = SpecialAccess.NONE, usedByTools = names))
    }
    specialMap.forEach { (access, names) ->
        entries.add(PermissionEntry(permission = null, specialAccess = access, usedByTools = names))
    }
    return entries
}

private fun entryState(
    entry: PermissionEntry,
    permissionChecker: PermissionChecker,
    activity: Activity?,
): PermissionState = when {
    entry.specialAccess != SpecialAccess.NONE -> permissionChecker.getSpecialAccessState(entry.specialAccess)
    entry.permission != null -> permissionChecker.getRuntimeState(entry.permission, activity)
    else -> PermissionState.Granted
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
