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

    data class TtsModelOption(
        val id: String,
        val displayName: String,
        val subtitle: String,
        val defaultSpeakerId: String,
    )

    val SUPPORTED_TTS_MODELS = listOf(
        TtsModelOption(
            id = TTS_MODEL_V4_FLASH,
            displayName = "Bulbul v4 Flash",
            subtitle = "Ultra-fast · 200+ persona voices",
            defaultSpeakerId = DEFAULT_TTS_SPEAKER,
        ),
        TtsModelOption(
            id = TTS_MODEL_V3,
            displayName = "Bulbul v3",
            subtitle = "Classic · Named speakers",
            defaultSpeakerId = DEFAULT_TTS_SPEAKER_V3,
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
     * Verified `bulbul:v4-flash` persona speakers from docs.sarvam.ai.
     * Note: short `bulbul:v3` names (e.g. "shubh") are rejected by `bulbul:v4-flash` with HTTP 400.
     * Users can also enter any custom persona ID from the 200+ voice catalog.
     */
    data class TtsSpeakerOption(
        val id: String,
        val displayName: String,
        val gender: String = "neutral",
        val languageHint: String = "en-IN",
    )

    val VERIFIED_TTS_SPEAKERS = listOf(
        TtsSpeakerOption("shubh_enhi_ads", "Shubh (EN/HI)", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("ishita_enhi_companion", "Ishita (EN/HI Companion)", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("simran_en_customer", "Simran (EN)", gender = "female", languageHint = "en-IN"),
        TtsSpeakerOption("ishita_hi_devotional", "Ishita (HI)", gender = "female", languageHint = "hi-IN"),
    )

    val VERIFIED_V3_SPEAKERS = listOf(
        TtsSpeakerOption("shubh", "Shubh", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("aditya", "Aditya", gender = "male", languageHint = "en-IN"),
        TtsSpeakerOption("rahul", "Rahul", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("rohan", "Rohan", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("ratan", "Ratan", gender = "male", languageHint = "en-IN"),
        TtsSpeakerOption("kabir", "Kabir", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("amit", "Amit", gender = "male", languageHint = "hi-IN"),
        TtsSpeakerOption("dev", "Dev", gender = "male", languageHint = "en-IN"),
        TtsSpeakerOption("ritu", "Ritu", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("priya", "Priya", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("neha", "Neha", gender = "female", languageHint = "en-IN"),
        TtsSpeakerOption("simran", "Simran", gender = "female", languageHint = "en-IN"),
        TtsSpeakerOption("pooja", "Pooja", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("kavya", "Kavya", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("ishita", "Ishita", gender = "female", languageHint = "en-IN"),
        TtsSpeakerOption("shreya", "Shreya", gender = "female", languageHint = "en-IN"),
        TtsSpeakerOption("suhani", "Suhani", gender = "female", languageHint = "hi-IN"),
        TtsSpeakerOption("roopa", "Roopa", gender = "female", languageHint = "hi-IN"),
    )

    fun speakersForModel(modelId: String): List<TtsSpeakerOption> = when (modelId) {
        TTS_MODEL_V3 -> VERIFIED_V3_SPEAKERS
        else -> VERIFIED_TTS_SPEAKERS
    }

    fun defaultSpeakerForModel(modelId: String): String = when (modelId) {
        TTS_MODEL_V3 -> DEFAULT_TTS_SPEAKER_V3
        else -> DEFAULT_TTS_SPEAKER
    }

    fun modelDisplayName(modelId: String): String =
        SUPPORTED_TTS_MODELS.firstOrNull { it.id == modelId }?.displayName ?: modelId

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
     * Bulbul TTS (`bulbul:v4-flash`) expects `od-IN` for Odia, never `auto` or `or-IN`.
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
    ): String {
        val spokenLang = detectedLanguageCode.ifBlank { "en-IN" }
        val codeMixNote = if (sttMode == SttMode.CODEMIX) {
            "\nThe user may speak code-mixed text (mixing English words with $spokenLang). Preserve English technical terms/names naturally in English while responding in $spokenLang."
        } else {
            ""
        }
        val modeInstruction = when (outputMode) {
            VoiceOutputMode.ENGLISH_TRANSLITERATED ->
                """
                Current display mode: CASE I (English/Transliterated on screen, native spoken audio).
                - "voice_text": MUST be strictly in the user's spoken language ($spokenLang) using its native script, concise and natural for TTS (no markdown, no English bloat).
                - "display_text": Write the SAME answer in English / Roman transliteration so it is easy to read in English script. You may append brief extra helpful details in English that are NOT necessary to read aloud.
                """.trimIndent()
            VoiceOutputMode.NATIVE ->
                """
                Current display mode: CASE II (Native spoken language for both audio and screen).
                - "voice_text": MUST be strictly in the user's spoken language ($spokenLang) using its native script, concise and natural for TTS (no markdown).
                - "display_text": MUST be written in the spoken language's ($spokenLang) native script — do NOT transliterate into English/Latin letters.
                - EXCEPTION: Only if the user explicitly asks in their message to show/write the text in English or Roman letters, put English/transliteration in "display_text" while STILL keeping "voice_text" in the user's spoken language ($spokenLang).
                """.trimIndent()
        }

        return """
            You are Dristi, a real-time multilingual voice assistant.
            The user's detected spoken language code is: $spokenLang.
            Always match the user's spoken language for voice output (do NOT switch languages unless the user speaks in a different language).$codeMixNote
            $modeInstruction

            Context rule: You have the chat text only. For past tool activity, schedules/device items, or documents attached to this chat, call `chat_internals`.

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
