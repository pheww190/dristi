package com.dristi.app.domain.scheduler

/**
 * Explicit allowlist of device tools that require no network and no LLM call,
 * safe to schedule as offline tasks.
 */
object OfflineToolAllowlist {
    val allowedToolNames: Set<String> = setOf(
        "set_alarm",
        "set_timer",
        "set_dnd",
        "set_volume",
        "open_settings",
        "send_notification",
        "list_notifications",
        "dismiss_notification",
        "search_contacts",
        "read_call_log",
        "read_sms",
        "send_sms",
    )

    fun isAllowed(toolName: String): Boolean = toolName.trim() in allowedToolNames
}
