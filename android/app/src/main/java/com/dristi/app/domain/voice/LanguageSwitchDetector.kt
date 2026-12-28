package com.dristi.app.domain.voice

import com.dristi.app.data.voice.SarvamVoiceConfig
import java.util.Locale

sealed interface ExplicitLanguageCommand {
    data class Switch(val languageCode: String) : ExplicitLanguageCommand
    data object Auto : ExplicitLanguageCommand
}

/**
 * Pure-Kotlin deterministic helper for:
 * 1. Detecting explicit user requests to switch or unlock the voice language
 *    (English, romanized Indic, and native Indic scripts) before calling the LLM.
 * 2. Resolving spoken language without blindly trusting `en-IN` on Latin transcripts
 *    from Saaras auto-detect, and always preferring Indic script blocks over STT tags.
 */
object LanguageSwitchDetector {

    private val AUTO_PATTERNS: List<Regex> = listOf(
        Regex("""^\s*auto(?:\s*-?\s*detect)?\s*[.!?]*\s*$""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:switch|change|set|go\s+back|reset)\s+(?:language\s+)?to\s+auto(?:\s*-?\s*detect)?\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:enable|turn\s+on|use)\s+auto(?:\s*-?\s*detect)?(?:\s+language)?\b""", RegexOption.IGNORE_CASE),
        Regex("""\bunlock\s+(?:the\s+)?language\b""", RegexOption.IGNORE_CASE),
        Regex("""\bauto\s*-?\s*detect\s+(?:the\s+)?language\b""", RegexOption.IGNORE_CASE),
    )

    private val ENGLISH_SWITCH_VERB = Regex(
        """\b(?:speak|talk|reply|respond|answer|converse|chat)(?:\s+to\s+me)?(?:\s+in)?\s+([a-z]+)\b|\b(?:switch|change|set)(?:\s+(?:the\s+)?language)?\s+to\s+([a-z]+)\b|\buse\s+([a-z]+)\s+language\b""",
        RegexOption.IGNORE_CASE,
    )

    private val LANGUAGE_NAME_TO_CODE: Map<String, String> = mapOf(
        "english" to "en-IN",
        "hindi" to "hi-IN",
        "telugu" to "te-IN",
        "kannada" to "kn-IN",
        "tamil" to "ta-IN",
        "tamizh" to "ta-IN",
        "malayalam" to "ml-IN",
        "bengali" to "bn-IN",
        "bangla" to "bn-IN",
        "marathi" to "mr-IN",
        "gujarati" to "gu-IN",
        "punjabi" to "pa-IN",
        "odia" to "or-IN",
        "oriya" to "or-IN",
    )

