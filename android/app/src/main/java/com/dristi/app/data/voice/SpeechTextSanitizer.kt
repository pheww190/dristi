package com.dristi.app.data.voice

/**
 * Strips markdown markup so Sarvam Bulbul TTS speaks clean natural prose
 * instead of reading asterisks, URLs, backticks, or headers aloud.
 */
object SpeechTextSanitizer {
    private val codeBlockRegex = Regex("```[\\s\\S]*?```")
    private val inlineCodeRegex = Regex("`([^`]+)`")
    private val markdownLinkRegex = Regex("\\[([^\\]]+)\\]\\([^)]+\\)")
    private val headingPrefixRegex = Regex("(?m)^#{1,6}\\s+")
    private val bulletPrefixRegex = Regex("(?m)^\\s*[-*•+]\\s+")
    private val boldItalicRegex = Regex("\\*{1,3}([^*]+)\\*{1,3}|_{1,3}([^_]+)_{1,3}")
    private val whitespaceRegex = Regex("\\s+")

    fun sanitizeForSpeech(rawText: String): String {
        var text = rawText
        text = codeBlockRegex.replace(text, " I have included the code in chat. ")
        text = inlineCodeRegex.replace(text, "$1")
        text = markdownLinkRegex.replace(text, "$1")
        text = headingPrefixRegex.replace(text, "")
        text = bulletPrefixRegex.replace(text, "")
        text = boldItalicRegex.replace(text) { match ->
            match.groupValues[1].ifEmpty { match.groupValues[2] }
        }
        text = text.replace("*", "").replace("#", "")
        text = whitespaceRegex.replace(text, " ").trim()
        return text
    }

    /**
     * Splits text into chunks at most [maxChars] long (Sarvam TTS WS limit is 2,500 chars per frame),
     * preferring sentence boundaries and falling back to whitespace.
     */
    fun splitIntoTtsChunks(
        text: String,
        maxChars: Int = SarvamVoiceConfig.TTS_MAX_TEXT_CHUNK_CHARS,
    ): List<String> {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.length <= maxChars) return listOf(cleaned)

        val chunks = mutableListOf<String>()
        var remaining = cleaned
        while (remaining.length > maxChars) {
            val window = remaining.substring(0, maxChars)
            val sentenceBreak = maxOf(
                window.lastIndexOf(". "),
                window.lastIndexOf("। "),
                window.lastIndexOf("? "),
                window.lastIndexOf("! "),
            )
            val splitAt = when {
                sentenceBreak > maxChars / 3 -> sentenceBreak + 1
                else -> window.lastIndexOf(' ').takeIf { it > 0 } ?: maxChars
            }
            chunks += remaining.substring(0, splitAt).trim()
            remaining = remaining.substring(splitAt).trim()
        }
        if (remaining.isNotEmpty()) {
            chunks += remaining
        }
        return chunks
    }
}
