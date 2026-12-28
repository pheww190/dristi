package com.dristi.app.ui.lively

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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dristi.app.R
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.SttMode
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.data.voice.VoicePreviewCacheKey
import com.dristi.app.domain.lively.LivelyAiMode
import com.dristi.app.domain.lively.LivelyCropMode
import com.dristi.app.domain.lively.LivelyDetectionEngine
import com.dristi.app.domain.lively.LivelyDetectionMode
import com.dristi.app.ui.theme.DristiRadii
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LivelySettingsScreen(
    uiState: LivelySettingsUiState,
    onSelectTtsModel: (String) -> Unit,
    onSelectSpeaker: (String) -> Unit,
    onPreviewSpeaker: (String) -> Unit,
    onStopPreview: () -> Unit,
    onToggleAutoDetectLanguage: (Boolean) -> Unit,
    onSelectOutputMode: (VoiceOutputMode) -> Unit,
    onSelectSttMode: (SttMode) -> Unit = {},
    onTtsPaceChange: (Float) -> Unit,
    onTtsPitchChange: (Float) -> Unit,
    onTtsLoudnessChange: (Float) -> Unit,
    onTtsTemperatureChange: (Float) -> Unit,
    onResetVoiceTuning: () -> Unit,
    onToggleBargeIn: (Boolean) -> Unit,
    onSaveVoiceLlmModel: (String) -> Unit,
    onSaveVideoModel: (String) -> Unit,
    onToggleDocumentAi: (Boolean) -> Unit,
    onSelectAiMode: (LivelyAiMode) -> Unit,
    onSelectDetectionMode: (LivelyDetectionMode) -> Unit,
    onSelectDetectionEngine: (LivelyDetectionEngine) -> Unit,
    onSelectCropMode: (LivelyCropMode) -> Unit,
    onBackClick: () -> Unit,
) {
    var showTtsModelDialog by remember { mutableStateOf(false) }
    var showOutputModeDialog by remember { mutableStateOf(false) }
    var showSttModeDialog by remember { mutableStateOf(false) }
    var showVoiceCustomizeSheet by remember { mutableStateOf(false) }
    var showVoiceLlmDialog by remember { mutableStateOf(false) }
    var showAiModeDialog by remember { mutableStateOf(false) }
    var showDetectionModeDialog by remember { mutableStateOf(false) }
    var showDetectionEngineDialog by remember { mutableStateOf(false) }
    var showCropModeDialog by remember { mutableStateOf(false) }

    val availableSpeakers = remember(uiState.ttsModel, uiState.clonedVoiceId) {
        val base = SarvamVoiceConfig.speakersForModel(uiState.ttsModel)
        if (uiState.clonedVoiceId.isNotBlank()) {
            listOf(
                SarvamVoiceConfig.TtsSpeakerOption(
                    id = SarvamVoiceConfig.MY_VOICE_SPEAKER_ID,
                    displayName = "My voice (Clone)",
                    gender = "custom",
                    languageHint = uiState.languageCode,
                ),
            ) + base
        } else {
            base
        }
    }

    DisposableEffect(Unit) {
        onDispose { onStopPreview() }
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
                        onStopPreview()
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
                    text = stringResource(R.string.lively_settings_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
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
            // 1. Voice & Speech
            LivelySection(title = stringResource(R.string.lively_settings_section_voice)) {
                val currentModel = SarvamVoiceConfig.SUPPORTED_TTS_MODELS.firstOrNull { it.id == uiState.ttsModel }
                val langCount = currentModel?.supportedLanguages?.size ?: SarvamVoiceConfig.ALL_SUPPORTED_LANGUAGES.size
                LivelyRow(
                    leadingPainter = painterResource(R.drawable.ic_mic),
                    label = stringResource(R.string.lively_voice_model),
                    subtitle = "${uiState.ttsModel} · $langCount languages",
                    value = SarvamVoiceConfig.modelDisplayName(uiState.ttsModel),
                    onClick = { showTtsModelDialog = true },
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(start = 56.dp),
                )
                LivelySwitchRow(
                    leadingPainter = painterResource(R.drawable.ic_tune),
                    label = stringResource(R.string.settings_voice_auto_lang_title),
                    subtitle = stringResource(R.string.settings_voice_auto_lang_subtitle),
                    checked = uiState.autoDetectLanguage,
                    onCheckedChange = onToggleAutoDetectLanguage,
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(start = 56.dp),
                )
                LivelyRow(
                    leadingPainter = painterResource(R.drawable.ic_description),
                    label = stringResource(R.string.settings_voice_output_mode_title),
                    value = stringResource(
                        if (uiState.outputMode == VoiceOutputMode.ENGLISH_TRANSLITERATED) {
                            R.string.settings_voice_output_english
                        } else {
                            R.string.settings_voice_output_native
                        },
                    ),
                    onClick = { showOutputModeDialog = true },
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(start = 56.dp),
                )
                LivelyRow(
                    leadingPainter = painterResource(R.drawable.ic_mic),
                    label = stringResource(R.string.settings_voice_stt_mode_title),
                    value = stringResource(
                        if (uiState.sttMode == SttMode.CODEMIX) {
                            R.string.settings_voice_stt_mode_codemix
                        } else {
                            R.string.settings_voice_stt_mode_transcribe
                        },
                    ),
                    onClick = { showSttModeDialog = true },
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(start = 56.dp),
                )
                LivelyRow(
                    leadingPainter = painterResource(R.drawable.ic_tune),
                    label = stringResource(R.string.settings_voice_customize_title),
                    value = String.format(Locale.US, "%.2gx", uiState.ttsPace),
                    onClick = { showVoiceCustomizeSheet = true },
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(start = 56.dp),
                )
                LivelySwitchRow(
                    leadingPainter = painterResource(R.drawable.ic_live),
                    label = stringResource(R.string.settings_voice_barge_in_title),
                    subtitle = stringResource(R.string.settings_voice_barge_in_subtitle),
                    checked = uiState.bargeInEnabled,
                    onCheckedChange = onToggleBargeIn,
                )
            }

            // 2. Speaker picker + offline preview
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.lively_voice_type),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.lively_offline_preview_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                uiState.previewError?.let { errorMsg ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = errorMsg,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }

                LivelyCard {
                    availableSpeakers.forEachIndexed { index, speaker ->
                        val selected = uiState.ttsSpeaker == speaker.id
                        val isPlaying = uiState.playingSpeakerId == speaker.id
                        val isLoading = uiState.loadingSpeakerId == speaker.id
                        val cacheKey = VoicePreviewCacheKey.build(
                            uiState.ttsModel,
                            speaker.id,
                            speaker.languageHint,
                        )
                        val isCached = cacheKey in uiState.cachedPreviewKeys
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable { onSelectSpeaker(speaker.id) }
                                .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { onSelectSpeaker(speaker.id) },
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = speaker.displayName,
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = buildString {
                                        append(speaker.gender)
                                        append(" · ")
                                        append(SarvamVoiceConfig.languageDisplayName(speaker.languageHint))
                                        if (isCached) append(" · Cached")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isCached) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .padding(11.dp)
                                        .size(22.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                IconButton(
                                    onClick = { onPreviewSpeaker(speaker.id) },
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(22.dp)),
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Outlined.Close else Icons.Filled.PlayArrow,
                                        contentDescription = stringResource(
                                            if (isPlaying) R.string.lively_cd_stop_preview else R.string.lively_cd_play_preview,
                                        ),
                                        tint = if (isPlaying) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }
                        if (index < availableSpeakers.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(start = 56.dp),
                            )
                        }
                    }

                }
            }

            // 3. Models (picker only — no free-text ID fields)
            LivelySection(title = stringResource(R.string.lively_settings_section_models)) {
                LivelyRow(
                    leadingPainter = painterResource(R.drawable.ic_live),
                    label = stringResource(R.string.settings_voice_model_label),
                    value = uiState.voiceLlmModel,
                    onClick = { showVoiceLlmDialog = true },
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(start = 56.dp),
                )
                LivelyRow(
                    leadingPainter = painterResource(R.drawable.ic_videocam),
                    label = stringResource(R.string.lively_settings_video_model_label),
                    subtitle = stringResource(R.string.lively_settings_video_model_coming_soon),
                    value = stringResource(R.string.lively_coming_soon),
                    onClick = {},
                )
            }

            // 4. Vision & Documents
            LivelySection(title = stringResource(R.string.lively_settings_section_vision)) {
                LivelySwitchRow(
                    leadingPainter = painterResource(R.drawable.ic_description),
                    label = stringResource(R.string.lively_settings_doc_ai_title),
                    subtitle = stringResource(R.string.lively_settings_doc_ai_subtitle),
                    checked = uiState.documentAiEnabled,
                    onCheckedChange = onToggleDocumentAi,
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(start = 56.dp),
                )
                LivelyRow(
                    leadingPainter = painterResource(R.drawable.ic_live),
                    label = stringResource(R.string.lively_settings_ai_mode_title),
                    value = stringResource(
                        when (uiState.aiMode) {
                            LivelyAiMode.AUDIO_ONLY -> R.string.lively_settings_ai_mode_audio
                            LivelyAiMode.VISION_AND_AUDIO -> R.string.lively_settings_ai_mode_vision_audio
                        },
                    ),
                    onClick = { showAiModeDialog = true },
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(start = 56.dp),
                )
                LivelyRow(
                    leadingPainter = painterResource(R.drawable.ic_videocam),
                    label = stringResource(R.string.lively_settings_detection_mode_title),
                    value = stringResource(
                        when (uiState.detectionMode) {
                            LivelyDetectionMode.OBJECT -> R.string.lively_settings_detection_object
                            LivelyDetectionMode.DOCUMENT -> R.string.lively_settings_detection_document
                        },
                    ),
                    onClick = { showDetectionModeDialog = true },
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(start = 56.dp),
                )
                LivelyRow(
                    leadingPainter = painterResource(R.drawable.ic_tune),
                    label = stringResource(R.string.lively_settings_detection_engine_title),
                    value = stringResource(
                        when (uiState.detectionEngine) {
                            LivelyDetectionEngine.MEDIAPIPE -> R.string.lively_settings_engine_mediapipe
                            LivelyDetectionEngine.YOLO -> R.string.lively_settings_engine_yolo
                        },
                    ),
                    onClick = { showDetectionEngineDialog = true },
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(start = 56.dp),
                )
                LivelyRow(
                    leadingPainter = painterResource(R.drawable.ic_description),
                    label = stringResource(R.string.lively_settings_crop_mode_title),
                    value = stringResource(
                        when (uiState.cropMode) {
                            LivelyCropMode.USER_DRIVEN -> R.string.lively_settings_crop_user
                            LivelyCropMode.DOC_SCANNER -> R.string.lively_settings_crop_scanner
                        },
                    ),
                    onClick = { showCropModeDialog = true },
                )
            }

            Text(
                text = stringResource(R.string.lively_footer_note),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showTtsModelDialog) {
        OptionPickerDialog(
            title = stringResource(R.string.lively_voice_model),
            options = SarvamVoiceConfig.SUPPORTED_TTS_MODELS.map { model ->
                val langNames = model.supportedLanguages.joinToString(", ") { code ->
                    SarvamVoiceConfig.languageDisplayName(code)
                }
                PickerOption(
                    value = model.id,
                    title = model.displayName,
                    subtitle = "${model.subtitle}\n${stringResource(R.string.lively_model_languages_fmt, langNames)}",
                )
            },
            selectedValue = uiState.ttsModel,
            onSelect = {
                onSelectTtsModel(it)
                showTtsModelDialog = false
            },
            onDismiss = { showTtsModelDialog = false },
        )
    }

    if (showOutputModeDialog) {
        OptionPickerDialog(
            title = stringResource(R.string.settings_voice_output_mode_title),
            options = listOf(
                PickerOption(
                    value = VoiceOutputMode.NATIVE,
                    title = stringResource(R.string.settings_voice_output_native),
                    subtitle = stringResource(R.string.settings_voice_output_native_desc),
                ),
                PickerOption(
                    value = VoiceOutputMode.ENGLISH_TRANSLITERATED,
                    title = stringResource(R.string.settings_voice_output_english),
                    subtitle = stringResource(R.string.settings_voice_output_english_desc),
                ),
            ),
            selectedValue = uiState.outputMode,
            onSelect = {
                onSelectOutputMode(it)
                showOutputModeDialog = false
            },
            onDismiss = { showOutputModeDialog = false },
        )
    }

    if (showSttModeDialog) {
        OptionPickerDialog(
            title = stringResource(R.string.settings_voice_stt_mode_title),
            options = listOf(
                PickerOption(
                    value = SttMode.TRANSCRIBE,
                    title = stringResource(R.string.settings_voice_stt_mode_transcribe),
                    subtitle = stringResource(R.string.settings_voice_stt_mode_transcribe_desc),
                ),
                PickerOption(
                    value = SttMode.CODEMIX,
                    title = stringResource(R.string.settings_voice_stt_mode_codemix),
                    subtitle = stringResource(R.string.settings_voice_stt_mode_codemix_desc),
                ),
            ),
            selectedValue = uiState.sttMode,
            onSelect = {
                onSelectSttMode(it)
                showSttModeDialog = false
            },
            onDismiss = { showSttModeDialog = false },
        )
    }

    if (showVoiceLlmDialog) {
        OptionPickerDialog(
            title = stringResource(R.string.settings_voice_model_label),
            options = listOf(
                PickerOption(
                    value = SarvamVoiceConfig.VOICE_LLM_MODEL,
                    title = stringResource(R.string.settings_voice_llm_conversations),
                    subtitle = SarvamVoiceConfig.VOICE_LLM_MODEL,
                ),
                PickerOption(
                    value = "sarvam-105b",
                    title = stringResource(R.string.settings_voice_llm_standard),
                    subtitle = "sarvam-105b",
                ),
            ),
            selectedValue = uiState.voiceLlmModel,
            onSelect = {
                onSaveVoiceLlmModel(it)
                showVoiceLlmDialog = false
            },
            onDismiss = { showVoiceLlmDialog = false },
        )
    }

    if (showAiModeDialog) {
        OptionPickerDialog(
            title = stringResource(R.string.lively_settings_ai_mode_title),
            options = listOf(
                PickerOption(LivelyAiMode.AUDIO_ONLY, stringResource(R.string.lively_settings_ai_mode_audio)),
                PickerOption(LivelyAiMode.VISION_AND_AUDIO, stringResource(R.string.lively_settings_ai_mode_vision_audio)),
            ),
            selectedValue = uiState.aiMode,
            onSelect = {
                onSelectAiMode(it)
                showAiModeDialog = false
            },
            onDismiss = { showAiModeDialog = false },
        )
    }

    if (showDetectionModeDialog) {
        OptionPickerDialog(
            title = stringResource(R.string.lively_settings_detection_mode_title),
            options = listOf(
                PickerOption(LivelyDetectionMode.OBJECT, stringResource(R.string.lively_settings_detection_object)),
                PickerOption(LivelyDetectionMode.DOCUMENT, stringResource(R.string.lively_settings_detection_document)),
            ),
            selectedValue = uiState.detectionMode,
            onSelect = {
                onSelectDetectionMode(it)
                showDetectionModeDialog = false
            },
            onDismiss = { showDetectionModeDialog = false },
        )
    }

    if (showDetectionEngineDialog) {
        OptionPickerDialog(
            title = stringResource(R.string.lively_settings_detection_engine_title),
            options = listOf(
                PickerOption(LivelyDetectionEngine.MEDIAPIPE, stringResource(R.string.lively_settings_engine_mediapipe)),
                PickerOption(LivelyDetectionEngine.YOLO, stringResource(R.string.lively_settings_engine_yolo)),
            ),
            selectedValue = uiState.detectionEngine,
            onSelect = {
                onSelectDetectionEngine(it)
                showDetectionEngineDialog = false
            },
            onDismiss = { showDetectionEngineDialog = false },
        )
    }

    if (showCropModeDialog) {
        OptionPickerDialog(
            title = stringResource(R.string.lively_settings_crop_mode_title),
            options = listOf(
                PickerOption(LivelyCropMode.USER_DRIVEN, stringResource(R.string.lively_settings_crop_user)),
                PickerOption(LivelyCropMode.DOC_SCANNER, stringResource(R.string.lively_settings_crop_scanner)),
            ),
            selectedValue = uiState.cropMode,
            onSelect = {
                onSelectCropMode(it)
                showCropModeDialog = false
            },
            onDismiss = { showCropModeDialog = false },
        )
    }

    if (showVoiceCustomizeSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val isPreviewing = uiState.playingSpeakerId == uiState.ttsSpeaker || uiState.loadingSpeakerId == uiState.ttsSpeaker
        ModalBottomSheet(
            onDismissRequest = { showVoiceCustomizeSheet = false },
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
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_voice_customize_title),
                    style = MaterialTheme.typography.titleLarge,
                )

                VoiceTuningSlider(
                    label = stringResource(R.string.settings_voice_pace_label),
                    value = uiState.ttsPace,
                    valueRange = SarvamVoiceConfig.MIN_TTS_PACE..SarvamVoiceConfig.MAX_TTS_PACE,
                    valueText = String.format(Locale.US, "%.2fx", uiState.ttsPace),
                    onValueChange = onTtsPaceChange,
                )
                VoiceTuningSlider(
                    label = stringResource(R.string.settings_voice_pitch_label),
                    value = uiState.ttsPitch,
                    valueRange = SarvamVoiceConfig.MIN_TTS_PITCH..SarvamVoiceConfig.MAX_TTS_PITCH,
                    valueText = String.format(Locale.US, "%+.2f", uiState.ttsPitch),
                    onValueChange = onTtsPitchChange,
                )
                VoiceTuningSlider(
                    label = stringResource(R.string.settings_voice_loudness_label),
                    value = uiState.ttsLoudness,
                    valueRange = SarvamVoiceConfig.MIN_TTS_LOUDNESS..SarvamVoiceConfig.MAX_TTS_LOUDNESS,
                    valueText = String.format(Locale.US, "%.2f", uiState.ttsLoudness),
                    onValueChange = onTtsLoudnessChange,
                )
                VoiceTuningSlider(
                    label = stringResource(R.string.settings_voice_temperature_label),
                    value = uiState.ttsTemperature,
                    valueRange = SarvamVoiceConfig.MIN_TTS_TEMPERATURE..SarvamVoiceConfig.MAX_TTS_TEMPERATURE,
                    valueText = String.format(Locale.US, "%.2f", uiState.ttsTemperature),
                    onValueChange = onTtsTemperatureChange,
                )

                uiState.previewError?.let { errMsg ->
                    Text(
                        text = errMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onResetVoiceTuning) {
                        Text(stringResource(R.string.settings_voice_reset_tuning))
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Button(
                        onClick = { onPreviewSpeaker(uiState.ttsSpeaker) },
                        shape = RoundedCornerShape(DristiRadii.Pill),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (isPreviewing) R.string.action_stop else R.string.settings_voice_preview,
                            ),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun LivelySection(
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
        LivelyCard(content = content)
    }
}

@Composable
private fun LivelyCard(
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
private fun LivelyRow(
    leadingPainter: Painter,
    label: String,
    onClick: () -> Unit,
    subtitle: String? = null,
    value: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = leadingPainter,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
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
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun LivelySwitchRow(
    leadingPainter: Painter,
    label: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = leadingPainter,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun VoiceTuningSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private data class PickerOption<T>(
    val value: T,
    val title: String,
    val subtitle: String? = null,
)

@Composable
private fun <T> OptionPickerDialog(
    title: String,
    options: List<PickerOption<T>>,
    selectedValue: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(text = title, style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { option ->
                    val selected = option.value == selectedValue
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(option.value) }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = { onSelect(option.value) },
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = option.title,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (!option.subtitle.isNullOrEmpty()) {
                                Text(
                                    text = option.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}