    // Explicit switch phrases in romanized Indic and native scripts.
    private val PHRASE_SWITCH_RULES: List<Pair<String, List<Regex>>> = listOf(
        "te-IN" to listOf(
            Regex("""\btelugu\s*lo\s+(?:matladu|maatladu|cheppu|reply|answer|speak)\b""", RegexOption.IGNORE_CASE),
            Regex("""తెలుగులో\s*(?:మాట్లాడు|చెప్పు|చెప్పండి|మాట్లాడండి)"""),
            Regex("""तेलुगु\s+में\s+(?:बोलो|बोलिए|बात\s+करो)"""),
            Regex("""ತೆಲುಗಿನಲ್ಲಿ\s+(?:ಮಾತನಾಡು|ಹೇಳಿ)"""),
            Regex("""தெலுங்கில்\s+(?:பேசு|சொல்லுங்கள்)"""),
        ),
        "kn-IN" to listOf(
            Regex("""\bkannada\s*(?:dalli|lli)\s+(?:maatadu|matadu|heli|reply|speak)\b""", RegexOption.IGNORE_CASE),
            Regex("""ಕನ್ನಡದಲ್ಲಿ\s*(?:ಮಾತನಾಡು|ಮಾತನಾಡಿ|ಹೇಳಿ|ಹೇಳು)"""),
            Regex("""कन्नड़\s+में\s+(?:बोलो|बोलिए|बात\s+करो)"""),
            Regex("""కన్నడలో\s+(?:మాట్లాడు|చెప్పు)"""),
            Regex("""கன்னடத்தில்\s+(?:பேசு|சொல்லுங்கள்)"""),
        ),
        "hi-IN" to listOf(
            Regex("""\bhindi\s*(?:mein|me|main)\s+(?:bolo|boliye|baat\s+karo|batao|jawab\s+do|reply|speak)\b""", RegexOption.IGNORE_CASE),
            Regex("""(?:हिंदी|हिन्दी)\s+में\s+(?:बोलो|बोलिए|बात\s+करो|बताओ|जवाब\s+दो)"""),
            Regex("""హిందీలో\s+(?:మాట్లాడు|చెప్పు)"""),
            Regex("""ಹಿಂದಿಯಲ್ಲಿ\s+(?:ಮಾತನಾಡು|ಹೇಳಿ)"""),
            Regex("""இந்தியில்\s+(?:பேசு|சொல்லுங்கள்)"""),
            Regex("""হিন্দিতে\s+(?:বলো|বলুন)"""),
        ),
        "ta-IN" to listOf(
            Regex("""\b(?:tamil|tamizh)\s*(?:il|la)\s+(?:pesu|pesunga|sollunga|sollu)\b""", RegexOption.IGNORE_CASE),
            Regex("""தமிழில்\s*(?:பேசு|பேசுங்கள்|சொல்லுங்கள்|சொல்லு)"""),
            Regex("""तमिल\s+में\s+(?:बोलो|बोलिए|बात\s+करो)"""),
            Regex("""తమిళంలో\s+(?:మాట్లాడు|చెప్పు)"""),
            Regex("""ತಮಿಳಿನಲ್ಲಿ\s+(?:ಮಾತನಾಡು|ಹೇಳಿ)"""),
        ),
        "ml-IN" to listOf(
            Regex("""\bmalayal(?:am|a)?\s*(?:thil|il)\s+(?:samsarikku|samsarikkuka|parayu)\b""", RegexOption.IGNORE_CASE),
            Regex("""മലയാളത്തിൽ\s*(?:സംസാരിക്കൂ|സംസാരിക്കുക|പറയൂ)"""),
            Regex("""मलयालम\s+में\s+(?:बोलो|बोलिए|बात\s+करो)"""),
        ),
        "bn-IN" to listOf(
            Regex("""\bbangla\s*(?:y|te)\s+(?:bolo|bolun|kotha\s+bolo)\b""", RegexOption.IGNORE_CASE),
            Regex("""বাংলা[য়য়]\s*(?:বলো|বলুন|কথা\s+বলো)"""),
            Regex("""बंगाली\s+में\s+(?:बोलो|बोलिए|बात\s+करो)"""),
        ),
        "mr-IN" to listOf(
            Regex("""\bmarathi\s*(?:t|madhe)\s+(?:bola|sanga)\b""", RegexOption.IGNORE_CASE),
            Regex("""मराठी(?:त|\s+मध्ये|\s+में)\s+(?:बोला|बोलो|सांगा)"""),
        ),
        "gu-IN" to listOf(
            Regex("""\bgujarati\s*(?:ma)\s+(?:bolo|kaho|vaat\s+karo)\b""", RegexOption.IGNORE_CASE),
            Regex("""ગુજરાતીમાં\s*(?:બોલો|કહો)"""),
            Regex("""गुजराती\s+में\s+(?:बोलो|बोलिए)"""),
        ),
        "pa-IN" to listOf(
            Regex("""\bpunjabi\s*(?:vich|ch)\s+(?:bolo|gal\s+karo|gall\s+karo)\b""", RegexOption.IGNORE_CASE),
            Regex("""ਪੰਜਾਬੀ\s+ਵਿੱਚ\s*(?:ਬੋਲੋ|ਗੱਲ\s+ਕਰੋ)"""),
            Regex("""पंजाबी\s+में\s+(?:बोलो|बोलिए)"""),
        ),
        "or-IN" to listOf(
            Regex("""\b(?:odia|oriya)\s*(?:re)\s+(?:kuha|kaha|katha\s+hua)\b""", RegexOption.IGNORE_CASE),
            Regex("""ଓଡ଼ିଆରେ\s*(?:କୁହ|କହ)"""),
            Regex("""(?:ओडिया|उड़िया)\s+में\s+(?:बोलो|बोलिए)"""),
        ),
        "en-IN" to listOf(
            Regex("""\benglish\s*(?:lo|dalli|mein|me|il|e|ma|vich|re)\s+(?:matladu|maatadu|bolo|pesu|samsarikku|kuha|bola)\b""", RegexOption.IGNORE_CASE),
            Regex("""(?:अंग्रेजी|अंग्रेज़ी|इंग्लिश)\s+में\s+(?:बोलो|बोलिए|बात\s+करो)"""),
            Regex("""ఇంగ్లీష్\s*లో\s+(?:మాట్లాడు|చెప్పు)"""),
            Regex("""ಇಂಗ್ಲಿಷ್\s*ನಲ್ಲಿ\s+(?:ಮಾತನಾಡು|ಹೇಳಿ)"""),
            Regex("""ஆங்கிலத்தில்\s+(?:பேசு|சொல்லுங்கள்)"""),
        ),
    )

