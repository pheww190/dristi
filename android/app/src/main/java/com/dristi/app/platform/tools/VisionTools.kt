package com.dristi.app.platform.tools

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.data.vision.SarvamVisionClient
import com.dristi.app.data.vision.VisionModel
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import com.dristi.app.domain.vision.VisionContextHolder
import com.dristi.app.domain.vision.VisualSource
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Vision tool allowing the LLM to inspect the active camera, screen share, or selected photo
 * frame on demand so every visual turn stays inside the normal LLM + tool-trace pipeline.
 */
class SeeTool(
    private val visionClient: SarvamVisionClient,
    private val visionContext: VisionContextHolder,
    private val apiKeyProvider: suspend () -> String,
    private val modelOverrideProvider: ((mode: String) -> VisionModel?)? = null,
) : Tool {
    override val name: String = "see"
    override val description: String =
        "Call whenever the user asks about the view — no confirmation needed. Captures a fresh frame from the " +
            "active camera feed, live screen share, or selected photo to answer what is visible NOW. Use mode='read' " +
            "when you need verbatim text (for example before calling translate_text). Never describe the whole screen unless the user asks."
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "question" to JsonSchema.stringProp("The specific question to answer about the visible view"),
            "mode" to JsonSchema.enumStringProp(
                description = "Use 'ask' for targeted visual Q&A or 'read' to transcribe visible text verbatim",
                values = listOf(SarvamVisionClient.MODE_ASK, SarvamVisionClient.MODE_READ),
            ),
        ),
        required = listOf("question"),
    )
    override val permissionId: String = ToolPermissions.VISION_SEE
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = false

    override suspend fun execute(args: JsonObject): ToolResult {
        val question = args["question"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (question.isEmpty()) {
            return ToolResult.Failure(AppError.BadRequest("question is required"))
        }
        val mode = args["mode"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase()
            ?.takeIf { it == SarvamVisionClient.MODE_READ || it == SarvamVisionClient.MODE_ASK }
            ?: SarvamVisionClient.MODE_ASK

        return executeVisionQuery(
            visionClient = visionClient,
            visionContext = visionContext,
            apiKeyProvider = apiKeyProvider,
            question = question,
            mode = mode,
            modelOverride = modelOverrideProvider?.invoke(mode),
        )
    }
}

/**
 * Focused OCR/text-reading tool backed by the same vision pipeline in `mode='read'`.
 * Returns visible text verbatim so the LLM can read it aloud or pass it to `translate_text`.
 */
class ReadTextTool(
    private val visionClient: SarvamVisionClient,
    private val visionContext: VisionContextHolder,
    private val apiKeyProvider: suspend () -> String,
    private val modelOverrideProvider: ((mode: String) -> VisionModel?)? = null,
) : Tool {
    override val name: String = "read_text"
    override val description: String =
        "Read and return only the relevant visible text verbatim from the active camera, screen share, or photo " +
            "without describing layout, UI chrome, or background. Pass `hint` whenever asking about a specific " +
            "part of the view. Call this before translate_text when the user says 'translate this' or 'what does this say?'."
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "hint" to JsonSchema.stringProp("Optional hint about which part of the view contains the text"),
        ),
    )
    override val permissionId: String = ToolPermissions.VISION_SEE
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = false

    override suspend fun execute(args: JsonObject): ToolResult {
        val hint = args["hint"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val question = if (hint.isNotEmpty()) {
            "Read ONLY the main/highlighted visible text related to: $hint. Omit unrelated UI banners, ratings, status bars, and nav bars."
        } else {
            "Read ONLY the main, highlighted, or centred clearly visible text verbatim. Omit unrelated app navigation, status bars, star ratings, ads, and download badges."
        }
        return executeVisionQuery(
            visionClient = visionClient,
            visionContext = visionContext,
            apiKeyProvider = apiKeyProvider,
            question = question,
            mode = SarvamVisionClient.MODE_READ,
            modelOverride = modelOverrideProvider?.invoke(SarvamVisionClient.MODE_READ),
        )
    }
}

/**
 * K3: Trims overly verbose OCR dumps so the voice LLM focuses on the main/highlighted content
 * instead of reading an entire cluttered screen aloud.
 */
internal fun trimReadTextOutput(raw: String, maxChars: Int = READ_TEXT_MAX_CHARS): String {
    val normalized = raw
        .lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
    if (normalized.length <= maxChars) return normalized
    val cut = normalized.take(maxChars)
    val boundary = maxOf(
        cut.lastIndexOf('\n'),
        cut.lastIndexOf('.'),
        cut.lastIndexOf('।'),
        cut.lastIndexOf(' '),
    )
    val trimmed = if (boundary > maxChars / 2) cut.substring(0, boundary).trimEnd() else cut.trimEnd()
    return "$trimmed…"
}

private const val READ_TEXT_MAX_CHARS = 600

private suspend fun executeVisionQuery(
    visionClient: SarvamVisionClient,
    visionContext: VisionContextHolder,
    apiKeyProvider: suspend () -> String,
    question: String,
    mode: String,
    modelOverride: VisionModel?,
): ToolResult {
    val activeSource = visionContext.source.value
    if (activeSource == VisualSource.NONE) {
        return ToolResult.Failure(
            AppError.BadRequest("No visual source is active."),
        )
    }

    val frame = visionContext.captureFrame()
        ?: return ToolResult.Failure(
            AppError.BadRequest(
                when (activeSource) {
                    VisualSource.CAMERA -> "Camera is still starting — try again in a moment."
                    VisualSource.SCREEN -> "Screen frame is still loading — try again in a moment."
                    VisualSource.PHOTO -> "No photo is currently loaded."
                    VisualSource.NONE -> "No visual source is active."
                },
            ),
        )

    val apiKey = apiKeyProvider().trim()
    if (apiKey.isEmpty()) return ToolResult.Failure(AppError.MissingKey)

    val chosenModel = modelOverride ?: frame.model
    val recentTurns = visionContext.snapshotRecentTurns()

    // P2: Never inject the previous vision answer into the vision prompt so every call
    // inspects the CURRENT frame freshly instead of repeating an older snapshot.
    return when (
        val result = visionClient.analyzeFrame(
            apiKey = apiKey,
            imageDataUrl = frame.dataUrl,
            prompt = question,
            model = chosenModel,
            recentContext = recentTurns,
            lastVisionAnswer = null,
            mode = mode,
        )
    ) {
        is AppResult.Success -> {
            val cleanedAnswer = if (mode == SarvamVisionClient.MODE_READ) {
                trimReadTextOutput(result.value.answer)
            } else {
                result.value.answer
            }
            visionContext.recordVisionAnswer(
                question = question,
                answer = cleanedAnswer,
                mode = mode,
                model = result.value.model,
                latencyMs = result.value.latencyMs,
            )
            ToolResult.Success(cleanedAnswer)
        }
        is AppResult.Failure -> ToolResult.Failure(result.error)
    }
}
