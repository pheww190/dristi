package com.dristi.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dristi.app.core.log.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "dristi_settings")

data class ApiSettings(
    val apiKey: String = "",
    val endpointUrl: String = SettingsRepository.DEFAULT_ENDPOINT_URL,
    val model: String = SettingsRepository.DEFAULT_MODEL,
)

class SettingsRepository(private val context: Context) {
    private val keyApiKey = stringPreferencesKey("api_key")
    private val keyEndpointUrl = stringPreferencesKey("endpoint_url")
    private val keyModel = stringPreferencesKey("model")
    private val keyLanguageCode = stringPreferencesKey("language_code")

    val apiKey: Flow<String> = context.settingsDataStore.data.map { prefs ->
        val value = prefs[keyApiKey].orEmpty()
        Log.setSecret(value)
        value
    }

    val endpointUrl: Flow<String> = context.settingsDataStore.data.map { prefs ->
        prefs[keyEndpointUrl]?.takeIf { it.isNotBlank() } ?: DEFAULT_ENDPOINT_URL
    }

    val model: Flow<String> = context.settingsDataStore.data.map { prefs ->
        prefs[keyModel]?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL
    }

    val apiSettings: Flow<ApiSettings> = context.settingsDataStore.data.map { prefs ->
        val key = prefs[keyApiKey].orEmpty()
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

    suspend fun setApiKey(value: String) {
        val trimmed = value.trim()
        require(trimmed.isNotEmpty()) { "API key cannot be blank" }
        context.settingsDataStore.edit { prefs ->
            prefs[keyApiKey] = trimmed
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

    companion object {
        const val DEFAULT_ENDPOINT_URL = "https://api.sarvam.ai/v2/chat/completions"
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