    // Lighter romanized Indic lexical hints used when STT returns Latin text tagged `en-IN`.
    private val ROMANIZED_INDIC_HINTS: List<Pair<String, List<Regex>>> = listOf(
        "te-IN" to listOf(
            Regex("""\b(?:telugulo|matladu|maatladu|cheppu|cheppandi|ela\s+unnaru|namaskaram|bagunnara|emiti|ikkada)\b""", RegexOption.IGNORE_CASE),
        ),
        "kn-IN" to listOf(
            Regex("""\b(?:kannadadalli|kannadalli|maatadu|matadu|hegiddira|dhanyavadagalu|eshtu|illi|namaskara)\b""", RegexOption.IGNORE_CASE),
        ),
        "hi-IN" to listOf(
            Regex("""\b(?:hindimein|hindi\s+mein|hindi\s+me|kaise\s+ho|kya\s+hai|baat\s+karo|batao|shukriya|dhanyavaad|theek\s+hai|namaste|bolo)\b""", RegexOption.IGNORE_CASE),
        ),
        "ta-IN" to listOf(
            Regex("""\b(?:tamilil|tamizhil|pesu|pesunga|vanakkam|eppadi|sollunga|nandri|irukkinga)\b""", RegexOption.IGNORE_CASE),
        ),
        "ml-IN" to listOf(
            Regex("""\b(?:malayalathil|samsarikku|enthanu|sughamano|parayu|nanni)\b""", RegexOption.IGNORE_CASE),
        ),
        "bn-IN" to listOf(
            Regex("""\b(?:banglay|kemon\s+acho|kotha\s+bolo|dhonnobad|nomoshkar)\b""", RegexOption.IGNORE_CASE),
        ),
        "mr-IN" to listOf(
            Regex("""\b(?:marathit|kasa\s+ahes|kashi\s+ahes|mala\s+sanga|dhanyavad)\b""", RegexOption.IGNORE_CASE),
        ),
        "gu-IN" to listOf(
            Regex("""\b(?:gujaratima|kem\s+cho|majama|aabhar)\b""", RegexOption.IGNORE_CASE),
        ),
        "pa-IN" to listOf(
            Regex("""\b(?:punjabi\s+vich|kivein\s+ho|sat\s+sri\s+akal|ki\s+haal)\b""", RegexOption.IGNORE_CASE),
        ),
        "or-IN" to listOf(
            Regex("""\b(?:odiare|kemiti\s+achanti|kemiti\s+acha|dhanyabad)\b""", RegexOption.IGNORE_CASE),
        ),
    )

    private val MARATHI_DEVANAGARI_HINTS = listOf("मराठी", "आहे", "नाही", "मला", "तुला", "बोला", "सांगा", "कसा", "कशी")

