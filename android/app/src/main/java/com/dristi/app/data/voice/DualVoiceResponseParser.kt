package com.dristi.app.data.voice

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class DualVoiceResponse(
    val languageCode: String,
    val voiceText: String,
    val displayText: String,
)

/**
 * Parses the structured dual-output JSON returned by the voice LLM:
 * `{"language_code":"hi-IN","voice_text":"...","display_text":"..."}`
 *
 * Gracefully handles fenced JSON blocks, missing fields, or plain-text fallback responses.
 */
object DualVoiceResponseParser {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonFenceRegex = Regex("(?is)```(?:json)?\\s*(\\{.*?\\})\\s*```")

    fun parse(rawContent: String, fallbackLanguageCode: String): DualVoiceResponse {
        val trimmed = rawContent.trim()
        val candidateJson = extractJsonObject(trimmed)

        if (candidateJson != null) {
            val obj = runCatching { json.parseToJsonElement(candidateJson).jsonObject }.getOrNull()
            if (obj != null) {
                val lang = obj["language_code"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { it.isNotEmpty() && !it.equals("auto", ignoreCase = true) }
                    ?: fallbackLanguageCode
                val voice = obj["voice_text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val display = obj["display_text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

                if (voice.isNotEmpty() || display.isNotEmpty()) {
                    return DualVoiceResponse(
                        languageCode = lang,
                        voiceText = voice.ifEmpty { display },
                        displayText = display.ifEmpty { voice },
                    )
                }
            }
        }

        return DualVoiceResponse(
            languageCode = fallbackLanguageCode,
            voiceText = trimmed,
            displayText = trimmed,
        )
    }

    private fun extractJsonObject(text: String): String? {
        if (text.startsWith("{") && text.endsWith("}")) return text
        jsonFenceRegex.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start >= 0 && end > start) {
            return text.substring(start, end + 1)
        }
        return null
    }
}
