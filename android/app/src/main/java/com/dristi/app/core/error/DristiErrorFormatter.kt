package com.dristi.app.core.error

import android.content.Context
import com.dristi.app.R
import com.dristi.app.domain.tools.SpecialAccess

fun DristiError.errorCode(): String = when (this) {
    DristiError.MissingKey -> "MissingKey"
    DristiError.InvalidKey -> "InvalidKey"
    is DristiError.RateLimited -> "RateLimited"
    is DristiError.BadRequest -> "BadRequest"
    is DristiError.NotFound -> "NotFound"
    is DristiError.ServerError -> "ServerError($status)"
    is DristiError.NetworkUnavailable -> "NetworkUnavailable"
    DristiError.Timeout -> "Timeout"
    is DristiError.MalformedResponse -> "MalformedResponse"
    DristiError.Cancelled -> "Cancelled"
    is DristiError.SocketDropped -> "SocketDropped"
    is DristiError.PermissionDenied -> "PermissionDenied"
    is DristiError.SpecialAccessMissing -> "SpecialAccessMissing(${access.name})"
    is DristiError.ToolFailed -> "ToolFailed($tool)"
    is DristiError.InvalidArguments -> "InvalidArguments($tool)"
}

fun DristiError.toUserMessage(context: Context): String = when (this) {
    DristiError.MissingKey -> context.getString(R.string.err_missing_key)
    DristiError.InvalidKey -> context.getString(R.string.err_invalid_key)
    is DristiError.RateLimited -> {
        if (retryAfterSeconds != null) {
            context.getString(R.string.err_rate_limited_seconds, retryAfterSeconds)
        } else {
            context.getString(R.string.err_rate_limited)
        }
    }
    is DristiError.BadRequest -> {
        if (!requestId.isNullOrBlank()) {
            context.getString(R.string.err_bad_request_id, requestId)
        } else {
            context.getString(R.string.err_bad_request)
        }
    }
    is DristiError.NotFound -> {
        if (!model.isNullOrBlank()) {
            context.getString(R.string.err_not_found, model)
        } else {
            context.getString(R.string.err_not_found_generic)
        }
    }
    is DristiError.ServerError -> {
        if (!requestId.isNullOrBlank()) {
            context.getString(R.string.err_server_id, status, requestId)
        } else {
            context.getString(R.string.err_server, status)
        }
    }
    is DristiError.NetworkUnavailable -> {
        if (!cause.isNullOrBlank()) {
            context.getString(R.string.err_network, cause)
        } else {
            context.getString(R.string.err_network_generic)
        }
    }
    DristiError.Timeout -> context.getString(R.string.err_timeout)
    is DristiError.MalformedResponse -> {
        if (!detail.isNullOrBlank()) {
            context.getString(R.string.err_malformed, detail)
        } else {
            context.getString(R.string.err_malformed_generic)
        }
    }
    DristiError.Cancelled -> context.getString(R.string.err_cancelled)
    is DristiError.SocketDropped -> {
        if (code != null) {
            context.getString(R.string.err_socket_dropped, code)
        } else {
            context.getString(R.string.err_socket_dropped_generic)
        }
    }
    is DristiError.PermissionDenied -> {
        context.getString(R.string.err_permission_denied, permission.substringAfterLast('.'))
    }
    is DristiError.SpecialAccessMissing -> {
        val label = when (access) {
            SpecialAccess.DND -> context.getString(R.string.tools_special_dnd)
            SpecialAccess.NOTIFICATION_LISTENER -> context.getString(R.string.tools_special_notifications)
            SpecialAccess.NONE -> access.name
        }
        context.getString(R.string.err_special_access, label)
    }
    is DristiError.ToolFailed -> context.getString(R.string.err_tool_failed, tool, reason)
    is DristiError.InvalidArguments -> context.getString(R.string.err_invalid_args, tool, detail)
}