    private val COMMON_ENGLISH_WORDS: Set<String> = setOf(
        "the", "is", "are", "was", "were", "what", "how", "why", "where", "when", "who",
        "can", "could", "would", "should", "will", "please", "tell", "me", "my", "you",
        "your", "this", "that", "these", "those", "for", "with", "about", "have", "has",
        "from", "time", "today", "tomorrow", "weather", "translate", "read", "show",
        "open", "set", "make", "give", "find", "search", "help", "and", "not", "yes",
        "explain", "meaning", "call", "hello", "hi", "hey",
    )

    fun detectExplicitSwitch(text: String): ExplicitLanguageCommand? {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return null

        if (AUTO_PATTERNS.any { it.containsMatchIn(cleaned) }) {
            return ExplicitLanguageCommand.Auto
        }

        // Check native/romanized explicit switch phrases first (most specific).
        for ((code, patterns) in PHRASE_SWITCH_RULES) {
            if (patterns.any { it.containsMatchIn(cleaned) }) {
                return ExplicitLanguageCommand.Switch(code)
            }
        }

        // Check English switch verb + language name.
        val match = ENGLISH_SWITCH_VERB.find(cleaned)
        if (match != null) {
            val langToken = match.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.lowercase(Locale.ROOT)
            val code = langToken?.let { LANGUAGE_NAME_TO_CODE[it] }
            if (code != null) {
                return ExplicitLanguageCommand.Switch(code)
            }
        }

        return null
    }

    fun hasIndicScript(text: String): Boolean = text.any { it.code in 0x0900..0x0D7F }

    /**
     * Resolves the spoken language for an utterance in AUTO mode:
     * 1. Explicit switch phrases always win.
     * 2. Indic script blocks always override STT language_code (fixing wrong STT tags).
     * 3. Clear romanized Indic words override a Latin `en-IN` tag from Saaras auto-detect.
     * 4. Non-English STT codes are trusted when no script/romanized cue overrides them.
     * 5. Latin text with `en-IN` is treated as unknown unless it looks clearly English;
     *    otherwise falls back to [fallback].
     */
    fun inferLanguageFromUtterance(
        text: String,
        sttLanguageCode: String?,
        fallback: String,
    ): String {
        val normalizedFallback = SarvamVoiceConfig.normalizeLanguageCode(fallback)
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return normalizedFallback

        val explicit = detectExplicitSwitch(cleaned)
        if (explicit is ExplicitLanguageCommand.Switch) {
            return explicit.languageCode
        }

        if (hasIndicScript(cleaned)) {
            val scriptLang = SarvamVoiceConfig.inferLanguageFromScript(cleaned, normalizedFallback)
            if (scriptLang == "hi-IN" && MARATHI_DEVANAGARI_HINTS.any { it in cleaned }) {
                return "mr-IN"
            }
            return scriptLang
        }

        // Latin-only transcript: check romanized Indic cues before trusting STT `en-IN`.
        for ((code, patterns) in ROMANIZED_INDIC_HINTS) {
            if (patterns.any { it.containsMatchIn(cleaned) }) {
                return code
            }
        }

        val cleanStt = cleanSttCode(sttLanguageCode)
        if (cleanStt != null && !cleanStt.equals("en-IN", ignoreCase = true)) {
            return SarvamVoiceConfig.normalizeLanguageCode(cleanStt)
        }

        // Treat Latin + `en-IN` (or null) as unknown unless clearly English.
        val words = cleaned.lowercase(Locale.ROOT)
            .split(Regex("""[^a-z]+"""))
            .filter { it.isNotEmpty() }
        val englishMatches = words.count { it in COMMON_ENGLISH_WORDS }
        if (englishMatches >= 2 || (words.size == 1 && words[0] in setOf("hello", "hey", "hi"))) {
            return "en-IN"
        }

        return normalizedFallback
    }

    private fun cleanSttCode(raw: String?): String? = raw
        ?.trim()
        ?.takeIf {
            it.isNotEmpty() &&
                !it.equals(SarvamVoiceConfig.STT_LANGUAGE_AUTO, ignoreCase = true) &&
                !it.equals("unknown", ignoreCase = true)
        }
}
