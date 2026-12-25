package com.dristi.app.core.error

import com.dristi.app.domain.tools.SpecialAccess

sealed interface DristiError {
    data object MissingKey : DristiError
    data object InvalidKey : DristiError

    data class RateLimited(val retryAfterSeconds: Int?) : DristiError
    data class BadRequest(val requestId: String?) : DristiError
    data class NotFound(val model: String?) : DristiError
    data class ServerError(val status: Int, val requestId: String?) : DristiError
    data class NetworkUnavailable(val cause: String?) : DristiError
    data object Timeout : DristiError
    data class MalformedResponse(val detail: String?) : DristiError
    data object Cancelled : DristiError
    data class SocketDropped(val code: Int?) : DristiError

    data class PermissionDenied(val permission: String) : DristiError
    data class SpecialAccessMissing(val access: SpecialAccess) : DristiError
    data class ToolFailed(val tool: String, val reason: String) : DristiError
    data class InvalidArguments(val tool: String, val detail: String) : DristiError
}
