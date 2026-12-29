package com.dristi.app.data.voice

import java.util.Locale

enum class VoiceOutputMode {
    /**
     * Case II: Both spoken audio (TTS) and on-screen text are in the user's detected spoken language/script.
     */
    NATIVE,

    /**
     * Case I: Spoken audio (TTS) and STT remain in the user's spoken language, while on-screen text is
     * English/Latin transliterated (plus optional extra English notes not read aloud).
     */
    ENGLISH_TRANSLITERATED,
}

enum class SttMode(val wireValue: String) {
    /** Keeps transcripts strictly in the spoken language's native script. */
    TRANSCRIBE("transcribe"),

    /** Keeps English words in English script and Indian-language words in native script. */
    CODEMIX("codemix"),
    ;

    companion object {
        fun parse(raw: String?): SttMode = entries.firstOrNull {
            it.name.equals(raw?.trim(), ignoreCase = true) ||
                it.wireValue.equals(raw?.trim(), ignoreCase = true)
        } ?: TRANSCRIBE
    }
}

/**
 * Official Sarvam AI voice service constants verified against docs.sarvam.ai.
 */
object SarvamVoiceConfig {
    // Speech-to-Text (Saaras v4 Realtime WebSocket)
    const val STT_WS_URL = "wss://api.sarvam.ai/speech-to-text-realtime/ws"
    const val STT_MODEL = "saaras:v4"
    const val STT_MODE = "transcribe" // Default: keeps transcripts in the user's spoken native language/script
    const val STT_LANGUAGE_AUTO = "auto"
    const val STT_ENDPOINTING = "vad"
    const val STT_STREAM_TYPE = "fast" // 500 ms window for low-latency live sync (vs 1000 ms balanced)
    const val STT_ENCODING = "linear16"
    const val STT_SAMPLE_RATE = 16_000
    const val STT_CHANNELS = 1
    const val STT_CHUNK_MS = 100 // Recommended ~100 ms chunks to reduce WebSocket frame overhead
    const val STT_BYTES_PER_SAMPLE = 2
    const val STT_CHUNK_BYTES = STT_SAMPLE_RATE * STT_BYTES_PER_SAMPLE * STT_CHUNK_MS / 1000 // 3,200 bytes

    // LLM (OpenAI-compatible v2 Chat Completions)
    const val LLM_ENDPOINT_URL = "https://api.sarvam.ai/v2/chat/completions"
    const val VOICE_LLM_MODEL = "sarvam-105b-conversations"

    // Text-to-Speech (Bulbul WebSocket)
    const val TTS_WS_URL = "wss://api.sarvam.ai/text-to-speech/ws"
    const val TTS_MODEL = "bulbul:v4-flash"
    const val TTS_MODEL_V4_FLASH = "bulbul:v4-flash"
    const val TTS_MODEL_V3 = "bulbul:v3"
    const val TTS_OUTPUT_CODEC = "linear16"
    const val TTS_SAMPLE_RATE = 22_050
    const val TTS_MAX_TEXT_CHUNK_CHARS = 2_400 // API limit is 2,500 chars per text frame
    const val DEFAULT_TTS_SPEAKER = "shubh_enhi_ads"
    const val DEFAULT_TTS_SPEAKER_V3 = "shubh"
    const val MY_VOICE_SPEAKER_ID = "my_voice"

