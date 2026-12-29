package com.dristi.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dristi.app.core.log.Log
import com.dristi.app.data.vision.VisionModel
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.SttMode
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.domain.lively.LivelyAiMode
import com.dristi.app.domain.lively.LivelyCropMode
import com.dristi.app.domain.lively.LivelyDetectionEngine
import com.dristi.app.domain.lively.LivelyDetectionMode
import com.dristi.app.domain.lively.SttEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "dristi_settings")

data class ApiSettings(
    val apiKey: String = "",
    val endpointUrl: String = SettingsRepository.DEFAULT_ENDPOINT_URL,
    val model: String = SettingsRepository.DEFAULT_MODEL,
)

data class VoiceSettings(
    val voiceModel: String = SarvamVoiceConfig.VOICE_LLM_MODEL,
    val videoModel: String = "",
    val ttsModel: String = SarvamVoiceConfig.TTS_MODEL_V4_FLASH,
    val ttsSpeaker: String = SarvamVoiceConfig.DEFAULT_TTS_SPEAKER,
    val languageCode: String = SettingsRepository.DEFAULT_LANGUAGE,
    val autoDetectLanguage: Boolean = true,
    val languageLocked: Boolean = false,
    val outputMode: VoiceOutputMode = VoiceOutputMode.NATIVE,
    val sttMode: SttMode = SttMode.TRANSCRIBE,
    val ttsPace: Float = SarvamVoiceConfig.DEFAULT_TTS_PACE,
    val ttsPitch: Float = SarvamVoiceConfig.DEFAULT_TTS_PITCH,
    val ttsLoudness: Float = SarvamVoiceConfig.DEFAULT_TTS_LOUDNESS,
    val ttsTemperature: Float = SarvamVoiceConfig.DEFAULT_TTS_TEMPERATURE,
    val bargeInEnabled: Boolean = true,
    val documentAiEnabled: Boolean = false,
    val aiMode: LivelyAiMode = LivelyAiMode.AUDIO_ONLY,
    val detectionMode: LivelyDetectionMode = LivelyDetectionMode.OBJECT,
    val detectionEngine: LivelyDetectionEngine = LivelyDetectionEngine.MEDIAPIPE,
    val cropMode: LivelyCropMode = LivelyCropMode.USER_DRIVEN,
    val livelyLiveTextEnabled: Boolean = true,
    val livelyVideoEnabled: Boolean = false,
    val livelyLivePerceptionEnabled: Boolean = true,
    val livelyVisionModel: String = VisionModel.GEMMA4.modelId,
    val mayuraDisplayText: Boolean = true,
    val clonedVoiceId: String = "",
)

data class VoiceAgentsConfig(
    val orgId: String = "",
    val workspaceId: String = "",
    val appId: String = "",
    val appVersion: String = "1",
    val connectionId: String = "",
    val agentPhoneNumber: String = "",
    val userPhoneNumber: String = "",
) {
    val isConfigured: Boolean
        get() = agentPhoneNumber.isNotBlank() &&
            userPhoneNumber.isNotBlank()
}

