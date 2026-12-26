package com.dristi.app.domain.lively

/**
 * Dictation STT engine used by the Chat composer mic button (one-shot dictation).
 * Defaults to [ANDROID_ON_DEVICE]; [SARVAM] (Saaras v4 realtime) is opt-in only.
 */
enum class SttEngine {
    ANDROID_ON_DEVICE,
    GOOGLE,
    SARVAM,
}

enum class LivelyAiMode {
    AUDIO_ONLY,
    VISION_AND_AUDIO,
}

enum class LivelyDetectionMode {
    OBJECT,
    DOCUMENT,
}

enum class LivelyDetectionEngine {
    MEDIAPIPE,
    YOLO,
}

enum class LivelyCropMode {
    USER_DRIVEN,
    DOC_SCANNER,
}

/**
 * Extension point for future on-device MediaPipe / YOLO object and document detection.
 */
interface VisionFrameProcessor {
    val mode: LivelyDetectionMode
    val engine: LivelyDetectionEngine
    fun processFrame(nv21Bytes: ByteArray, width: Int, height: Int, rotationDegrees: Int): List<DetectedRegion>
}

data class DetectedRegion(
    val label: String,
    val confidence: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/**
 * Extension point for future ML Kit Document Scanner vs. user-driven crop flows.
 */
interface DocumentScannerController {
    val cropMode: LivelyCropMode
}
