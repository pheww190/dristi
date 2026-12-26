package com.dristi.app.domain.voice

import com.dristi.app.core.error.AppError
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
    val autoDetectLanguage: Boolean = true,
    val outputMode: VoiceOutputMode = VoiceOutputMode.NATIVE,
    val error: AppError? = null,
    val bargeInEnabled: Boolean = false,
    val activeTurnId: Long = 0L,
)
