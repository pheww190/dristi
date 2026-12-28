package com.dristi.app.domain.tools

import android.Manifest
import com.dristi.app.R

enum class PermissionCategory(val labelRes: Int) {
    NOTIFICATIONS(R.string.perm_category_notifications),
    CLOCK(R.string.perm_category_clock),
    NOTES(R.string.perm_category_notes),
    CALENDAR(R.string.perm_category_calendar),
    SYSTEM(R.string.perm_category_system),
    CONTACTS(R.string.perm_category_contacts),
    VOICE(R.string.perm_category_voice),
    SERVICES(R.string.perm_category_services),
}

data class ToolPermission(
    val id: String,
    val category: PermissionCategory,
    val titleRes: Int,
    val descriptionRes: Int,
    val androidPermission: String? = null,
    val specialAccess: SpecialAccess = SpecialAccess.NONE,
    val defaultOn: Boolean = false,
)

data class AndroidPermissionSpec(
    val category: PermissionCategory,
    val titleRes: Int,
    val descriptionRes: Int,
    val permission: String? = null,
    val specialAccess: SpecialAccess = SpecialAccess.NONE,
    val requiresRuntimePrompt: Boolean = false,
)

object ToolPermissions {
    /** Sentinel for always-available, ungated tools that are never listed in Permissions UI. */
    const val NONE = "none"

    const val NOTIFICATIONS_SEND = "notifications.send"
    const val NOTIFICATIONS_READ = "notifications.read"

    const val CLOCK_ALARMS = "clock.alarms"
    const val CLOCK_TIMERS = "clock.timers"
    const val CLOCK_REMINDERS = "clock.reminders"

    const val NOTES_MANAGE = "notes.manage"

    const val CALENDAR_READ = "calendar.read"
    const val CALENDAR_WRITE = "calendar.write"

    const val SYSTEM_DND = "system.dnd"
    const val SYSTEM_VOLUME = "system.volume"
    const val SYSTEM_SETTINGS = "system.settings"
    const val SYSTEM_FLASHLIGHT = "system.flashlight"
    const val SYSTEM_RINGER = "system.ringer"
    const val SYSTEM_DISPLAY = "system.display"
    const val SYSTEM_STATUS = "system.status"

    const val CONTACTS_READ = "contacts.read"
    const val CALL_LOG_READ = "call_log.read"
    const val SMS_READ = "sms.read"
    const val SMS_SEND = "sms.send"

    const val SCHEDULER_MANAGE = "scheduler.manage"
    const val SCHEDULER_OFFLINE = "scheduler.offline"

    const val DOCUMENTS_READ = "documents.read"

    const val VOICE_CONTROL = "voice.control"
    const val VOICE_SPEAK = "voice.speak"
    const val VOICE_TRANSCRIBE = "voice.transcribe"
    const val VISION_SEE = "vision.see"

    // Phase F: Online Sarvam Services (all opt-in / default OFF)
    const val TRANSLATE_TEXT = "translate.text"
    const val CONTENT_DUB = "content.dub"
    const val VOICE_AGENTS_CALL = "voice_agents.call"
    const val WORK_RESEARCH = "work.research"

    /** Permissions enabled by one-time Phase C defaults migration for already-seeded stores. */
    val phaseCDefaultOnIds: Set<String> = setOf(
        SYSTEM_DND,
        CALL_LOG_READ,
        SMS_READ,
    )

