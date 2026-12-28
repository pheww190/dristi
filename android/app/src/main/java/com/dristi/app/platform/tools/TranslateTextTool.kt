package com.dristi.app.platform.tools

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import com.dristi.app.domain.translate.TranslateMode
import com.dristi.app.domain.translate.TranslationProvider
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Online-only tool to translate text using Sarvam Mayura / Sarvam-Translate.
 * Deliberately NOT listed in `OfflineToolAllowlist`.
 */
class TranslateTextTool(
    private val translationProvider: TranslationProvider,
    private val apiKeyProvider: suspend () -> String,
) : Tool {
    override val name = "translate_text"
    override val description =
        "Translate text into an Indian language or English (online Sarvam Translate / Mayura). " +
            "Call AT MOST ONCE per text — do not retry the same text with different modes if it returns " +
            "a transliteration or unchanged output."
    override val permissionId = ToolPermissions.TRANSLATE_TEXT
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "text" to JsonSchema.stringProp("Text to translate"),
            "target_language" to JsonSchema.stringProp("BCP-47 target language code, e.g. hi-IN, ta-IN, en-IN, bn-IN"),
            "source_language" to JsonSchema.stringProp("Optional BCP-47 source language code or 'auto'"),
            "mode" to JsonSchema.enumStringProp(
                description = "Translation style (formal, classic-colloquial, modern-colloquial, code-mixed)",
                values = TranslateMode.entries.map { it.wireValue },
            ),
            "roman" to JsonSchema.boolProp("If true, output Roman/Latin transliteration when supported"),
        ),
        required = listOf("text", "target_language"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val text = args["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val target = args["target_language"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val source = args["source_language"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifEmpty { "auto" }
        val mode = TranslateMode.fromWire(args["mode"]?.jsonPrimitive?.contentOrNull)
        val roman = args["roman"]?.jsonPrimitive?.booleanOrNull ?: false

        val apiKey = apiKeyProvider().trim()
        if (apiKey.isEmpty()) {
            return ToolResult.Failure(AppError.MissingKey)
        }

        return when (
            val result = translationProvider.translate(
                apiKey = apiKey,
                text = text,
                targetLanguageCode = target,
                sourceLanguageCode = source,
                mode = mode,
                roman = roman,
            )
        ) {
            is AppResult.Success -> {
                val translated = result.value.translatedText.trim()
                val note = detectQualityNote(
                    sourceText = text,
                    outputText = translated,
                    targetLanguage = target,
                    romanRequested = roman,
                )
                val finalOutput = if (note != null) "$translated\n\n$note" else translated
                ToolResult.Success(finalOutput)
            }
            is AppResult.Failure -> ToolResult.Failure(result.error)
        }
    }

    companion object {
        private val INDIC_TRANSLIT_CLUSTERS = Regex("""(?:aa|ee|oo|tt|kk|ll|yy|dd|pp|chh|bh|dh|gh|kh|th|sh|zh|ny)""", RegexOption.IGNORE_CASE)

        private val COMMON_ENGLISH_WORDS = setOf(
            "the", "a", "an", "is", "are", "was", "were", "be", "been", "to", "of", "in", "on", "at",
            "for", "with", "from", "by", "as", "and", "or", "but", "not", "this", "that", "it", "he",
            "she", "we", "they", "you", "my", "your", "our", "their", "what", "which", "who", "how",
            "when", "where", "why", "will", "would", "can", "could", "should", "have", "has", "had",
            "do", "does", "did", "all", "one", "two", "good", "day", "hello", "morning", "name",
        )

        internal fun hasIndicScript(text: String): Boolean = text.any { it.code in 0x0900..0x0D7F }

        internal fun looksLikeTransliteration(
            sourceText: String,
            outputText: String,
            targetLanguage: String,
            romanRequested: Boolean = false,
        ): Boolean {
            if (romanRequested) return false
            val targetNorm = targetLanguage.trim().lowercase()
            if (!targetNorm.startsWith("en")) return false
            if (!hasIndicScript(sourceText)) return false
            if (hasIndicScript(outputText)) return false

            val words = outputText.split(Regex("""[^A-Za-z]+""")).filter { it.isNotEmpty() }
            if (words.size < 2) return false
            val englishHits = words.count { it.lowercase() in COMMON_ENGLISH_WORDS }
            val clusterHits = words.count { INDIC_TRANSLIT_CLUSTERS.containsMatchIn(it) }
            val longWords = words.count { it.length >= 6 }
            return englishHits == 0 && (clusterHits >= 2 || (words.size >= 3 && longWords >= words.size - 1))
        }

        internal fun detectQualityNote(
            sourceText: String,
            outputText: String,
            targetLanguage: String,
            romanRequested: Boolean,
        ): String? {
            val targetNorm = targetLanguage.trim().lowercase()
            if (outputText.isNotEmpty() && outputText == sourceText.trim() && targetNorm.startsWith("en") && hasIndicScript(sourceText)) {
                return "[NOTE: The translation tool returned the original script unchanged (the source text may be obscure or garbled OCR). Do NOT retry translate_text with the same text; tell the user clearly.]"
            }
            if (looksLikeTransliteration(sourceText, outputText, targetLanguage, romanRequested)) {
                return "[NOTE: This output looks like a phonetic transliteration rather than an English translation (the source text may be obscure, constructed, or garbled OCR). Do NOT retry translate_text with the same text; tell the user clearly.]"
            }
            return null
        }
    }
}
