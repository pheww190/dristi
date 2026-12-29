package com.dristi.app.data.chat

import java.io.File
import java.util.Base64

enum class AttachmentRouteMode(val label: String) {
    /** Automatically pick Vision (for vision models on images), local UTF-8 read (for text/md), or Doc AI (for PDFs/docs). */
    AUTO("Auto"),

    /** Prefer sending images directly to a vision-capable chat model without Document AI upload. */
    DIRECT_VISION("Vision"),

    /** Explicitly route the file through Sarvam Document AI (OCR / layout / tables / markdown). */
    DOCUMENT_AI("Doc AI"),
}

enum class AttachmentRouteDecision {
    /** Send the image bytes directly as `image_url` to the active vision-capable chat model. */
    SEND_DIRECT_VISION,

    /** Read local `.md` / `.txt` / `.log` content directly as UTF-8 text. */
    READ_LOCAL_TEXT,

    /** Upload and parse through Sarvam Document AI. */
    PARSE_WITH_DOCUMENT_AI,

    /** Image attached while active model lacks vision and user hasn't explicitly chosen Document AI yet. */
    NEEDS_VISION_OR_DOC_AI,
}

object AttachmentRouter {
    private val explicitDocAiPatterns = listOf(
        Regex("\\b(use|via|with|through|run)\\s+(sarvam\\s+)?(doc(ument)?\\s*ai|ocr)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(doc(ument)?\\s*ai)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bextract\\s+(tables?|fields?|layout)\\b", RegexOption.IGNORE_CASE),
    )

    fun isImage(title: String, mimeType: String): Boolean {
        val lowerTitle = title.lowercase()
        val lowerMime = mimeType.lowercase()
        return lowerMime.startsWith("image/") ||
            lowerTitle.endsWith(".jpg") ||
            lowerTitle.endsWith(".jpeg") ||
            lowerTitle.endsWith(".png") ||
            lowerTitle.endsWith(".webp") ||
            lowerTitle.endsWith(".gif")
    }

    fun isLocalText(title: String, mimeType: String): Boolean {
        val lowerTitle = title.lowercase()
        val lowerMime = mimeType.lowercase()
        return lowerMime.contains("markdown") ||
            lowerMime == "text/plain" ||
            lowerTitle.endsWith(".md") ||
            lowerTitle.endsWith(".markdown") ||
            lowerTitle.endsWith(".txt") ||
            lowerTitle.endsWith(".log")
    }

    fun userExplicitlyAskedForDocumentAi(promptText: String): Boolean {
        val trimmed = promptText.trim()
        if (trimmed.isEmpty()) return false
        return explicitDocAiPatterns.any { it.containsMatchIn(trimmed) }
    }

    fun resolve(
        title: String,
        mimeType: String,
        modelSupportsVision: Boolean,
        routeMode: AttachmentRouteMode = AttachmentRouteMode.AUTO,
        alreadyParsedWithDocAi: Boolean = false,
        promptText: String = "",
    ): AttachmentRouteDecision {
        val explicitByPrompt = userExplicitlyAskedForDocumentAi(promptText)
        val forceDocAi = routeMode == AttachmentRouteMode.DOCUMENT_AI || explicitByPrompt

        if (isLocalText(title, mimeType)) {
            return if (forceDocAi && !alreadyParsedWithDocAi) {
                AttachmentRouteDecision.PARSE_WITH_DOCUMENT_AI
            } else {
                AttachmentRouteDecision.READ_LOCAL_TEXT
            }
        }

        if (isImage(title, mimeType)) {
            return when {
                forceDocAi -> AttachmentRouteDecision.PARSE_WITH_DOCUMENT_AI
                modelSupportsVision -> AttachmentRouteDecision.SEND_DIRECT_VISION
                else -> AttachmentRouteDecision.NEEDS_VISION_OR_DOC_AI
            }
        }

        // PDFs, DOCX, TIFF, and other binary documents always require Sarvam Document AI.
        return AttachmentRouteDecision.PARSE_WITH_DOCUMENT_AI
    }

    /** Encodes a local image file into a `data:<mime>;base64,...` URI for multimodal chat completions. */
    fun encodeImageFileToDataUrl(file: File, mimeType: String): String? {
        if (!file.exists() || !file.isFile || file.length() <= 0L) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val safeMime = when {
            mimeType.lowercase().startsWith("image/") -> mimeType.lowercase()
            file.extension.equals("png", ignoreCase = true) -> "image/png"
            file.extension.equals("webp", ignoreCase = true) -> "image/webp"
            else -> "image/jpeg"
        }
        val b64 = Base64.getEncoder().encodeToString(bytes)
        return "data:$safeMime;base64,$b64"
    }
}
