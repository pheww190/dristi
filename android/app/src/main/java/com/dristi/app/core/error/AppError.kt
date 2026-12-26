package com.dristi.app.core.error

import com.dristi.app.domain.tools.SpecialAccess

sealed interface AppError {
    data object MissingKey : AppError
    data object InvalidKey : AppError
    data object InsufficientCredits : AppError

    data class RateLimited(val retryAfterSeconds: Int?) : AppError
    data class BadRequest(val requestId: String?) : AppError
    data class NotFound(val model: String?) : AppError
    data class ServerError(val status: Int, val requestId: String?) : AppError
    data class NetworkUnavailable(val cause: String?) : AppError
    data object Timeout : AppError
    data class MalformedResponse(val detail: String?) : AppError
    data object Cancelled : AppError
    data class SocketDropped(val code: Int?) : AppError

    data class PermissionDenied(val permission: String) : AppError
    data class SpecialAccessMissing(val access: SpecialAccess) : AppError
    data class ToolFailed(val tool: String, val reason: String) : AppError
    data class InvalidArguments(val tool: String, val detail: String) : AppError

    data class AudioRecordError(val reason: String?) : AppError
    data class AudioPlaybackError(val reason: String?) : AppError
    data class VoiceServiceError(
        val service: String,
        val message: String,
        val code: Int? = null,
    ) : AppError
}
