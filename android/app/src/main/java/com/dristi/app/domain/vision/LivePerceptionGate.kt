package com.dristi.app.domain.vision

/**
 * K4: Pure JVM-testable gate for Lively's passive live perception loop.
 *
 * Ensures passive scene observations only trigger when:
 * - auto-look is enabled by the user,
 * - a live visual source (CAMERA or SCREEN) is active,
 * - the assistant is NOT currently speaking or processing a turn,
 * - at least [minIntervalMs] has elapsed since the previous passive look, and
 * - the frame changed meaningfully relative to the last observed frame signature.
 *
 * Observations are strictly silent context updates — they never interrupt or narrate unprompted.
 */
class LivePerceptionGate(
    private val minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS,
    private val changeThreshold: Float = DEFAULT_CHANGE_THRESHOLD,
) {
    private var lastSignature: IntArray? = null
    private var lastLookTimestampMs: Long = 0L

    fun shouldObserve(
        enabled: Boolean,
        source: VisualSource,
        isBusy: Boolean,
        nowMs: Long,
        currentSignature: IntArray,
    ): Boolean {
        if (!enabled || isBusy) return false
        if (source != VisualSource.CAMERA && source != VisualSource.SCREEN) return false
        if (currentSignature.isEmpty()) return false

        val previous = lastSignature
        if (previous == null) {
            // First frame for a newly opened visual source: allow immediately so context is warm.
            return true
        }
        if ((nowMs - lastLookTimestampMs) < minIntervalMs) {
            return false
        }
        val diff = normalizedDifference(previous, currentSignature)
        return diff >= changeThreshold
    }

    fun markObserved(signature: IntArray, nowMs: Long) {
        lastSignature = signature.copyOf()
        lastLookTimestampMs = nowMs
    }

    fun reset() {
        lastSignature = null
        lastLookTimestampMs = 0L
    }

    companion object {
        const val DEFAULT_MIN_INTERVAL_MS = 2_000L
        const val DEFAULT_CHANGE_THRESHOLD = 0.14f
        const val GRID_SIZE = 16

        /**
         * Computes mean absolute luminance difference normalized to `0f..1f`.
         * Returns `1f` when array sizes differ so layout/aspect switches count as meaningful.
         */
        fun normalizedDifference(previous: IntArray, current: IntArray): Float {
            if (previous.isEmpty() || current.isEmpty() || previous.size != current.size) {
                return 1f
            }
            var sumDiff = 0L
            for (i in previous.indices) {
                val delta = previous[i] - current[i]
                sumDiff += if (delta >= 0) delta else -delta
            }
            return (sumDiff.toFloat() / (previous.size.toFloat() * 255f)).coerceIn(0f, 1f)
        }

        const val PASSIVE_LOOK_PROMPT =
            "In one short phrase (max 15 words), name ONLY the main, highlighted, or centred object or headline visible now. " +
                "Ignore UI chrome, background clutter, and status bars."
    }
}
