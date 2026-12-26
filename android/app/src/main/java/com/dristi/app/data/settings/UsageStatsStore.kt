package com.dristi.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.usageDataStore: DataStore<Preferences> by preferencesDataStore(name = "dristi_usage_stats")

data class UsageStats(
    val voiceTurns: Int = 0,
    val sttAudioSeconds: Double = 0.0,
    val ttsCharacters: Long = 0L,
    val creditsExhausted: Boolean = false,
)

/**
 * Tracks real on-device Sarvam voice usage (since Sarvam does not expose a public REST endpoint
 * for Model API credit balance) and remembers whether HTTP 402 (credits exhausted) was hit.
 */
class UsageStatsStore(private val context: Context) {
    private val keyVoiceTurns = intPreferencesKey("voice_turns")
    private val keySttSeconds = doublePreferencesKey("stt_audio_seconds")
    private val keyTtsChars = longPreferencesKey("tts_characters")
    private val keyCreditsExhausted = booleanPreferencesKey("credits_exhausted")

    val stats: Flow<UsageStats> = context.usageDataStore.data.map { prefs ->
        UsageStats(
            voiceTurns = prefs[keyVoiceTurns] ?: 0,
            sttAudioSeconds = prefs[keySttSeconds] ?: 0.0,
            ttsCharacters = prefs[keyTtsChars] ?: 0L,
            creditsExhausted = prefs[keyCreditsExhausted] ?: false,
        )
    }

    suspend fun recordVoiceTurn() {
        context.usageDataStore.edit { prefs ->
            prefs[keyVoiceTurns] = (prefs[keyVoiceTurns] ?: 0) + 1
            prefs[keyCreditsExhausted] = false
        }
    }

    suspend fun recordSttSeconds(seconds: Double) {
        if (seconds <= 0.0) return
        context.usageDataStore.edit { prefs ->
            prefs[keySttSeconds] = (prefs[keySttSeconds] ?: 0.0) + seconds
        }
    }

    suspend fun recordTtsCharacters(charCount: Int) {
        if (charCount <= 0) return
        context.usageDataStore.edit { prefs ->
            prefs[keyTtsChars] = (prefs[keyTtsChars] ?: 0L) + charCount.toLong()
            prefs[keyCreditsExhausted] = false
        }
    }

    suspend fun markCreditsExhausted(exhausted: Boolean) {
        context.usageDataStore.edit { prefs ->
            prefs[keyCreditsExhausted] = exhausted
        }
    }

    suspend fun reset() {
        context.usageDataStore.edit { prefs ->
            prefs.clear()
        }
    }
}
