package com.dristi.app.ui.components

import android.content.Context
import com.dristi.app.R
import java.text.DateFormat
import java.util.Date

fun formatRelativeTime(context: Context, timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    val diffMs = (nowMs - timestampMs).coerceAtLeast(0L)
    val minutes = diffMs / 60_000L
    val hours = diffMs / 3_600_000L
    val days = diffMs / 86_400_000L
    return when {
        minutes < 1 -> context.getString(R.string.chat_just_now)
        minutes < 60 -> context.getString(R.string.chat_minutes_ago, minutes.toInt())
        hours < 24 -> context.getString(R.string.chat_hours_ago, hours.toInt())
        days < 7 -> context.getString(R.string.chat_days_ago, days.toInt())
        else -> DateFormat.getDateInstance(DateFormat.SHORT).format(Date(timestampMs))
    }
}

fun formatMessageTime(timestampMs: Long): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(timestampMs))
