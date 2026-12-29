package com.dristi.app.domain.vision

import com.dristi.app.data.vision.VisionModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class VisualSource {
    NONE,
    CAMERA,
    SCREEN,
    PHOTO,
}

data class CapturedVisualFrame(
    val source: VisualSource,
    val dataUrl: String,
    val model: VisionModel,
)

data class VisionMemoryEntry(
    val question: String,
    val answer: String,
    val mode: String,
    val model: String,
    val latencyMs: Long,
    val timestampMs: Long = System.currentTimeMillis(),
)

/**
 * Shared runtime state linking the live visual source (Camera / Screen / Photo) in Lively
 * with LLM vision tools (`see`, `read_text`) and the context-aware router (`TurnContext`).
 *
 * Pure Kotlin / JVM-safe so vision tools and routing tests run without Android runtime.
 */
class VisionContextHolder(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _source = MutableStateFlow(VisualSource.NONE)
    val source: StateFlow<VisualSource> = _source.asStateFlow()

    private val _model = MutableStateFlow(VisionModel.GEMMA4)
    val model: StateFlow<VisionModel> = _model.asStateFlow()

    @Volatile
    private var frameProvider: (suspend () -> CapturedVisualFrame?)? = null

    @Volatile
    var lastVisionEntry: VisionMemoryEntry? = null
        private set

    private val _liveSceneSummary = MutableStateFlow<String?>(null)
    val liveSceneSummary: StateFlow<String?> = _liveSceneSummary.asStateFlow()

    @Volatile
    private var liveSceneUpdatedAtMs: Long = 0L

    private val lock = Any()
    private val recentTurns = ArrayDeque<String>()

    fun updateSource(source: VisualSource) {
        val previous = _source.value
        _source.value = source
        if (source == VisualSource.NONE || source != previous) {
            _liveSceneSummary.value = null
            liveSceneUpdatedAtMs = 0L
        }
    }

    fun updateModel(model: VisionModel) {
        _model.value = model
    }

    fun updateLiveScene(summary: String?, nowMs: Long = clock()) {
        val cleaned = summary?.trim()?.take(MAX_SCENE_SUMMARY_CHARS)?.takeIf { it.isNotEmpty() }
        _liveSceneSummary.value = cleaned
        liveSceneUpdatedAtMs = if (cleaned != null) nowMs else 0L
    }

    /**
     * M5: Returns the passive scene summary only if it is still within [maxAgeMs];
     * otherwise clears the stale note and returns `null`.
     */
    fun freshLiveSceneSummary(
        nowMs: Long = clock(),
        maxAgeMs: Long = LIVE_SCENE_MAX_AGE_MS,
    ): String? {
        val current = _liveSceneSummary.value ?: return null
        val updatedAt = liveSceneUpdatedAtMs
        if (updatedAt <= 0L || (nowMs - updatedAt) > maxAgeMs) {
            _liveSceneSummary.value = null
            liveSceneUpdatedAtMs = 0L
            return null
        }
        return current
    }

    fun registerFrameProvider(provider: (suspend () -> CapturedVisualFrame?)?) {
        frameProvider = provider
    }

    suspend fun captureFrame(): CapturedVisualFrame? = frameProvider?.invoke()

    fun recordTurn(roleLabel: String, text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        synchronized(lock) {
            recentTurns.addLast("$roleLabel: ${cleaned.take(MAX_TURN_CHARS)}")
            while (recentTurns.size > MAX_RECENT_TURNS) {
                recentTurns.removeFirst()
            }
        }
    }

    fun setRecentTurns(turns: List<String>) {
        synchronized(lock) {
            recentTurns.clear()
            turns.takeLast(MAX_RECENT_TURNS).forEach { line ->
                val trimmed = line.trim()
                if (trimmed.isNotEmpty()) {
                    recentTurns.addLast(trimmed.take(MAX_TURN_CHARS))
                }
            }
        }
    }

    fun snapshotRecentTurns(): List<String> = synchronized(lock) { recentTurns.toList() }

    fun recordVisionAnswer(
        question: String,
        answer: String,
        mode: String,
        model: String,
        latencyMs: Long,
    ) {
        lastVisionEntry = VisionMemoryEntry(
            question = question.trim(),
            answer = answer.trim(),
            mode = mode.trim().ifEmpty { "ask" },
            model = model,
            latencyMs = latencyMs,
        )
    }

    fun clear() {
        _source.value = VisualSource.NONE
        _liveSceneSummary.value = null
        liveSceneUpdatedAtMs = 0L
        frameProvider = null
        lastVisionEntry = null
        synchronized(lock) { recentTurns.clear() }
    }

    companion object {
        const val LIVE_SCENE_MAX_AGE_MS = 15_000L
        private const val MAX_RECENT_TURNS = 6
        private const val MAX_TURN_CHARS = 240
        private const val MAX_SCENE_SUMMARY_CHARS = 180
    }
}
