package com.dristi.app

import com.dristi.app.data.voice.DualVoiceResponseParser
import com.dristi.app.data.voice.SarvamVoiceConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class DualVoiceResponseParserTest {

    @Test
    fun parsesCaseOneEnglishDisplayWithNativeVoice() {
        val raw = """{"language_code":"hi-IN","voice_text":"नमस्ते, आज मौसम बहुत अच्छा है।","display_text":"Namaste, aaj mausam bahut accha hai. (28°C, sunny)"}"""
        val parsed = DualVoiceResponseParser.parse(raw, fallbackLanguageCode = "en-IN")

        assertEquals("hi-IN", parsed.languageCode)
        assertEquals("नमस्ते, आज मौसम बहुत अच्छा है।", parsed.voiceText)
        assertEquals("Namaste, aaj mausam bahut accha hai. (28°C, sunny)", parsed.displayText)
    }

    @Test
    fun parsesFencedJsonPayload() {
        val raw = """
            ```json
            {"language_code":"ta-IN","voice_text":"வணக்கம்","display_text":"Vanakkam"}
            ```
        """.trimIndent()
        val parsed = DualVoiceResponseParser.parse(raw, fallbackLanguageCode = "en-IN")

        assertEquals("ta-IN", parsed.languageCode)
        assertEquals("வணக்கம்", parsed.voiceText)
        assertEquals("Vanakkam", parsed.displayText)
    }

    @Test
    fun fallsBackToPlainTextWhenNotJson() {
        val parsed = DualVoiceResponseParser.parse("Hello there!", fallbackLanguageCode = "en-IN")
        assertEquals("en-IN", parsed.languageCode)
        assertEquals("Hello there!", parsed.voiceText)
        assertEquals("Hello there!", parsed.displayText)
    }

    @Test
    fun mapsOdiaLanguageCodesBetweenSttAndTts() {
        assertEquals("or-IN", SarvamVoiceConfig.toSttLanguageCode("od-IN"))
        assertEquals("od-IN", SarvamVoiceConfig.toTtsLanguageCode("or-IN"))
        assertEquals("hi-IN", SarvamVoiceConfig.toTtsLanguageCode("auto", fallback = "hi-IN"))
        assertEquals("auto", SarvamVoiceConfig.toSttLanguageCode("auto"))
    }

    @Test
    fun infersLanguageFromUnicodeScript() {
        assertEquals("hi-IN", SarvamVoiceConfig.inferLanguageFromScript("नमस्ते", "en-IN"))
        assertEquals("ta-IN", SarvamVoiceConfig.inferLanguageFromScript("வணக்கம்", "en-IN"))
        assertEquals("en-IN", SarvamVoiceConfig.inferLanguageFromScript("Hello", "en-IN"))
    }

    @Test
    fun selectsCompatibleSpeakersPerBulbulModel() {
        assertEquals("shubh_enhi_ads", SarvamVoiceConfig.defaultSpeakerForModel(SarvamVoiceConfig.TTS_MODEL_V4_FLASH))
        assertEquals("shubh", SarvamVoiceConfig.defaultSpeakerForModel(SarvamVoiceConfig.TTS_MODEL_V3))
        assertEquals(
            true,
            SarvamVoiceConfig.speakersForModel(SarvamVoiceConfig.TTS_MODEL_V3).any { it.id == "priya" },
        )
        assertEquals(
            false,
            SarvamVoiceConfig.speakersForModel(SarvamVoiceConfig.TTS_MODEL_V4_FLASH).any { it.id == "priya" },
        )
    }
}
