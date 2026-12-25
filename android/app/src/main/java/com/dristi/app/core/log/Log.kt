package com.dristi.app.core.log

import android.util.Log as AndroidLog

object Log {
    private val bearerRegex = Regex("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]+")
    private val apiKeyHeaderRegex = Regex("(?i)(api-subscription-key\\s*[:=]\\s*)[^\\s,;]+")
    private val skKeyRegex = Regex("\\b(sk[-_][A-Za-z0-9_-]{8,})\\b")

    @Volatile
    private var secretToRedact: String? = null

    fun setSecret(secret: String?) {
        secretToRedact = secret?.trim()?.takeIf { it.length >= 4 }
    }

    fun d(tag: String, message: String) {
        AndroidLog.d(tag, redact(message))
    }

    fun i(tag: String, message: String) {
        AndroidLog.i(tag, redact(message))
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        AndroidLog.w(tag, redact(message), throwable)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        AndroidLog.e(tag, redact(message), throwable)
    }

    internal fun redact(message: String): String {
        var sanitized = message
        val secret = secretToRedact
        if (!secret.isNullOrEmpty()) {
            sanitized = sanitized.replace(secret, "[REDACTED]")
        }
        sanitized = bearerRegex.replace(sanitized, "$1[REDACTED]")
        sanitized = apiKeyHeaderRegex.replace(sanitized, "$1[REDACTED]")
        sanitized = skKeyRegex.replace(sanitized, "[REDACTED]")
        return sanitized
    }
}
