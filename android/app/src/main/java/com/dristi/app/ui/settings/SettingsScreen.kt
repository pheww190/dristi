package com.dristi.app.ui.settings

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.dristi.app.R
import com.dristi.app.data.settings.SettingsRepository
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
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
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showKey by remember { mutableStateOf(false) }
    var languageMenuExpanded by remember { mutableStateOf(false) }

    val savedMessage = stringResource(R.string.settings_saved)
    val clearedMessage = stringResource(R.string.settings_cleared)
    val copiedMessage = stringResource(R.string.settings_copied)
    val nothingToCopyMessage = stringResource(R.string.settings_nothing_to_copy)
    val blankKeyError = stringResource(R.string.settings_api_key_blank_error)
    val invalidEndpointError = stringResource(R.string.settings_endpoint_invalid_error)
    val blankModelError = stringResource(R.string.settings_model_blank_error)

    LaunchedEffect(uiState.feedbackEvent) {
        when (uiState.feedbackEvent) {
            SettingsFeedback.SAVED -> {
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
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                title = { Text(stringResource(R.string.settings_title)) },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_section_api),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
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
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                painter = painterResource(
                                    if (showKey) R.drawable.ic_visibility_off else R.drawable.ic_visibility,
                                ),
                                contentDescription = stringResource(
                                    if (showKey) R.string.cd_hide_key else R.string.cd_show_key,
                                ),
                            )
                        }
                        IconButton(
                            onClick = {
                                val key = uiState.apiKey.trim()
                                if (key.isEmpty()) {
                                    scope.launch { snackbarHostState.showSnackbar(nothingToCopyMessage) }
                                } else {
                                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                                    val clip = ClipData.newPlainText("API key", key).apply {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            description.extras = PersistableBundle().apply {
                                                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                                            }
                                        }
                                    }
                                    clipboard?.setPrimaryClip(clip)
                                    scope.launch { snackbarHostState.showSnackbar(copiedMessage) }
                                }
                            },
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_copy),
                                contentDescription = stringResource(R.string.cd_copy_key),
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
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.action_save))
                }
                OutlinedButton(
                    onClick = onClearClick,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.action_clear))
                }
            }

            TextButton(onClick = onResetDefaults) {
                Text(stringResource(R.string.action_reset_defaults))
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Text(
                text = stringResource(R.string.settings_section_language),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )

            ExposedDropdownMenuBox(
                expanded = languageMenuExpanded,
                onExpandedChange = { languageMenuExpanded = it },
            ) {
                OutlinedTextField(
                    value = languageDisplayLabel(uiState.languageCode),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.settings_language_label)) },
                    supportingText = { Text(stringResource(R.string.settings_language_helper)) },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = languageMenuExpanded)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                    singleLine = true,
                )
                DropdownMenu(
                    expanded = languageMenuExpanded,
                    onDismissRequest = { languageMenuExpanded = false },
                    modifier = Modifier.exposedDropdownSize(),
                ) {
                    SettingsRepository.SUPPORTED_LANGUAGE_CODES.forEach { code ->
                        DropdownMenuItem(
                            text = { Text(languageDisplayLabel(code)) },
                            onClick = {
                                onSelectLanguage(code)
                                languageMenuExpanded = false
                            },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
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
