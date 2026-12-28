package com.dristi.app.domain.voice

import com.dristi.app.core.error.AppError
import com.dristi.app.data.chat.ToolCallRecord
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.data.voice.SttMode
import com.dristi.app.data.voice.VoiceOutputMode

enum class VoiceSessionState {
    IDLE,
    CONNECTING,
    LISTENING,
    PROCESSING,
    SPEAKING,
    ERROR,
    STOPPED,
    ;

    val isActive: Boolean
        get() = this == CONNECTING || this == LISTENING || this == PROCESSING || this == SPEAKING
}

data class VoiceSessionSnapshot(
    val state: VoiceSessionState = VoiceSessionState.IDLE,
    val partialTranscript: String = "",
    val detectedLanguageCode: String? = null,
    val effectiveLanguageCode: String = "en-IN",
    val autoDetectLanguage: Boolean = true,
    val languageLocked: Boolean = false,
    val outputMode: VoiceOutputMode = VoiceOutputMode.NATIVE,
    val sttMode: SttMode = SttMode.TRANSCRIBE,
    val ttsModel: String = SarvamVoiceConfig.TTS_MODEL_V4_FLASH,
    val ttsSpeaker: String = SarvamVoiceConfig.DEFAULT_TTS_SPEAKER,
    val error: AppError? = null,
    val bargeInEnabled: Boolean = true,
    val activeTurnId: Long = 0L,
    val assistantFullText: String = "",
    val assistantSpokenProgress: Float = 0f,
    val activeToolName: String? = null,
    val assistantReasoning: String? = null,
    val toolCalls: List<ToolCallRecord> = emptyList(),
    val isMicMuted: Boolean = false,
    val isSpeakerMuted: Boolean = false,
)

/**
 * Pure helper mapping real audio playback progress onto clean word boundaries so Lively's
 * on-screen caption reveals in sync with the speaking AI without cutting words in half.
 */
object SpeechTextSync {
    // Average conversational TTS pace (~14 chars/sec) used only until the full audio stream arrives.
    const val ESTIMATED_CHARS_PER_SEC = 14L

    fun computeProgress(
        playedMs: Long,
        writtenMs: Long,
        spokenCharCount: Int,
        streamFinished: Boolean,
    ): Float {
        if (playedMs <= 0L) return 0f
        val estimatedTotalMs = if (streamFinished && writtenMs > 0L) {
            writtenMs
        } else {
            val fromChars = (spokenCharCount.coerceAtLeast(1) * 1000L / ESTIMATED_CHARS_PER_SEC)
                .coerceAtLeast(1_000L)
            maxOf(writtenMs, fromChars)
        }
        return (playedMs.toFloat() / estimatedTotalMs.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Returns the prefix of [fullText] corresponding to [progress] (0f..1f), snapped to the next
     * clean word boundary so displayed words never flicker mid-syllable.
     */
    fun revealAtProgress(fullText: String, progress: Float): String {
        if (fullText.isEmpty()) return ""
        val clamped = progress.coerceIn(0f, 1f)
        if (clamped >= 0.995f) return fullText
        if (clamped <= 0f) return ""

        val targetIndex = (fullText.length * clamped).toInt().coerceIn(0, fullText.length)
        if (targetIndex >= fullText.length) return fullText
        if (targetIndex == 0) return ""

        // Advance to end of the current word if target falls mid-word.
        var end = targetIndex
        if (!fullText[end - 1].isWhitespace()) {
            while (end < fullText.length && !fullText[end].isWhitespace()) {
                end++
            }
        }
        return fullText.substring(0, end).trimEnd()
    }
}
