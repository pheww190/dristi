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
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.VoiceOutputMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "dristi_settings")

data class ApiSettings(
    val apiKey: String = "",
    val endpointUrl: String = SettingsRepository.DEFAULT_ENDPOINT_URL,
    val model: String = SettingsRepository.DEFAULT_MODEL,
)

data class VoiceSettings(
    val voiceModel: String = SarvamVoiceConfig.VOICE_LLM_MODEL,
    val ttsModel: String = SarvamVoiceConfig.TTS_MODEL_V4_FLASH,
    val ttsSpeaker: String = SarvamVoiceConfig.DEFAULT_TTS_SPEAKER,
    val languageCode: String = SettingsRepository.DEFAULT_LANGUAGE,
    val autoDetectLanguage: Boolean = true,
    val outputMode: VoiceOutputMode = VoiceOutputMode.NATIVE,
    val ttsPace: Float = SarvamVoiceConfig.DEFAULT_TTS_PACE,
    val ttsPitch: Float = SarvamVoiceConfig.DEFAULT_TTS_PITCH,
    val ttsLoudness: Float = SarvamVoiceConfig.DEFAULT_TTS_LOUDNESS,
    val ttsTemperature: Float = SarvamVoiceConfig.DEFAULT_TTS_TEMPERATURE,
    val bargeInEnabled: Boolean = false,
)

class SettingsRepository(
    private val context: Context,
    private val apiKeyCipher: SecretCipher = AndroidKeystoreApiKeyCipher(),
) {
    private val keyApiKey = stringPreferencesKey("api_key")
    private val keyEndpointUrl = stringPreferencesKey("endpoint_url")
    private val keyModel = stringPreferencesKey("model")
    private val keyLanguageCode = stringPreferencesKey("language_code")
    private val keyVoiceModel = stringPreferencesKey("voice_model")
    private val keyTtsModel = stringPreferencesKey("tts_model")
    private val keyTtsSpeaker = stringPreferencesKey("tts_speaker")
    private val keyAutoDetectLang = booleanPreferencesKey("voice_auto_detect_lang")
    private val keyOutputMode = stringPreferencesKey("voice_output_mode")
    private val keyTtsPace = floatPreferencesKey("tts_pace")
    private val keyTtsPitch = floatPreferencesKey("tts_pitch")
    private val keyTtsLoudness = floatPreferencesKey("tts_loudness")
    private val keyTtsTemperature = floatPreferencesKey("tts_temperature")
    private val keyBargeInEnabled = booleanPreferencesKey("voice_barge_in_enabled")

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

    val voiceSettings: Flow<VoiceSettings> = context.settingsDataStore.data.map { prefs ->
        val savedTtsModel = prefs[keyTtsModel]?.takeIf { id ->
            SarvamVoiceConfig.SUPPORTED_TTS_MODELS.any { it.id == id }
        } ?: SarvamVoiceConfig.TTS_MODEL_V4_FLASH
        val savedSpeaker = prefs[keyTtsSpeaker]?.trim()?.takeIf { it.isNotEmpty() }
            ?: SarvamVoiceConfig.defaultSpeakerForModel(savedTtsModel)
        val savedOutputMode = prefs[keyOutputMode]
            ?.let { raw -> runCatching { VoiceOutputMode.valueOf(raw) }.getOrNull() }
            ?: VoiceOutputMode.NATIVE
        VoiceSettings(
            voiceModel = prefs[keyVoiceModel]?.takeIf { it.isNotBlank() }
                ?: SarvamVoiceConfig.VOICE_LLM_MODEL,
            ttsModel = savedTtsModel,
            ttsSpeaker = savedSpeaker,
            languageCode = prefs[keyLanguageCode]?.takeIf { it in SUPPORTED_LANGUAGE_CODES }
                ?: DEFAULT_LANGUAGE,
            autoDetectLanguage = prefs[keyAutoDetectLang] ?: true,
            outputMode = savedOutputMode,
            ttsPace = (prefs[keyTtsPace] ?: SarvamVoiceConfig.DEFAULT_TTS_PACE)
                .coerceIn(SarvamVoiceConfig.MIN_TTS_PACE, SarvamVoiceConfig.MAX_TTS_PACE),
            ttsPitch = (prefs[keyTtsPitch] ?: SarvamVoiceConfig.DEFAULT_TTS_PITCH)
                .coerceIn(SarvamVoiceConfig.MIN_TTS_PITCH, SarvamVoiceConfig.MAX_TTS_PITCH),
            ttsLoudness = (prefs[keyTtsLoudness] ?: SarvamVoiceConfig.DEFAULT_TTS_LOUDNESS)
                .coerceIn(SarvamVoiceConfig.MIN_TTS_LOUDNESS, SarvamVoiceConfig.MAX_TTS_LOUDNESS),
            ttsTemperature = (prefs[keyTtsTemperature] ?: SarvamVoiceConfig.DEFAULT_TTS_TEMPERATURE)
                .coerceIn(SarvamVoiceConfig.MIN_TTS_TEMPERATURE, SarvamVoiceConfig.MAX_TTS_TEMPERATURE),
            bargeInEnabled = prefs[keyBargeInEnabled] ?: false,
        )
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

    suspend fun setBargeInEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[keyBargeInEnabled] = enabled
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