class SettingsRepository(
    private val context: Context,
    private val apiKeyCipher: SecretCipher = AndroidKeystoreApiKeyCipher(),
) {
    private val keyApiKey = stringPreferencesKey("api_key")
    private val keyEndpointUrl = stringPreferencesKey("endpoint_url")
    private val keyModel = stringPreferencesKey("model")
    private val keyLanguageCode = stringPreferencesKey("language_code")
    private val keySttEngine = stringPreferencesKey("chat_stt_engine")
    private val keyVoiceModel = stringPreferencesKey("voice_model")
    private val keyVideoModel = stringPreferencesKey("video_model")
    private val keyTtsModel = stringPreferencesKey("tts_model")
    private val keyTtsSpeaker = stringPreferencesKey("tts_speaker")
    private val keyAutoDetectLang = booleanPreferencesKey("voice_auto_detect_lang")
    private val keyLanguageLocked = booleanPreferencesKey("voice_language_locked")
    private val keyOutputMode = stringPreferencesKey("voice_output_mode")
    private val keySttMode = stringPreferencesKey("lively_stt_mode")
    private val keyTtsPace = floatPreferencesKey("tts_pace")
    private val keyTtsPitch = floatPreferencesKey("tts_pitch")
    private val keyTtsLoudness = floatPreferencesKey("tts_loudness")
    private val keyTtsTemperature = floatPreferencesKey("tts_temperature")
    private val keyBargeInEnabled = booleanPreferencesKey("voice_barge_in_enabled")
    private val keyDocumentAiEnabled = booleanPreferencesKey("lively_document_ai_enabled")
    private val keyAiMode = stringPreferencesKey("lively_ai_mode")
    private val keyDetectionMode = stringPreferencesKey("lively_detection_mode")
    private val keyDetectionEngine = stringPreferencesKey("lively_detection_engine")
    private val keyCropMode = stringPreferencesKey("lively_crop_mode")
    private val keyLivelyLiveText = booleanPreferencesKey("lively_live_text_enabled")
    private val keyLivelyVideo = booleanPreferencesKey("lively_video_enabled")
    private val keyLivelyLivePerception = booleanPreferencesKey("lively_live_perception_enabled")
    private val keyLivelyVisionModel = stringPreferencesKey("lively_vision_model")
    private val keyPrismRouterEnabled = booleanPreferencesKey("prism_router_enabled")
    private val keyMayuraDisplayText = booleanPreferencesKey("mayura_display_text")
    private val keyClonedVoiceId = stringPreferencesKey("cloned_voice_id")
    private val keyVaOrgId = stringPreferencesKey("voice_agents_org_id")
    private val keyVaWorkspaceId = stringPreferencesKey("voice_agents_workspace_id")
    private val keyVaAppId = stringPreferencesKey("voice_agents_app_id")
    private val keyVaAppVersion = stringPreferencesKey("voice_agents_app_version")
    private val keyVaConnectionId = stringPreferencesKey("voice_agents_connection_id")
    private val keyVaAgentPhone = stringPreferencesKey("voice_agents_agent_phone")
    private val keyVaUserPhone = stringPreferencesKey("voice_agents_number")
    private val keyCoworkAgentId = stringPreferencesKey("cowork_agent_id")

    /** Checks whether a key is stored without decrypting it. */
    val hasApiKey: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        !prefs[keyApiKey].isNullOrBlank()
    }

    val apiKey: Flow<String> = context.settingsDataStore.data.map { prefs ->
        val raw = prefs[keyApiKey].orEmpty()
        val decrypted = decryptAndScheduleMigration(raw)
        Log.setSecret(decrypted)
        decrypted
    }

    val endpointUrl: Flow<String> = context.settingsDataStore.data.map { prefs ->
        prefs[keyEndpointUrl]?.takeIf { it.isNotBlank() } ?: DEFAULT_ENDPOINT_URL
    }

    val model: Flow<String> = context.settingsDataStore.data.map { prefs ->
        prefs[keyModel]?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL
    }

    val apiSettings: Flow<ApiSettings> = context.settingsDataStore.data.map { prefs ->
        val raw = prefs[keyApiKey].orEmpty()
        val key = decryptAndScheduleMigration(raw)
        Log.setSecret(key)
        ApiSettings(
            apiKey = key,
            endpointUrl = prefs[keyEndpointUrl]?.takeIf { it.isNotBlank() } ?: DEFAULT_ENDPOINT_URL,
            model = prefs[keyModel]?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL,
        )
    }

    val languageCode: Flow<String> = context.settingsDataStore.data.map { prefs ->
        prefs[keyLanguageCode]?.takeIf { it in SUPPORTED_LANGUAGE_CODES } ?: DEFAULT_LANGUAGE
    }

    val sttEngine: Flow<SttEngine> = context.settingsDataStore.data.map { prefs ->
        prefs[keySttEngine]
            ?.let { raw -> runCatching { SttEngine.valueOf(raw) }.getOrNull() }
            ?: SttEngine.ANDROID_ON_DEVICE
    }

    val prismRouterEnabled: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[keyPrismRouterEnabled] ?: true
    }

    val mayuraDisplayText: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[keyMayuraDisplayText] ?: true
    }

    val clonedVoiceId: Flow<String> = context.settingsDataStore.data.map { prefs ->
        prefs[keyClonedVoiceId].orEmpty()
    }

    val coworkAgentId: Flow<String> = context.settingsDataStore.data.map { prefs ->
        prefs[keyCoworkAgentId].orEmpty()
    }

    val voiceAgentsConfig: Flow<VoiceAgentsConfig> = context.settingsDataStore.data.map { prefs ->
        VoiceAgentsConfig(
            orgId = prefs[keyVaOrgId].orEmpty(),
            workspaceId = prefs[keyVaWorkspaceId].orEmpty(),
            appId = prefs[keyVaAppId].orEmpty(),
            appVersion = prefs[keyVaAppVersion]?.ifBlank { "1" } ?: "1",
            connectionId = prefs[keyVaConnectionId].orEmpty(),
            agentPhoneNumber = prefs[keyVaAgentPhone].orEmpty(),
            userPhoneNumber = prefs[keyVaUserPhone].orEmpty(),
        )
    }

    val voiceSettings: Flow<VoiceSettings> = context.settingsDataStore.data.map { prefs ->
        val savedTtsModel = prefs[keyTtsModel]?.takeIf { id ->
            SarvamVoiceConfig.SUPPORTED_TTS_MODELS.any { it.id == id }
        } ?: SarvamVoiceConfig.TTS_MODEL_V4_FLASH
        val savedSpeaker = prefs[keyTtsSpeaker]?.trim()?.takeIf { it.isNotEmpty() }
            ?: SarvamVoiceConfig.defaultSpeakerForModel(savedTtsModel)
        val savedOutputMode = prefs[keyOutputMode]
            ?.let { raw -> runCatching { VoiceOutputMode.valueOf(raw) }.getOrNull() }
            ?: VoiceOutputMode.NATIVE
        val savedAiMode = prefs[keyAiMode]
            ?.let { raw -> runCatching { LivelyAiMode.valueOf(raw) }.getOrNull() }
            ?: LivelyAiMode.AUDIO_ONLY
        val savedDetectionMode = prefs[keyDetectionMode]
            ?.let { raw -> runCatching { LivelyDetectionMode.valueOf(raw) }.getOrNull() }
            ?: LivelyDetectionMode.OBJECT
        val savedDetectionEngine = prefs[keyDetectionEngine]
            ?.let { raw -> runCatching { LivelyDetectionEngine.valueOf(raw) }.getOrNull() }
            ?: LivelyDetectionEngine.MEDIAPIPE
        val savedCropMode = prefs[keyCropMode]
            ?.let { raw -> runCatching { LivelyCropMode.valueOf(raw) }.getOrNull() }
            ?: LivelyCropMode.USER_DRIVEN
        val savedSttMode = SttMode.parse(prefs[keySttMode])
        val savedLanguageLocked = prefs[keyLanguageLocked] ?: !(prefs[keyAutoDetectLang] ?: true)
        val savedVisionModel = prefs[keyLivelyVisionModel]
            ?.let { id -> VisionModel.entries.firstOrNull { it.modelId == id }?.modelId }
            ?: VisionModel.GEMMA4.modelId
        VoiceSettings(
            voiceModel = prefs[keyVoiceModel]?.takeIf { it.isNotBlank() }
                ?: SarvamVoiceConfig.VOICE_LLM_MODEL,
            videoModel = prefs[keyVideoModel].orEmpty(),
            ttsModel = savedTtsModel,
            ttsSpeaker = savedSpeaker,
            languageCode = prefs[keyLanguageCode]?.takeIf { it in SUPPORTED_LANGUAGE_CODES }
                ?: DEFAULT_LANGUAGE,
            autoDetectLanguage = !savedLanguageLocked,
            languageLocked = savedLanguageLocked,
            outputMode = savedOutputMode,
            sttMode = savedSttMode,
            ttsPace = (prefs[keyTtsPace] ?: SarvamVoiceConfig.DEFAULT_TTS_PACE)
                .coerceIn(SarvamVoiceConfig.MIN_TTS_PACE, SarvamVoiceConfig.MAX_TTS_PACE),
            ttsPitch = (prefs[keyTtsPitch] ?: SarvamVoiceConfig.DEFAULT_TTS_PITCH)
                .coerceIn(SarvamVoiceConfig.MIN_TTS_PITCH, SarvamVoiceConfig.MAX_TTS_PITCH),
            ttsLoudness = (prefs[keyTtsLoudness] ?: SarvamVoiceConfig.DEFAULT_TTS_LOUDNESS)
                .coerceIn(SarvamVoiceConfig.MIN_TTS_LOUDNESS, SarvamVoiceConfig.MAX_TTS_LOUDNESS),
            ttsTemperature = (prefs[keyTtsTemperature] ?: SarvamVoiceConfig.DEFAULT_TTS_TEMPERATURE)
                .coerceIn(SarvamVoiceConfig.MIN_TTS_TEMPERATURE, SarvamVoiceConfig.MAX_TTS_TEMPERATURE),
            bargeInEnabled = prefs[keyBargeInEnabled] ?: true,
            documentAiEnabled = prefs[keyDocumentAiEnabled] ?: false,
            aiMode = savedAiMode,
            detectionMode = savedDetectionMode,
            detectionEngine = savedDetectionEngine,
            cropMode = savedCropMode,
            livelyLiveTextEnabled = prefs[keyLivelyLiveText] ?: true,
            livelyVideoEnabled = prefs[keyLivelyVideo] ?: false,
            livelyLivePerceptionEnabled = prefs[keyLivelyLivePerception] ?: true,
            livelyVisionModel = savedVisionModel,
            mayuraDisplayText = prefs[keyMayuraDisplayText] ?: true,
            clonedVoiceId = prefs[keyClonedVoiceId].orEmpty(),
        )
    }

    /** Decrypts the stored API key on demand (used when revealing or copying in Settings). */
    suspend fun revealApiKey(): String {
        val raw = context.settingsDataStore.data.first()[keyApiKey].orEmpty()
        val decrypted = decryptAndScheduleMigration(raw)
        Log.setSecret(decrypted)
        return decrypted
    }

    suspend fun setApiKey(value: String) {
        val trimmed = value.trim()
        require(trimmed.isNotEmpty()) { "API key cannot be blank" }
        val encrypted = apiKeyCipher.encrypt(trimmed)
        context.settingsDataStore.edit { prefs ->
            prefs[keyApiKey] = encrypted
        }
        Log.setSecret(trimmed)
    }

    suspend fun clearKey() {
        context.settingsDataStore.edit { prefs ->
            prefs.remove(keyApiKey)
        }
        Log.setSecret(null)
    }

    suspend fun setEndpointUrl(value: String) {
        val trimmed = value.trim()
        require(trimmed.startsWith("https://")) { "Endpoint URL must start with https://" }
        context.settingsDataStore.edit { prefs ->
            prefs[keyEndpointUrl] = trimmed
        }
    }

    suspend fun setModel(value: String) {
        val trimmed = value.trim()
        require(trimmed.isNotEmpty()) { "Model cannot be blank" }
        context.settingsDataStore.edit { prefs ->
            prefs[keyModel] = trimmed
        }
    }

    suspend fun setLanguage(code: String) {
        require(code in SUPPORTED_LANGUAGE_CODES) { "Unsupported language code: $code" }
        context.settingsDataStore.edit { prefs ->
            prefs[keyLanguageCode] = code
        }
    }

    suspend fun setSttEngine(engine: SttEngine) {
        context.settingsDataStore.edit { prefs ->
            prefs[keySttEngine] = engine.name
        }
    }

    suspend fun setTtsModel(modelId: String) {
        val validModel = SarvamVoiceConfig.SUPPORTED_TTS_MODELS.firstOrNull { it.id == modelId }
            ?: error("Unsupported TTS model: $modelId")
        context.settingsDataStore.edit { prefs ->
            val previousModel = prefs[keyTtsModel] ?: SarvamVoiceConfig.TTS_MODEL_V4_FLASH
            prefs[keyTtsModel] = validModel.id
            // Reset speaker when switching TTS model family so mismatched IDs never cause HTTP 400.
            if (previousModel != validModel.id) {
                prefs[keyTtsSpeaker] = validModel.defaultSpeakerId
            } else {
                val currentSpeaker = prefs[keyTtsSpeaker].orEmpty()
                if (currentSpeaker.isBlank()) {
                    prefs[keyTtsSpeaker] = validModel.defaultSpeakerId
                }
            }
        }
    }

    suspend fun setTtsSpeaker(speakerId: String) {
        val trimmed = speakerId.trim()
        require(trimmed.isNotEmpty()) { "Speaker ID cannot be blank" }
        context.settingsDataStore.edit { prefs ->
            prefs[keyTtsSpeaker] = trimmed
        }
    }

    suspend fun setAutoDetectLanguage(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyAutoDetectLang] = enabled
            prefs[keyLanguageLocked] = !enabled
        }
    }

    suspend fun setLanguageLocked(locked: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyLanguageLocked] = locked
            prefs[keyAutoDetectLang] = !locked
        }
    }

    suspend fun setOutputMode(mode: VoiceOutputMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyOutputMode] = mode.name
        }
    }

    suspend fun setTtsPace(value: Float) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyTtsPace] = value.coerceIn(SarvamVoiceConfig.MIN_TTS_PACE, SarvamVoiceConfig.MAX_TTS_PACE)
        }
    }

    suspend fun setTtsPitch(value: Float) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyTtsPitch] = value.coerceIn(SarvamVoiceConfig.MIN_TTS_PITCH, SarvamVoiceConfig.MAX_TTS_PITCH)
        }
    }

    suspend fun setTtsLoudness(value: Float) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyTtsLoudness] = value.coerceIn(SarvamVoiceConfig.MIN_TTS_LOUDNESS, SarvamVoiceConfig.MAX_TTS_LOUDNESS)
        }
    }

    suspend fun setTtsTemperature(value: Float) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyTtsTemperature] = value.coerceIn(
                SarvamVoiceConfig.MIN_TTS_TEMPERATURE,
                SarvamVoiceConfig.MAX_TTS_TEMPERATURE,
            )
        }
    }

    suspend fun resetVoiceTuningDefaults() {
        context.settingsDataStore.edit { prefs ->
            prefs[keyTtsPace] = SarvamVoiceConfig.DEFAULT_TTS_PACE
            prefs[keyTtsPitch] = SarvamVoiceConfig.DEFAULT_TTS_PITCH
            prefs[keyTtsLoudness] = SarvamVoiceConfig.DEFAULT_TTS_LOUDNESS
            prefs[keyTtsTemperature] = SarvamVoiceConfig.DEFAULT_TTS_TEMPERATURE
        }
    }

    suspend fun setVoiceModel(model: String) {
        val trimmed = model.trim()
        require(trimmed.isNotEmpty()) { "Voice model cannot be blank" }
        context.settingsDataStore.edit { prefs ->
            prefs[keyVoiceModel] = trimmed
        }
    }

    suspend fun setVideoModel(model: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyVideoModel] = model.trim()
        }
    }

    suspend fun setBargeInEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyBargeInEnabled] = enabled
        }
    }

    suspend fun setDocumentAiEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyDocumentAiEnabled] = enabled
        }
    }

    suspend fun setAiMode(mode: LivelyAiMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyAiMode] = mode.name
        }
    }

    suspend fun setDetectionMode(mode: LivelyDetectionMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyDetectionMode] = mode.name
        }
    }

    suspend fun setDetectionEngine(engine: LivelyDetectionEngine) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyDetectionEngine] = engine.name
        }
    }

    suspend fun setCropMode(mode: LivelyCropMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyCropMode] = mode.name
        }
    }

    suspend fun setLivelyLiveTextEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyLivelyLiveText] = enabled
        }
    }

    suspend fun setLivelyVideoEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyLivelyVideo] = enabled
        }
    }

    suspend fun setLivelyLivePerceptionEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyLivelyLivePerception] = enabled
        }
    }

    suspend fun setLivelyVisionModel(modelId: String) {
        val valid = VisionModel.entries.firstOrNull { it.modelId == modelId }?.modelId
            ?: VisionModel.GEMMA4.modelId
        context.settingsDataStore.edit { prefs ->
            prefs[keyLivelyVisionModel] = valid
        }
    }

    suspend fun setSttMode(mode: SttMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[keySttMode] = mode.name
        }
    }

    suspend fun setPrismRouterEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyPrismRouterEnabled] = enabled
        }
    }

    suspend fun setMayuraDisplayText(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyMayuraDisplayText] = enabled
        }
    }

    suspend fun setClonedVoiceId(voiceId: String) {
        context.settingsDataStore.edit { prefs ->
            val trimmed = voiceId.trim()
            if (trimmed.isEmpty()) prefs.remove(keyClonedVoiceId) else prefs[keyClonedVoiceId] = trimmed
        }
    }

    suspend fun setCoworkAgentId(agentId: String) {
        context.settingsDataStore.edit { prefs ->
            val trimmed = agentId.trim()
            if (trimmed.isEmpty()) prefs.remove(keyCoworkAgentId) else prefs[keyCoworkAgentId] = trimmed
        }
    }

    suspend fun saveVoiceAgentsConfig(config: VoiceAgentsConfig) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyVaOrgId] = config.orgId.trim()
            prefs[keyVaWorkspaceId] = config.workspaceId.trim()
            prefs[keyVaAppId] = config.appId.trim()
            prefs[keyVaAppVersion] = config.appVersion.trim().ifEmpty { "1" }
            prefs[keyVaConnectionId] = config.connectionId.trim()
            prefs[keyVaAgentPhone] = config.agentPhoneNumber.trim()
            prefs[keyVaUserPhone] = config.userPhoneNumber.trim()
        }
    }

    /**
     * Migrates any legacy plaintext API key stored before Keystore encryption was added.
     */
    private suspend fun decryptAndScheduleMigration(raw: String): String {
        if (raw.isEmpty()) return ""
        if (apiKeyCipher.isEncrypted(raw)) {
            return apiKeyCipher.decrypt(raw)
        }
        return runCatching {
            val encrypted = apiKeyCipher.encrypt(raw)
            context.settingsDataStore.edit { prefs ->
                if (prefs[keyApiKey] == raw) {
                    prefs[keyApiKey] = encrypted
                }
            }
            raw
        }.getOrElse { e ->
            Log.w(TAG, "API key migration deferred: ${e.javaClass.simpleName}")
            raw
        }
    }

    companion object {
        private const val TAG = "SettingsRepository"
        const val DEFAULT_ENDPOINT_URL = SarvamVoiceConfig.LLM_ENDPOINT_URL
        const val DEFAULT_MODEL = "sarvam-105b"
        const val DEFAULT_LANGUAGE = "en-IN"

        val SUPPORTED_LANGUAGE_CODES = listOf(
            "en-IN",
            "hi-IN",
            "bn-IN",
            "ta-IN",
            "te-IN",
            "mr-IN",
            "gu-IN",
            "kn-IN",
            "ml-IN",
            "pa-IN",
            "or-IN",
        )
    }
}
