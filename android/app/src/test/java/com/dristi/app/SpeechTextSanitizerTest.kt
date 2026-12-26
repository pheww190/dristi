package com.dristi.app

import com.dristi.app.data.voice.SpeechTextSanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextSanitizerTest {

    @Test
    fun stripsMarkdownFormattingForNaturalSpeech() {
        val raw = """
            ## Summary
            Here is **bold** and *italic* text with [a link](https://example.com) and `code()`.
            - First point
            - Second point
            ```kotlin
            println("hi")
            ```
        """.trimIndent()

        val sanitized = SpeechTextSanitizer.sanitizeForSpeech(raw)
        assertEquals(
            "Summary Here is bold and italic text with a link and code(). First point Second point I have included the code in chat.",
            sanitized,
        )
    }

    @Test
    fun splitsLongTextRespectingMaxChunkLength() {
        val sentence = "This is a test sentence for Sarvam text to speech. "
        val longText = sentence.repeat(80)
        val chunks = SpeechTextSanitizer.splitIntoTtsChunks(longText, maxChars = 400)

        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 400 })
        assertTrue(chunks.all { it.isNotBlank() })
    }
}
