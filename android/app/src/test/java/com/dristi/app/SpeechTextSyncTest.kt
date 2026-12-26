package com.dristi.app

import com.dristi.app.domain.voice.SpeechTextSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextSyncTest {

    @Test
    fun `computeProgress returns zero when playback has not started`() {
        val progress = SpeechTextSync.computeProgress(
            playedMs = 0L,
            writtenMs = 4_000L,
            spokenCharCount = 56,
            streamFinished = true,
        )
        assertEquals(0f, progress, 0.0001f)
    }

    @Test
    fun `computeProgress uses exact written duration once stream finishes`() {
        val progress = SpeechTextSync.computeProgress(
            playedMs = 2_000L,
            writtenMs = 4_000L,
            spokenCharCount = 120,
            streamFinished = true,
        )
        assertEquals(0.5f, progress, 0.0001f)
    }

    @Test
    fun `computeProgress estimates total from char count while streaming`() {
        val progress = SpeechTextSync.computeProgress(
            playedMs = 1_000L,
            writtenMs = 1_000L,
            spokenCharCount = 56, // 56 / 14 = 4_000 ms
            streamFinished = false,
        )
        assertEquals(0.25f, progress, 0.001f)
    }

    @Test
    fun `computeProgress clamps to 1`() {
        val progress = SpeechTextSync.computeProgress(
            playedMs = 9_000L,
            writtenMs = 4_000L,
            spokenCharCount = 20,
            streamFinished = true,
        )
        assertEquals(1f, progress, 0.0001f)
    }

    @Test
    fun `revealAtProgress snaps cleanly to word boundary`() {
        val text = "Here are the ingredients for chicken fried rice"
        val revealed = SpeechTextSync.revealAtProgress(text, 0.25f)
        // Must never chop a word mid-syllable.
        assertTrue("Expected full words, got '$revealed'", text.startsWith(revealed))
        val nextIndex = revealed.length
        assertTrue(
            "Expected word boundary after '$revealed'",
            nextIndex == text.length || text[nextIndex].isWhitespace(),
        )
    }

    @Test
    fun `revealAtProgress handles boundaries`() {
        val text = "Hello world"
        assertEquals("", SpeechTextSync.revealAtProgress("", 0.5f))
        assertEquals("", SpeechTextSync.revealAtProgress(text, 0f))
        assertEquals(text, SpeechTextSync.revealAtProgress(text, 1f))
        assertEquals(text, SpeechTextSync.revealAtProgress(text, 0.996f))
    }
}
