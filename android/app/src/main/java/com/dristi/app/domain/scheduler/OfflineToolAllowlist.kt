package com.dristi.app.domain.scheduler

/**
 * Explicit allowlist of device tools that require no network and no LLM call,
 * safe to schedule as offline tasks.
 */
object OfflineToolAllowlist {
    val allowedToolNames: Set<String> = setOf(
        // Clock & reminders
        "get_device_time",
        "set_alarm",
        "set_timer",
        "get_next_alarm",
        "create_reminder",
        "list_reminders",
        "snooze_reminder",
        "complete_reminder",
        "delete_reminder",
        // Notes
        "create_note",
        "list_notes",
        "get_note",
        "update_note",
        "delete_note",
        "set_note_reminder",
        "clear_note_reminder",
        // System & device status
        "set_dnd",
        "set_volume",
        "set_flashlight",
        "set_ringer_mode",
        "set_brightness",
        "set_screen_timeout",
        "set_auto_rotate",
        "open_settings",
        "open_settings_panel",
        "get_device_status",
        // Notifications
        "send_notification",
        "list_notifications",
        "dismiss_notification",
        // Contacts & comms
        "search_contacts",
        "read_call_log",
        "read_sms",
        "send_sms",
        // Calendar
        "list_events",
        "search_events",
        "create_event",
        "update_event",
        "delete_event",
    )

    fun isAllowed(toolName: String): Boolean = toolName.trim() in allowedToolNames
}
