package com.dristi.app.domain.voice

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared playback coordinator for the `speak` tool so Chat Stop, Chat Stop-speaking,
 * and Lively Stop can immediately halt multi-chunk TTS synthesis and active audio playback.
 */
class SpeakPlaybackController(
    private val onStopAudio: () -> Unit = {},
) {
    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    val stopRequested: AtomicBoolean = AtomicBoolean(false)

    private var activeJob: Job? = null

    fun begin(job: Job? = null) {
        val previous: Job?
        synchronized(this) {
            previous = activeJob
            activeJob = job
            stopRequested.set(false)
            _isSpeaking.value = true
        }
        previous?.cancel()
    }

    fun attachJob(job: Job) {
        synchronized(this) {
            if (!stopRequested.get()) {
                activeJob = job
            } else {
                job.cancel()
            }
        }
    }

    fun finish(job: Job? = null) {
        synchronized(this) {
            if (job == null || activeJob === job) {
                activeJob = null
                _isSpeaking.value = false
            }
        }
    }

    fun stop() {
        val toCancel: Job?
        synchronized(this) {
            stopRequested.set(true)
            toCancel = activeJob
            activeJob = null
            _isSpeaking.value = false
        }
        toCancel?.cancel()
        onStopAudio()
    }
}
