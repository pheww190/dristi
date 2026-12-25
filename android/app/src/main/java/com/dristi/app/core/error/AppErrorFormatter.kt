package com.dristi.app.core.error

import android.content.Context
import com.dristi.app.R
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.ToolPermissions

fun AppError.errorCode(): String = when (this) {
    AppError.MissingKey -> "MissingKey"
    AppError.InvalidKey -> "InvalidKey"
    is AppError.RateLimited -> "RateLimited"
    is AppError.BadRequest -> "BadRequest"
    is AppError.NotFound -> "NotFound"
    is AppError.ServerError -> "ServerError($status)"
    is AppError.NetworkUnavailable -> "NetworkUnavailable"
    AppError.Timeout -> "Timeout"
    is AppError.MalformedResponse -> "MalformedResponse"
    AppError.Cancelled -> "Cancelled"
    is AppError.SocketDropped -> "SocketDropped"
    is AppError.PermissionDenied -> "PermissionDenied($permission)"
    is AppError.SpecialAccessMissing -> "SpecialAccessMissing(${access.name})"
    is AppError.ToolFailed -> "ToolFailed($tool)"
    is AppError.InvalidArguments -> "InvalidArguments($tool)"
}

fun AppError.toUserMessage(context: Context): String = when (this) {
    AppError.MissingKey -> context.getString(R.string.err_missing_key)
    AppError.InvalidKey -> context.getString(R.string.err_invalid_key)
    is AppError.RateLimited -> {
        if (retryAfterSeconds != null) {
            context.getString(R.string.err_rate_limited_seconds, retryAfterSeconds)
        } else {
            context.getString(R.string.err_rate_limited)
        }
    }
    is AppError.BadRequest -> {
        if (!requestId.isNullOrBlank()) {
            context.getString(R.string.err_bad_request_id, requestId)
        } else {
            context.getString(R.string.err_bad_request)
        }
    }
    is AppError.NotFound -> {
        if (!model.isNullOrBlank()) {
            context.getString(R.string.err_not_found, model)
        } else {
            context.getString(R.string.err_not_found_generic)
        }
    }
    is AppError.ServerError -> {
        if (!requestId.isNullOrBlank()) {
            context.getString(R.string.err_server_id, status, requestId)
        } else {
            context.getString(R.string.err_server, status)
        }
    }
    is AppError.NetworkUnavailable -> {
        if (!cause.isNullOrBlank()) {
            context.getString(R.string.err_network, cause)
        } else {
            context.getString(R.string.err_network_generic)
        }
    }
    AppError.Timeout -> context.getString(R.string.err_timeout)
    is AppError.MalformedResponse -> {
        if (!detail.isNullOrBlank()) {
            context.getString(R.string.err_malformed, detail)
        } else {
            context.getString(R.string.err_malformed_generic)
        }
    }
    AppError.Cancelled -> context.getString(R.string.err_cancelled)
    is AppError.SocketDropped -> {
        if (code != null) {
            context.getString(R.string.err_socket_dropped, code)
        } else {
            context.getString(R.string.err_socket_dropped_generic)
        }
    }
    is AppError.PermissionDenied -> {
        val toolPerm = ToolPermissions.find(permission)
        if (toolPerm != null) {
            context.getString(R.string.err_tool_permission_disabled, context.getString(toolPerm.titleRes))
        } else {
            context.getString(R.string.err_permission_denied, permission.substringAfterLast('.'))
        }
    }
    is AppError.SpecialAccessMissing -> {
        val label = when (access) {
            SpecialAccess.DND -> context.getString(R.string.special_dnd)
            SpecialAccess.NOTIFICATION_LISTENER -> context.getString(R.string.special_notifications)
            SpecialAccess.NONE -> access.name
        }
        context.getString(R.string.err_special_access, label)
    }
    is AppError.ToolFailed -> context.getString(R.string.err_tool_failed, tool, reason)
    is AppError.InvalidArguments -> context.getString(R.string.err_invalid_args, tool, detail)
}