    val all: List<ToolPermission> = listOf(
        // Notifications
        ToolPermission(
            id = NOTIFICATIONS_SEND,
            category = PermissionCategory.NOTIFICATIONS,
            titleRes = R.string.perm_tool_notif_send_title,
            descriptionRes = R.string.perm_tool_notif_send_desc,
            androidPermission = Manifest.permission.POST_NOTIFICATIONS,
            defaultOn = false,
        ),
        ToolPermission(
            id = NOTIFICATIONS_READ,
            category = PermissionCategory.NOTIFICATIONS,
            titleRes = R.string.perm_tool_notif_read_title,
            descriptionRes = R.string.perm_tool_notif_read_desc,
            specialAccess = SpecialAccess.NOTIFICATION_LISTENER,
            defaultOn = false,
        ),
        // Clock
        ToolPermission(
            id = CLOCK_ALARMS,
            category = PermissionCategory.CLOCK,
            titleRes = R.string.perm_tool_clock_alarms_title,
            descriptionRes = R.string.perm_tool_clock_alarms_desc,
            androidPermission = "com.android.alarm.permission.SET_ALARM",
            defaultOn = true,
        ),
        ToolPermission(
            id = CLOCK_TIMERS,
            category = PermissionCategory.CLOCK,
            titleRes = R.string.perm_tool_clock_timers_title,
            descriptionRes = R.string.perm_tool_clock_timers_desc,
            androidPermission = "com.android.alarm.permission.SET_ALARM",
            defaultOn = true,
        ),
        ToolPermission(
            id = CLOCK_REMINDERS,
            category = PermissionCategory.CLOCK,
            titleRes = R.string.perm_tool_clock_reminders_title,
            descriptionRes = R.string.perm_tool_clock_reminders_desc,
            androidPermission = Manifest.permission.POST_NOTIFICATIONS,
            defaultOn = false,
        ),
        // Notes
        ToolPermission(
            id = NOTES_MANAGE,
            category = PermissionCategory.NOTES,
            titleRes = R.string.perm_tool_notes_manage_title,
            descriptionRes = R.string.perm_tool_notes_manage_desc,
            defaultOn = false,
        ),
        // Calendar
        ToolPermission(
            id = CALENDAR_READ,
            category = PermissionCategory.CALENDAR,
            titleRes = R.string.perm_tool_calendar_read_title,
            descriptionRes = R.string.perm_tool_calendar_read_desc,
            androidPermission = Manifest.permission.READ_CALENDAR,
            defaultOn = false,
        ),
        ToolPermission(
            id = CALENDAR_WRITE,
            category = PermissionCategory.CALENDAR,
            titleRes = R.string.perm_tool_calendar_write_title,
            descriptionRes = R.string.perm_tool_calendar_write_desc,
            androidPermission = Manifest.permission.WRITE_CALENDAR,
            defaultOn = false,
        ),
        // System
        ToolPermission(
            id = SYSTEM_DND,
            category = PermissionCategory.SYSTEM,
            titleRes = R.string.perm_tool_system_dnd_title,
            descriptionRes = R.string.perm_tool_system_dnd_desc,
            specialAccess = SpecialAccess.DND,
            defaultOn = true,
        ),
        ToolPermission(
            id = SYSTEM_VOLUME,
            category = PermissionCategory.SYSTEM,
            titleRes = R.string.perm_tool_system_volume_title,
            descriptionRes = R.string.perm_tool_system_volume_desc,
            defaultOn = false,
        ),
        ToolPermission(
            id = SYSTEM_SETTINGS,
            category = PermissionCategory.SYSTEM,
            titleRes = R.string.perm_tool_system_settings_title,
            descriptionRes = R.string.perm_tool_system_settings_desc,
            defaultOn = false,
        ),
        ToolPermission(
            id = SYSTEM_FLASHLIGHT,
            category = PermissionCategory.SYSTEM,
            titleRes = R.string.perm_tool_system_flashlight_title,
            descriptionRes = R.string.perm_tool_system_flashlight_desc,
            defaultOn = false,
        ),
        ToolPermission(
            id = SYSTEM_RINGER,
            category = PermissionCategory.SYSTEM,
            titleRes = R.string.perm_tool_system_ringer_title,
            descriptionRes = R.string.perm_tool_system_ringer_desc,
            specialAccess = SpecialAccess.DND,
            defaultOn = false,
        ),
        ToolPermission(
            id = SYSTEM_DISPLAY,
            category = PermissionCategory.SYSTEM,
            titleRes = R.string.perm_tool_system_display_title,
            descriptionRes = R.string.perm_tool_system_display_desc,
            specialAccess = SpecialAccess.WRITE_SETTINGS,
            defaultOn = false,
        ),
        ToolPermission(
            id = SYSTEM_STATUS,
            category = PermissionCategory.SYSTEM,
            titleRes = R.string.perm_tool_system_status_title,
            descriptionRes = R.string.perm_tool_system_status_desc,
            defaultOn = false,
        ),
        // Contacts & Communication
        ToolPermission(
            id = CONTACTS_READ,
            category = PermissionCategory.CONTACTS,
            titleRes = R.string.perm_tool_contacts_read_title,
            descriptionRes = R.string.perm_tool_contacts_read_desc,
            androidPermission = Manifest.permission.READ_CONTACTS,
            defaultOn = false,
        ),
        ToolPermission(
            id = CALL_LOG_READ,
            category = PermissionCategory.CONTACTS,
            titleRes = R.string.perm_tool_call_log_read_title,
            descriptionRes = R.string.perm_tool_call_log_read_desc,
            androidPermission = Manifest.permission.READ_CALL_LOG,
            defaultOn = true,
        ),
        ToolPermission(
            id = SMS_READ,
            category = PermissionCategory.CONTACTS,
            titleRes = R.string.perm_tool_sms_read_title,
            descriptionRes = R.string.perm_tool_sms_read_desc,
            androidPermission = Manifest.permission.READ_SMS,
            defaultOn = true,
        ),
        ToolPermission(
            id = SMS_SEND,
            category = PermissionCategory.CONTACTS,
            titleRes = R.string.perm_tool_sms_send_title,
            descriptionRes = R.string.perm_tool_sms_send_desc,
            androidPermission = Manifest.permission.SEND_SMS,
            defaultOn = false,
        ),
        // Automation & Documents
        ToolPermission(
            id = SCHEDULER_MANAGE,
            category = PermissionCategory.SYSTEM,
            titleRes = R.string.perm_tool_scheduler_manage_title,
            descriptionRes = R.string.perm_tool_scheduler_manage_desc,
            defaultOn = false,
        ),
        ToolPermission(
            id = SCHEDULER_OFFLINE,
            category = PermissionCategory.SYSTEM,
            titleRes = R.string.perm_tool_scheduler_offline_title,
            descriptionRes = R.string.perm_tool_scheduler_offline_desc,
            defaultOn = false,
        ),
        ToolPermission(
            id = DOCUMENTS_READ,
            category = PermissionCategory.SYSTEM,
            titleRes = R.string.perm_tool_documents_read_title,
            descriptionRes = R.string.perm_tool_documents_read_desc,
            defaultOn = false,
        ),
        // Voice & Vision
        ToolPermission(
            id = VOICE_CONTROL,
            category = PermissionCategory.VOICE,
            titleRes = R.string.perm_tool_voice_control_title,
            descriptionRes = R.string.perm_tool_voice_control_desc,
            defaultOn = false,
        ),
        ToolPermission(
            id = VOICE_SPEAK,
            category = PermissionCategory.VOICE,
            titleRes = R.string.perm_tool_voice_speak_title,
            descriptionRes = R.string.perm_tool_voice_speak_desc,
            defaultOn = false,
        ),
        ToolPermission(
            id = VOICE_TRANSCRIBE,
            category = PermissionCategory.VOICE,
            titleRes = R.string.perm_tool_voice_transcribe_title,
            descriptionRes = R.string.perm_tool_voice_transcribe_desc,
            defaultOn = false,
        ),
        ToolPermission(
            id = VISION_SEE,
            category = PermissionCategory.VOICE,
            titleRes = R.string.perm_tool_vision_see_title,
            descriptionRes = R.string.perm_tool_vision_see_desc,
            defaultOn = false,
        ),
        // Phase F: Services (online-only, all default OFF)
        ToolPermission(
            id = TRANSLATE_TEXT,
            category = PermissionCategory.SERVICES,
            titleRes = R.string.perm_tool_translate_text_title,
            descriptionRes = R.string.perm_tool_translate_text_desc,
            defaultOn = false,
        ),
        ToolPermission(
            id = CONTENT_DUB,
            category = PermissionCategory.SERVICES,
            titleRes = R.string.perm_tool_content_dub_title,
            descriptionRes = R.string.perm_tool_content_dub_desc,
            defaultOn = false,
        ),
        ToolPermission(
            id = VOICE_AGENTS_CALL,
            category = PermissionCategory.SERVICES,
            titleRes = R.string.perm_tool_voice_agents_call_title,
            descriptionRes = R.string.perm_tool_voice_agents_call_desc,
            defaultOn = false,
        ),
        ToolPermission(
            id = WORK_RESEARCH,
            category = PermissionCategory.SERVICES,
            titleRes = R.string.perm_tool_work_research_title,
            descriptionRes = R.string.perm_tool_work_research_desc,
            defaultOn = false,
        ),
    )

