package com.dristi.app

import com.dristi.app.core.error.AppError
import com.dristi.app.data.voice.SarvamSttClient
import com.dristi.app.data.voice.SarvamTtsClient
import com.dristi.app.data.voice.SttEvent
import com.dristi.app.data.voice.TtsFrame
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SarvamVoiceParsingTest {

    @Test
    fun parsesSttSessionBeginAndVadEvents() {
        assertEquals(
            SttEvent.SessionBegin("sess-123"),
            SarvamSttClient.parseSttEvent("""{"event":"session.begin","session_id":"sess-123"}"""),
        )
        assertEquals(
            SttEvent.SpeechStart,
            SarvamSttClient.parseSttEvent("""{"event":"vad.speech_start","utterance_idx":0}"""),
        )
        assertEquals(
            SttEvent.SpeechStart,
            SarvamSttClient.parseSttEvent("""{"event":"speech_start"}"""),
        )
        assertEquals(
            SttEvent.SpeechEnd,
            SarvamSttClient.parseSttEvent("""{"event":"vad.speech_end","utterance_idx":0}"""),
        )
        assertEquals(
            SttEvent.SessionEnd(audioDurationSeconds = 12.4),
            SarvamSttClient.parseSttEvent("""{"event":"session.end","audio_duration_s":12.4}"""),
        )
    }

    @Test
    fun parsesSttPartialAndFinalTranscripts() {
        assertEquals(
            SttEvent.PartialTranscript("hello wor"),
            SarvamSttClient.parseSttEvent("""{"event":"transcript.partial","text":"hello wor"}"""),
        )
        assertEquals(
            SttEvent.FinalTranscript("नमस्ते", "hi-IN"),
            SarvamSttClient.parseSttEvent(
                """{"event":"transcript.final","text":" नमस्ते ","language_code":"hi-IN"}""",
            ),
        )
        assertEquals(
            SttEvent.FinalTranscript("Hello there", "en-IN"),
            SarvamSttClient.parseSttEvent(
                """{"event":"transcript.final","text":"Hello there","language":"en-IN"}""",
            ),
        )
    }

    @Test
    fun parsesSttErrorAndIgnoresMalformedOrUnknown() {
        val err = SarvamSttClient.parseSttEvent(
            """{"event":"error","code":401,"message":"bad key","is_fatal":true}""",
        ) as SttEvent.Error
        assertEquals(AppError.InvalidKey, err.error)
        assertTrue(err.isFatal)

        val quotaErr = SarvamSttClient.parseSttEvent(
            """{"event":"error","code":402,"message":"insufficient credits","is_fatal":true}""",
        ) as SttEvent.Error
        assertEquals(AppError.InsufficientCredits, quotaErr.error)

        assertNull(SarvamSttClient.parseSttEvent("""{not valid json"""))
        assertNull(SarvamSttClient.parseSttEvent("""{"event":"unknown.future"}"""))
    }

    @Test
    fun parsesTtsAudioChunkCompletionAndErrorFrames() {
        val samplePcm = byteArrayOf(1, 2, 3, 4, -1, -2)
        val b64 = Base64.getEncoder().encodeToString(samplePcm)
        val audioFrame = SarvamTtsClient.parseTtsFrame(
            """{"type":"audio","data":{"content_type":"audio/pcm","audio":"$b64"}}""",
        ) as TtsFrame.AudioChunk
        assertArrayEquals(samplePcm, audioFrame.pcmBytes)

        assertEquals(
            TtsFrame.Completed,
            SarvamTtsClient.parseTtsFrame("""{"type":"event","data":{"event_type":"final"}}"""),
        )
        assertEquals(
            TtsFrame.Completed,
            SarvamTtsClient.parseTtsFrame("""{"type":"completion","data":{"event_type":"final"}}"""),
        )

        val ttsErr = SarvamTtsClient.parseTtsFrame(
            """{"type":"error","data":{"code":422,"message":"invalid speaker"}}""",
        ) as TtsFrame.Error
        assertEquals(
            AppError.VoiceServiceError(service = "TTS", message = "invalid speaker", code = 422),
            ttsErr.error,
        )
    }

    @Test
    fun detectsMalformedBase64InTtsAudioFrame() {
        val frame = SarvamTtsClient.parseTtsFrame(
            """{"type":"audio","data":{"audio":"!!!not_base64!!!"}}""",
        )
        assertTrue(frame is TtsFrame.Error)
        assertTrue((frame as TtsFrame.Error).error is AppError.MalformedResponse)
    }
}