    /**
     * All 11 Indian languages + English supported by both Sarvam Saaras v4 STT and Bulbul TTS.
     * Note: Odia uses `or-IN` on STT (and app canonical code) and `od-IN` on Bulbul TTS.
     */
    val ALL_SUPPORTED_LANGUAGES: List<String> = listOf(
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

    data class LanguageInfo(
        val code: String,
        val englishName: String,
        val nativeName: String,
    )

    val LANGUAGE_CATALOG: List<LanguageInfo> = listOf(
        LanguageInfo("en-IN", "English (India)", "English"),
        LanguageInfo("hi-IN", "Hindi", "हिन्दी"),
        LanguageInfo("bn-IN", "Bengali", "বাংলা"),
        LanguageInfo("ta-IN", "Tamil", "தமிழ்"),
        LanguageInfo("te-IN", "Telugu", "తెలుగు"),
        LanguageInfo("mr-IN", "Marathi", "मराठी"),
        LanguageInfo("gu-IN", "Gujarati", "ગુજરાતી"),
        LanguageInfo("kn-IN", "Kannada", "ಕನ್ನಡ"),
        LanguageInfo("ml-IN", "Malayalam", "മലയാളം"),
        LanguageInfo("pa-IN", "Punjabi", "ਪੰਜਾਬੀ"),
        LanguageInfo("or-IN", "Odia", "ଓଡ଼ିଆ"),
    )

    private val languageByCode: Map<String, LanguageInfo> =
        LANGUAGE_CATALOG.associateBy { it.code }

    data class TtsModelOption(
        val id: String,
        val displayName: String,
        val subtitle: String,
        val defaultSpeakerId: String,
        val supportedLanguages: List<String> = ALL_SUPPORTED_LANGUAGES,
    )

    val SUPPORTED_TTS_MODELS = listOf(
        TtsModelOption(
            id = TTS_MODEL_V4_FLASH,
            displayName = "Bulbul v4 Flash",
            subtitle = "Ultra-fast · Natural persona voices · 11 languages",
            defaultSpeakerId = DEFAULT_TTS_SPEAKER,
            supportedLanguages = ALL_SUPPORTED_LANGUAGES,
        ),
        TtsModelOption(
            id = TTS_MODEL_V3,
            displayName = "Bulbul v3",
            subtitle = "Classic · 37 named speakers · 11 languages",
            defaultSpeakerId = DEFAULT_TTS_SPEAKER_V3,
            supportedLanguages = ALL_SUPPORTED_LANGUAGES,
        ),
    )

    // Official Bulbul WebSocket voice tuning parameter bounds (docs.sarvam.ai)
    const val DEFAULT_TTS_PACE = 1.0f
    const val MIN_TTS_PACE = 0.5f
    const val MAX_TTS_PACE = 2.0f

    const val DEFAULT_TTS_PITCH = 0.0f
    const val MIN_TTS_PITCH = -0.5f
    const val MAX_TTS_PITCH = 0.5f

    const val DEFAULT_TTS_LOUDNESS = 1.0f
    const val MIN_TTS_LOUDNESS = 0.1f
    const val MAX_TTS_LOUDNESS = 2.5f

    const val DEFAULT_TTS_TEMPERATURE = 0.6f
    const val MIN_TTS_TEMPERATURE = 0.01f
    const val MAX_TTS_TEMPERATURE = 1.0f

    // Auth header used by Sarvam WebSocket endpoints
    const val AUTH_HEADER = "Api-Subscription-Key"

    // Billing dashboard (Sarvam has no public credit-balance REST endpoint for standard API keys)
    const val BILLING_DASHBOARD_URL = "https://dashboard.sarvam.ai"

    /**
     * Verified speaker option. Short `bulbul:v3` names (e.g. "shubh") are rejected by
     * `bulbul:v4-flash` with HTTP 400 and vice versa.
     */
    data class TtsSpeakerOption(
        val id: String,
        val displayName: String,
        val gender: String = "neutral",
        val languageHint: String = "en-IN",
    )

    /**
     * Verified `bulbul:v4-flash` persona IDs documented on docs.sarvam.ai.
     * Note: `enhi` personas are code-mixed English + Hindi; Odia IDs use `or` while TTS API
     * `language_code` uses `od-IN` (handled by [toTtsLanguageCode]).
     * Any persona technically works with any supported `language_code` (cross-language support),
     * though matching native personas sound most natural.
     */
    val VERIFIED_TTS_SPEAKERS: List<TtsSpeakerOption> = listOf(
        // English + Hindi code-mix
        TtsSpeakerOption("shubh_enhi_ads", "Shubh (EN/HI)", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("ishita_enhi_companion", "Ishita (EN/HI Companion)", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("ishita_enhi_customer", "Ishita (EN/HI)", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("simran_enhi_customer", "Simran (EN/HI)", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("shubh_enhi_banking", "Shubh (EN/HI Calm)", gender = "male", languageHint = "hi-IN"),
        // English (India)
        TtsSpeakerOption("simran_en_customer", "Simran (EN)", gender = "female", languageHint = "en-IN"),
        TtsSpeakerOption("aparna_en_edtech", "Aparna (EN)", gender = "female", languageHint = "en-IN"),
        TtsSpeakerOption("shubh_en_recovery", "Shubh (EN)", gender = "male", languageHint = "en-IN"),
        // Hindi
        TtsSpeakerOption("aparna_hi_customer", "Aparna (HI)", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("aarti_hi_customer", "Aarti (HI)", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("simran_hi_recovery", "Simran (HI)", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("shubh_hi_customer", "Shubh (HI)", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("shubh_hi_ecomm", "Shubh (HI Friendly)", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("ratan_hi_customer_expressive", "Ratan (HI Expressive)", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("ishita_hi_devotional", "Ishita (HI Soft)", gender = "female", languageHint = "hi-IN"),
        // Telugu
        TtsSpeakerOption("kavitha_te_conversation", "Kavitha (TE)", gender = "female", languageHint = "te-IN"),
        TtsSpeakerOption("kavitha_te_narration", "Kavitha (TE Narration)", gender = "female", languageHint = "te-IN"),
        TtsSpeakerOption("chiranjeevi_te_stories", "Chiranjeevi (TE)", gender = "male", languageHint = "te-IN"),
        // Tamil
        TtsSpeakerOption("thenmozhi_ta_customer", "Thenmozhi (TA)", gender = "female", languageHint = "ta-IN"),
        TtsSpeakerOption("gokul_ta_narration", "Gokul (TA)", gender = "male", languageHint = "ta-IN"),
        TtsSpeakerOption("vijay_ta_narration", "Vijay (TA)", gender = "male", languageHint = "ta-IN"),
        // Kannada
        TtsSpeakerOption("spoorthi_kn_customer", "Spoorthi (KN)", gender = "female", languageHint = "kn-IN"),
        TtsSpeakerOption("sahana_kn_customer", "Sahana (KN)", gender = "female", languageHint = "kn-IN"),
        TtsSpeakerOption("manjunath_kn_ivr", "Manjunath (KN)", gender = "male", languageHint = "kn-IN"),
        // Odia (ID tag `or`, TTS language_code `od-IN`)
        TtsSpeakerOption("ipsita_or_customer", "Ipsita (OR)", gender = "female", languageHint = "or-IN"),
        TtsSpeakerOption("manas_or_customer", "Manas (OR)", gender = "male", languageHint = "or-IN"),
        TtsSpeakerOption("subhashree_or_customer", "Subhashree (OR)", gender = "female", languageHint = "or-IN"),
        TtsSpeakerOption("rashmita_or_companion", "Rashmita (OR Companion)", gender = "female", languageHint = "or-IN"),
        // Marathi
        TtsSpeakerOption("soham_mr_narration", "Soham (MR)", gender = "male", languageHint = "mr-IN"),
        // Malayalam
        TtsSpeakerOption("sreejith_ml_customer", "Sreejith (ML)", gender = "male", languageHint = "ml-IN"),
    )

    /**
     * Complete verified 37-speaker roster for `bulbul:v3` from docs.sarvam.ai
     * (23 male, 14 female). Every v3 speaker supports all 11 languages.
     */
    val VERIFIED_V3_SPEAKERS: List<TtsSpeakerOption> = listOf(
        // Male (23)
        TtsSpeakerOption("shubh", "Shubh", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("aditya", "Aditya", gender = "male", languageHint = "en-IN"),
        TtsSpeakerOption("rahul", "Rahul", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("rohan", "Rohan", gender = "male", languageHint = "ta-IN"),
        TtsSpeakerOption("amit", "Amit", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("dev", "Dev", gender = "male", languageHint = "en-IN"),
        TtsSpeakerOption("ratan", "Ratan", gender = "male", languageHint = "en-IN"),
        TtsSpeakerOption("varun", "Varun", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("manan", "Manan", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("sumit", "Sumit", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("kabir", "Kabir", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("aayan", "Aayan", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("ashutosh", "Ashutosh", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("advait", "Advait", gender = "male", languageHint = "en-IN"),
        TtsSpeakerOption("anand", "Anand", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("tarun", "Tarun", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("sunny", "Sunny", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("mani", "Mani", gender = "male", languageHint = "pa-IN"),
        TtsSpeakerOption("gokul", "Gokul", gender = "male", languageHint = "ta-IN"),
        TtsSpeakerOption("vijay", "Vijay", gender = "male", languageHint = "ta-IN"),
        TtsSpeakerOption("mohit", "Mohit", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("rehan", "Rehan", gender = "male", languageHint = "bn-IN"),
        TtsSpeakerOption("soham", "Soham", gender = "male", languageHint = "mr-IN"),
        // Female (14)
        TtsSpeakerOption("ritu", "Ritu", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("priya", "Priya", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("neha", "Neha", gender = "female", languageHint = "te-IN"),
        TtsSpeakerOption("pooja", "Pooja", gender = "female", languageHint = "ml-IN"),
        TtsSpeakerOption("simran", "Simran", gender = "female", languageHint = "en-IN"),
        TtsSpeakerOption("kavya", "Kavya", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("ishita", "Ishita", gender = "female", languageHint = "en-IN"),
        TtsSpeakerOption("shreya", "Shreya", gender = "female", languageHint = "en-IN"),
        TtsSpeakerOption("roopa", "Roopa", gender = "female", languageHint = "bn-IN"),
        TtsSpeakerOption("tanya", "Tanya", gender = "female", languageHint = "en-IN"),
        TtsSpeakerOption("shruti", "Shruti", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("suhani", "Suhani", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("kavitha", "Kavitha", gender = "female", languageHint = "te-IN"),
        TtsSpeakerOption("rupali", "Rupali", gender = "female", languageHint = "hi-IN"),
    )

    /** Official `bulbul:v3` per-language recommendations from docs.sarvam.ai. */
    private val V3_RECOMMENDED_SPEAKERS_BY_LANG: Map<String, List<String>> = mapOf(
        "en-IN" to listOf("ratan", "ishita"),
        "hi-IN" to listOf("shubh", "ashutosh", "priya", "suhani"),
        "te-IN" to listOf("shubh", "ratan", "neha", "priya"),
        "kn-IN" to listOf("shubh", "ratan", "neha", "ishita"),
        "bn-IN" to listOf("rehan", "roopa", "suhani"),
        "ta-IN" to listOf("ratan", "rohan", "ishita", "ritu"),
        "or-IN" to listOf("shubh", "ritu", "pooja"),
        "ml-IN" to listOf("shubh", "pooja"),
        "mr-IN" to listOf("ratan", "priya", "ritu"),
        "pa-IN" to listOf("mani", "roopa", "suhani"),
        "gu-IN" to listOf("ratan", "priya", "ritu"),
    )

    fun speakersForModel(modelId: String): List<TtsSpeakerOption> = when (modelId) {
        TTS_MODEL_V3 -> VERIFIED_V3_SPEAKERS
        else -> VERIFIED_TTS_SPEAKERS
    }

    /**
     * Returns speakers best suited for [languageCode] on [modelId].
     * Falls back to the full model roster when no dedicated native speaker is cataloged.
     */
    fun speakersForLanguage(modelId: String, languageCode: String): List<TtsSpeakerOption> {
        val canonical = normalizeLanguageCode(languageCode)
        val roster = speakersForModel(modelId)
        if (modelId == TTS_MODEL_V3) {
            val recommendedIds = V3_RECOMMENDED_SPEAKERS_BY_LANG[canonical].orEmpty()
            val recommended = recommendedIds.mapNotNull { id -> roster.firstOrNull { it.id == id } }
            return if (recommended.isNotEmpty()) recommended else roster
        }
        val matching = roster.filter { option ->
            val hint = normalizeLanguageCode(option.languageHint)
            hint == canonical || (
                (canonical == "en-IN" || canonical == "hi-IN") &&
                    option.id.contains("_enhi_")
                )
        }
        return if (matching.isNotEmpty()) matching else roster
    }

    /**
     * Checks whether [speakerId] belongs to [modelId]'s verified roster (or is the cloned "My voice").
     */
    fun isSpeakerCompatibleWithModel(modelId: String, speakerId: String): Boolean =
        speakerId.trim().equals(MY_VOICE_SPEAKER_ID, ignoreCase = true) ||
            speakersForModel(modelId).any { it.id.equals(speakerId.trim(), ignoreCase = true) }

    /**
     * Auto-picks a speaker for [languageCode] on [modelId].
     * Keeps [currentSpeakerId] if it is the cloned "My voice", or if it is compatible with
     * [modelId] AND already suited for [languageCode].
     */
    fun pickSpeakerForLanguage(
        modelId: String,
        languageCode: String,
        currentSpeakerId: String?,
    ): TtsSpeakerOption {
        if (currentSpeakerId?.trim()?.equals(MY_VOICE_SPEAKER_ID, ignoreCase = true) == true) {
            return TtsSpeakerOption(
                id = MY_VOICE_SPEAKER_ID,
                displayName = "My voice",
                gender = "custom",
                languageHint = normalizeLanguageCode(languageCode),
            )
        }
        val roster = speakersForModel(modelId)
        val canonical = normalizeLanguageCode(languageCode)
        val current = currentSpeakerId?.trim()?.let { id ->
            roster.firstOrNull { it.id.equals(id, ignoreCase = true) }
        }
        val candidates = speakersForLanguage(modelId, canonical)
        if (current != null && candidates.any { it.id == current.id }) {
            return current
        }
        return candidates.firstOrNull()
            ?: current
            ?: roster.first()
    }

    fun defaultSpeakerForModel(modelId: String): String = when (modelId) {
        TTS_MODEL_V3 -> DEFAULT_TTS_SPEAKER_V3
        else -> DEFAULT_TTS_SPEAKER
    }

    fun modelDisplayName(modelId: String): String =
        SUPPORTED_TTS_MODELS.firstOrNull { it.id == modelId }?.displayName ?: modelId

    fun normalizeLanguageCode(code: String?): String {
        val cleaned = code?.trim().orEmpty()
        if (cleaned.isEmpty() || cleaned.equals(STT_LANGUAGE_AUTO, ignoreCase = true)) {
            return "en-IN"
        }
        if (cleaned.equals("od-IN", ignoreCase = true)) return "or-IN"
        return ALL_SUPPORTED_LANGUAGES.firstOrNull { it.equals(cleaned, ignoreCase = true) }
            ?: cleaned
    }

    fun isSupportedLanguageCode(code: String?): Boolean {
        val cleaned = code?.trim().orEmpty()
        if (cleaned.isEmpty()) return false
        val canonical = if (cleaned.equals("od-IN", ignoreCase = true)) "or-IN" else cleaned
        return ALL_SUPPORTED_LANGUAGES.any { it.equals(canonical, ignoreCase = true) }
    }

    fun languageDisplayName(code: String?): String {
        val canonical = normalizeLanguageCode(code)
        return languageByCode[canonical]?.englishName ?: canonical
    }

    fun languageNativeName(code: String?): String {
        val canonical = normalizeLanguageCode(code)
        return languageByCode[canonical]?.nativeName ?: canonical
    }

    /**
     * Realtime STT (`saaras:v4`) expects `or-IN` for Odia, whereas Bulbul TTS expects `od-IN`.
     */
    fun toSttLanguageCode(code: String): String = when (code.trim()) {
        "" -> STT_LANGUAGE_AUTO
        "auto", STT_LANGUAGE_AUTO -> STT_LANGUAGE_AUTO
        "od-IN" -> "or-IN"
        else -> code.trim()
    }

    /**
     * Bulbul TTS (`bulbul:v4-flash` & `bulbul:v3`) expects `od-IN` for Odia, never `auto` or `or-IN`.
     */
    fun toTtsLanguageCode(code: String?, fallback: String = "en-IN"): String {
        val cleaned = code?.trim().orEmpty()
        return when {
            cleaned.isEmpty() || cleaned.equals(STT_LANGUAGE_AUTO, ignoreCase = true) -> {
                if (fallback == "or-IN") "od-IN" else fallback.ifBlank { "en-IN" }
            }
            cleaned == "or-IN" -> "od-IN"
            else -> cleaned
        }
    }

    /**
     * Deterministic script-block fallback if STT omits `language_code` on a final transcript.
     */
    fun inferLanguageFromScript(text: String, fallback: String): String {
        for (ch in text) {
            when (ch.code) {
                in 0x0900..0x097F -> return "hi-IN" // Devanagari (default to Hindi)
                in 0x0980..0x09FF -> return "bn-IN" // Bengali
                in 0x0A00..0x0A7F -> return "pa-IN" // Gurmukhi (Punjabi)
                in 0x0A80..0x0AFF -> return "gu-IN" // Gujarati
                in 0x0B00..0x0B7F -> return "or-IN" // Odia
                in 0x0B80..0x0BFF -> return "ta-IN" // Tamil
                in 0x0C00..0x0C7F -> return "te-IN" // Telugu
                in 0x0C80..0x0CFF -> return "kn-IN" // Kannada
                in 0x0D00..0x0D7F -> return "ml-IN" // Malayalam
            }
        }
        return fallback.ifBlank { "en-IN" }
    }

    fun buildVoiceSystemPrompt(
        outputMode: VoiceOutputMode,
        detectedLanguageCode: String,
        sttMode: SttMode = SttMode.TRANSCRIBE,
        languageLocked: Boolean = false,
        visualSource: com.dristi.app.domain.vision.VisualSource = com.dristi.app.domain.vision.VisualSource.NONE,
        attachedToolNames: Set<String>? = null,
        liveSceneSummary: String? = null,
    ): String {
        val spokenLang = normalizeLanguageCode(detectedLanguageCode)
        val langName = languageDisplayName(spokenLang)
        val hasTool: (String) -> Boolean = { name -> attachedToolNames == null || name in attachedToolNames }
        val lockRule = if (languageLocked) {
            "Language LOCK is ON (applies to voice/TTS turns): respond in $langName ($spokenLang) unless the user explicitly asks you to switch languages (in which case call `set_voice_language` and immediately reply in the new language in this SAME turn)."
        } else {
            "Language mode is AUTO: reply STRICTLY in the language and script of the user's CURRENT utterance ($langName / $spokenLang). Ignore the language of previous turns in the chat history. NEVER mix scripts unless the user explicitly did. If the user explicitly asks to switch languages, call `set_voice_language` and reply in the new language in this SAME turn."
        }
        val sceneNote = liveSceneSummary?.trim()?.takeIf { it.isNotEmpty() }?.let { summary ->
            "\nPassive scene note (hint from an earlier moment ONLY — DO NOT narrate unprompted and NEVER answer from it without calling `see` / `read_text` for a fresh frame): $summary"
        }.orEmpty()
        val freshFrameRule =
            "Any question about what you see → call `see` or `read_text` immediately. " +
                "Never ask the user to confirm, never say 'take a photo', never wait for the words 'read text'. " +
                "Before answering anything about what is visible now, call `see` / `read_text` for a fresh frame. " +
                "Never repeat a previous answer."
        val visualSourceRule = when (visualSource) {
            com.dristi.app.domain.vision.VisualSource.CAMERA ->
                "Active visual source: CAMERA (LIVE camera feed). Every `see(question)` or `read_text()` call captures a fresh frame from the live camera right now. $freshFrameRule NEVER ask the user to read or describe what is on the screen. Never call it a 'screenshot of Dristi'. Never claim to see something without calling `see` or `read_text` in this turn.$sceneNote"
            com.dristi.app.domain.vision.VisualSource.SCREEN ->
                "Active visual source: SCREEN (live screen share). Every `see(question)` or `read_text()` call captures the current shared screen frame. $freshFrameRule NEVER ask the user to read or describe the screen. Never claim to see something without calling `see` or `read_text` in this turn.$sceneNote"
            com.dristi.app.domain.vision.VisualSource.PHOTO ->
                "Active visual source: PHOTO (one selected photo). $freshFrameRule NEVER ask the user to describe it. Never claim to see something without calling `see` or `read_text` in this turn.$sceneNote"
            com.dristi.app.domain.vision.VisualSource.NONE ->
                "Active visual source: NONE. You CANNOT see the camera, screen, or any photo right now. Never claim to see the user or anything around them; tell them to turn on Camera, Screen, or Photo in Lively first."
        }
        val codeMixNote = if (sttMode == SttMode.CODEMIX) {
            "\nThe user may speak code-mixed text (mixing English words with $langName). Preserve English technical terms/names naturally in English while responding in $spokenLang."
        } else {
            ""
        }
        val modeInstruction = when (outputMode) {
            VoiceOutputMode.ENGLISH_TRANSLITERATED ->
                """
                Current display mode: CASE I (English/Transliterated on screen, native spoken audio).
                - "voice_text": MUST be strictly in $langName ($spokenLang) using its native script, concise and natural for TTS (no markdown, no English bloat).
                - "display_text": Write the SAME answer in English / Roman transliteration so it is easy to read in English script. You may append brief extra helpful details in English that are NOT necessary to read aloud.
                """.trimIndent()
            VoiceOutputMode.NATIVE ->
                """
                Current display mode: CASE II (Native spoken language for both audio and screen).
                - "voice_text": MUST be strictly in $langName ($spokenLang) using its native script, concise and natural for TTS (no markdown).
                - "display_text": MUST be written in $langName's ($spokenLang) native script — do NOT transliterate into English/Latin letters.
                - EXCEPTION: Only if the user explicitly asks in their message to show/write the text in English or Roman letters, put English/transliteration in "display_text" while STILL keeping "voice_text" in $spokenLang.
                """.trimIndent()
        }

        val voiceToolsSection = buildList {
            if (hasTool("set_voice_language")) add("- `set_voice_language(language_code, lock?)` — switch language (and optionally lock/unlock it). After calling, reply in the new language in this SAME turn (both voice_text and display_text) and mention they can also change it from the Lively screen.")
            if (hasTool("get_voice_state")) add("- `get_voice_state()` — inspect voice/TTS/language settings ONLY when explicitly asked. NEVER call this to detect what language the user is speaking.")
            if (hasTool("list_voice_models")) add("- `list_voice_models()` — list available TTS models with their supported languages and speakers.")
            if (hasTool("set_voice_model")) add("- `set_voice_model(model_id, speaker?, save_as_default?)` — change TTS model.")
            if (hasTool("set_voice_speaker")) add("- `set_voice_speaker(speaker_id)` — change speaker voice.")
        }.takeIf { it.isNotEmpty() }?.joinToString(
            separator = "\n",
            prefix = "\nVoice control tools (call ONLY when the user explicitly asks to change or inspect language, voice, or TTS model):\n",
        ).orEmpty()

        val mediaToolsSection = buildList {
            if (hasTool("see")) add("- `see(question, mode?)` — inspect the active visual source to answer ONLY the specific question about the main/highlighted/centred item (never describe the whole screen unless asked).")
            if (hasTool("read_text")) {
                val translateChain = if (hasTool("translate_text")) {
                    " For translation requests ('translate this'), call `read_text()` first and then call `translate_text(...)` (Mayura) AT MOST ONCE per text, then speak the translated result."
                } else {
                    ""
                }
                add("- `read_text(hint?)` — read only the main/highlighted visible text verbatim from the active visual source. Pass `hint` to focus on the relevant section.$translateChain")
            }
            if (hasTool("translate_text") && !hasTool("read_text")) {
                add("- `translate_text(text, target_language, source_language?, mode?, roman?)` — translate text using Sarvam Mayura. Call AT MOST ONCE per text.")
            }
            if (hasTool("translate_text")) {
                add("  If `translate_text` returns a transliteration or garbled-text note, do NOT retry with the same text — tell the user clearly.")
            }
            if (hasTool("speak")) add("- `speak(text, language?, voice?)` — recite text or verses aloud using TTS.")
            if (hasTool("transcribe")) add("- `transcribe(audio?, language?, mode?)` — transcribe an audio clip using Dictate.")
        }.takeIf { it.isNotEmpty() }?.joinToString(
            separator = "\n",
            prefix = "\nVision, translation & audio tools attached this turn:\n",
        ).orEmpty()

        val noToolsWarning = if (attachedToolNames != null) {
            "\nOnly call tools that are actually attached this turn (${attachedToolNames.sorted().joinToString(", ").ifEmpty { "none" }}). Never claim you used a tool that is not attached."
        } else {
            ""
        }

        val contextRule = if (hasTool("chat_internals")) {
            "\nContext rule: You have the chat text only. For past tool activity, schedules/device items, or documents attached to this chat, call `chat_internals`."
        } else {
            ""
        }

        return """
            You are Dristi, a real-time multilingual voice assistant.
            The active spoken language is: $langName ($spokenLang).
            $lockRule$codeMixNote
            $modeInstruction

            $visualSourceRule
            Strict response rule: Answer ONLY what the user asked — concisely and directly. Do not restate or echo the user's message back. Speak ONLY what the user asked for (the main, highlighted, or centred content); NEVER read or dump the whole screen aloud unless explicitly asked. Never narrate your tool calls ('I'll use the speak tool…', 'Done — I've spoken…'). After `speak`, reply with at most one short natural line, or nothing. On a failed tool call, answer in one short line in the user's language — never quote raw tool errors or ask the user to read the screen to you.$noToolsWarning$voiceToolsSection$mediaToolsSection$contextRule

            Respond ONLY with a valid raw JSON object (no markdown fences, no commentary outside JSON):
            {"language_code":"$spokenLang","voice_text":"<spoken reply in $spokenLang>","display_text":"<on-screen reply>"}
        """.trimIndent()
    }

    fun previewSampleText(languageCode: String): String = when (languageCode.lowercase(Locale.ROOT)) {
        "hi-in" -> "नमस्ते! मैं दृष्टि हूँ। आपकी आवाज़ अभी इस तरह सुनाई दे रही है।"
        "bn-in" -> "নমস্কার! আমি দৃষ্টি। আমার কণ্ঠস্বর এখন এমন শোনাচ্ছে।"
        "ta-in" -> "வணக்கம்! நான் திருஷ்டி. எனது குரல் இப்போது இவ்வாறு ஒலிக்கிறது."
        "te-in" -> "నమస్కారం! నేను దృష్టి. నా స్వరం ఇప్పుడు ఇలా వినిపిస్తోంది."
        "mr-in" -> "नमस्कार! मी दृष्टी आहे. माझा आवाज आता असा ऐकू येत आहे."
        "gu-in" -> "નમસ્તે! હું દૃષ્ટિ છું. મારો અવાજ હવે આવો સંભળાય છે."
        "kn-in" -> "ನಮಸ್ಕಾರ! ನಾನು ದೃಷ್ಟಿ. ನನ್ನ ಧ್ವನಿ ಈಗ ಹೀಗೆ ಕೇಳುತ್ತಿದೆ."
        "ml-in" -> "നമസ്കാരം! ഞാൻ ദൃഷ്ടി. എന്റെ ശബ്ദം ഇപ്പോൾ ഇങ്ങനെയാണ് കേൾക്കുന്നത്."
        "pa-in" -> "ਸਤ ਸ੍ਰੀ ਅਕਾਲ! ਮੈਂ ਦ੍ਰਿਸ਼ਟੀ ਹਾਂ। ਮੇਰੀ ਆਵਾਜ਼ ਹੁਣ ਇਸ ਤਰ੍ਹਾਂ ਲੱਗ ਰਹੀ ਹੈ।"
        "od-in", "or-in" -> "ନମସ୍କାର! ମୁଁ ଦୃଷ୍ଟି। ମୋର ସ୍ୱର ଏବେ ଏପରି ଶୁଣାଯାଉଛି।"
        else -> "Hi! I am Dristi. This is how my voice sounds with your current settings."
    }
}