    // Layer 1: All Android OS permissions declared/used by the app, grouped by category.
    val androidPermissions: List<AndroidPermissionSpec> = listOf(
        // Notifications
        AndroidPermissionSpec(
            category = PermissionCategory.NOTIFICATIONS,
            titleRes = R.string.perm_os_post_notifications_title,
            descriptionRes = R.string.perm_os_post_notifications_desc,
            permission = Manifest.permission.POST_NOTIFICATIONS,
            requiresRuntimePrompt = true,
        ),
        AndroidPermissionSpec(
            category = PermissionCategory.NOTIFICATIONS,
            titleRes = R.string.perm_os_notif_listener_title,
            descriptionRes = R.string.perm_os_notif_listener_desc,
            specialAccess = SpecialAccess.NOTIFICATION_LISTENER,
        ),
        // Clock
        AndroidPermissionSpec(
            category = PermissionCategory.CLOCK,
            titleRes = R.string.perm_os_set_alarm_title,
            descriptionRes = R.string.perm_os_set_alarm_desc,
            permission = "com.android.alarm.permission.SET_ALARM",
        ),
        // Calendar
        AndroidPermissionSpec(
            category = PermissionCategory.CALENDAR,
            titleRes = R.string.perm_os_read_calendar_title,
            descriptionRes = R.string.perm_os_read_calendar_desc,
            permission = Manifest.permission.READ_CALENDAR,
            requiresRuntimePrompt = true,
        ),
        AndroidPermissionSpec(
            category = PermissionCategory.CALENDAR,
            titleRes = R.string.perm_os_write_calendar_title,
            descriptionRes = R.string.perm_os_write_calendar_desc,
            permission = Manifest.permission.WRITE_CALENDAR,
            requiresRuntimePrompt = true,
        ),
        // System
        AndroidPermissionSpec(
            category = PermissionCategory.SYSTEM,
            titleRes = R.string.perm_os_dnd_title,
            descriptionRes = R.string.perm_os_dnd_desc,
            specialAccess = SpecialAccess.DND,
        ),
        AndroidPermissionSpec(
            category = PermissionCategory.SYSTEM,
            titleRes = R.string.perm_os_write_settings_title,
            descriptionRes = R.string.perm_os_write_settings_desc,
            specialAccess = SpecialAccess.WRITE_SETTINGS,
        ),
        AndroidPermissionSpec(
            category = PermissionCategory.SYSTEM,
            titleRes = R.string.perm_os_camera_title,
            descriptionRes = R.string.perm_os_camera_desc,
            permission = Manifest.permission.CAMERA,
            requiresRuntimePrompt = true,
        ),
        AndroidPermissionSpec(
            category = PermissionCategory.SYSTEM,
            titleRes = R.string.perm_os_microphone_title,
            descriptionRes = R.string.perm_os_microphone_desc,
            permission = Manifest.permission.RECORD_AUDIO,
            requiresRuntimePrompt = true,
        ),
        // Contacts & Communication
        AndroidPermissionSpec(
            category = PermissionCategory.CONTACTS,
            titleRes = R.string.perm_os_read_contacts_title,
            descriptionRes = R.string.perm_os_read_contacts_desc,
            permission = Manifest.permission.READ_CONTACTS,
            requiresRuntimePrompt = true,
        ),
        AndroidPermissionSpec(
            category = PermissionCategory.CONTACTS,
            titleRes = R.string.perm_os_read_call_log_title,
            descriptionRes = R.string.perm_os_read_call_log_desc,
            permission = Manifest.permission.READ_CALL_LOG,
            requiresRuntimePrompt = true,
        ),
        AndroidPermissionSpec(
            category = PermissionCategory.CONTACTS,
            titleRes = R.string.perm_os_read_sms_title,
            descriptionRes = R.string.perm_os_read_sms_desc,
            permission = Manifest.permission.READ_SMS,
            requiresRuntimePrompt = true,
        ),
        AndroidPermissionSpec(
            category = PermissionCategory.CONTACTS,
            titleRes = R.string.perm_os_send_sms_title,
            descriptionRes = R.string.perm_os_send_sms_desc,
            permission = Manifest.permission.SEND_SMS,
            requiresRuntimePrompt = true,
        ),
    )

    private val byId: Map<String, ToolPermission> = all.associateBy { it.id }

    fun find(id: String): ToolPermission? = byId[id]

    fun defaultEnabledIds(): Set<String> = all.filter { it.defaultOn }.map { it.id }.toSet()

    fun toolPermissionsFor(category: PermissionCategory): List<ToolPermission> =
        all.filter { it.category == category }

    fun androidPermissionsFor(category: PermissionCategory): List<AndroidPermissionSpec> =
        androidPermissions.filter { it.category == category }
}
