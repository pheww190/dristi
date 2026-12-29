package com.dristi.app.domain.voice

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Shared queued playback coordinator for the `speak` tool so multiple speak calls in a single
 * turn play sequentially in FIFO order, while Chat Stop, Chat Stop-speaking, and Lively Stop
 * immediately clear the queue and halt active TTS synthesis/playback.
 */
class SpeakPlaybackController(
    private val onStopAudio: () -> Unit = {},
    private val onStartAudio: () -> Unit = {},
) {
    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    val stopRequested: AtomicBoolean = AtomicBoolean(false)

    private val queue = ArrayDeque<suspend () -> Unit>()
    private var activeJob: Job? = null
    private var workerJob: Job? = null

    /**
     * Enqueues a playback task to run sequentially after any already-playing or queued items.
     * Returns `true` if the item was queued behind active work, or `false` if playback started now.
     */
    fun enqueue(scope: CoroutineScope, task: suspend () -> Unit): Boolean {
        val wasAlreadyActive: Boolean
        var spawnedJob: Job? = null
        synchronized(this) {
            wasAlreadyActive = workerJob?.isActive == true || activeJob?.isActive == true || queue.isNotEmpty()
            queue.addLast(task)
            stopRequested.set(false)
            _isSpeaking.value = true
            if (workerJob?.isActive != true) {
                onStartAudio()
                val job = scope.launch {
                    drainQueue()
                }
                workerJob = job
                spawnedJob = job
            }
        }
        spawnedJob?.invokeOnCompletion {
            synchronized(this) {
                if (workerJob === spawnedJob) {
                    workerJob = null
                    if (queue.isEmpty() && activeJob?.isActive != true) {
                        _isSpeaking.value = false
                    }
                }
            }
        }
        return wasAlreadyActive
    }

    private suspend fun drainQueue() {
        val currentJob = currentCoroutineContext()[Job]
        try {
            while (currentCoroutineContext().isActive && !stopRequested.get()) {
                val next = synchronized(this) {
                    if (stopRequested.get()) {
                        queue.clear()
                        null
                    } else if (queue.isNotEmpty()) {
                        queue.removeFirst()
                    } else {
                        null
                    }
                } ?: break

                try {
                    next()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Continue draining subsequent queued utterances if one fails.
                }
            }
        } finally {
            synchronized(this) {
                if (currentJob == null || workerJob === currentJob) {
                    if (stopRequested.get() || queue.isEmpty()) {
                        workerJob = null
                        if (activeJob?.isActive != true) {
                            _isSpeaking.value = false
                        }
                    }
                }
            }
        }
    }

    fun pendingCount(): Int = synchronized(this) { queue.size }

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
                if (workerJob?.isActive != true && queue.isEmpty()) {
                    _isSpeaking.value = false
                }
            }
        }
    }

    fun stop() {
        val cancelActive: Job?
        val cancelWorker: Job?
        synchronized(this) {
            stopRequested.set(true)
            queue.clear()
            cancelActive = activeJob
            cancelWorker = workerJob
            activeJob = null
            workerJob = null
            _isSpeaking.value = false
        }
        cancelActive?.cancel()
        cancelWorker?.cancel()
        onStopAudio()
    }
}
