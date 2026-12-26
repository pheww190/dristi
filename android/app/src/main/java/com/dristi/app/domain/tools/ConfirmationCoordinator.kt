package com.dristi.app.domain.tools

import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

data class PendingConfirmation(
    val id: String,
    val title: String,
    val message: String,
    val confirmLabel: String = "Confirm",
)

/**
 * Coordinates interactive user confirmations for sensitive AI-initiated actions
 * (such as creating a scheduled task or offline task).
 *
 * When no interactive UI is attached (e.g., background `ScheduledTaskWorker`),
 * [requestConfirmation] returns `false` immediately so background agents cannot silently
 * persist unapproved schedules.
 */
class ConfirmationCoordinator {
    private val uiAttached = AtomicBoolean(false)
    private var activeDeferred: CompletableDeferred<Boolean>? = null

    private val _pending = MutableStateFlow<PendingConfirmation?>(null)
    val pending: StateFlow<PendingConfirmation?> = _pending.asStateFlow()

    fun setUiAttached(attached: Boolean) {
        uiAttached.set(attached)
        if (!attached) {
            resolveActive(false)
        }
    }

    suspend fun requestConfirmation(
        title: String,
        message: String,
        confirmLabel: String = "Save task",
        timeoutMs: Long = 60_000L,
    ): Boolean {
        if (!uiAttached.get()) return false
        val deferred = CompletableDeferred<Boolean>()
        val request = PendingConfirmation(
            id = UUID.randomUUID().toString(),
            title = title,
            message = message,
            confirmLabel = confirmLabel,
        )
        synchronized(this) {
            activeDeferred?.complete(false)
            activeDeferred = deferred
            _pending.value = request
        }
        return try {
            withTimeoutOrNull(timeoutMs) { deferred.await() } ?: false
        } finally {
            synchronized(this) {
                if (_pending.value?.id == request.id) {
                    _pending.value = null
                    activeDeferred = null
                }
            }
        }
    }

    fun respond(id: String, approved: Boolean) {
        synchronized(this) {
            if (_pending.value?.id == id) {
                activeDeferred?.complete(approved)
                activeDeferred = null
                _pending.value = null
            }
        }
    }

    private fun resolveActive(approved: Boolean) {
        synchronized(this) {
            activeDeferred?.complete(approved)
            activeDeferred = null
            _pending.value = null
        }
    }
}
