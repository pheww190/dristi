package com.dristi.app.platform.tools

import android.app.AlarmManager
import android.content.Context
import com.dristi.app.core.error.AppError
import com.dristi.app.data.notes.NoteEntity
import com.dristi.app.data.notes.NoteRepository
import com.dristi.app.data.notes.ReminderRepeat
import com.dristi.app.data.scheduler.DeviceItemKind
import com.dristi.app.data.scheduler.DeviceItemStatus
import com.dristi.app.data.scheduler.TaskRepository
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.currentConversationId
import com.dristi.app.domain.tools.schema.JsonSchema
import com.dristi.app.platform.notes.ReminderScheduler
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

private val REPEAT_VALUES = listOf("NONE", "DAILY", "WEEKLY")

private fun NoteEntity.toSummaryJson(): JsonObject = buildJsonObject {
    put("id", id)
    put("title", title)
    put("snippet", body.take(120))
    if (remindAt != null) put("remind_at", IsoTimeParser.formatIso(remindAt))
    put("repeat", repeat)
    put("reminder_state", reminderState)
}

class CreateReminderTool(
    private val noteRepository: NoteRepository,
    private val reminderScheduler: ReminderScheduler,
    private val taskRepository: TaskRepository? = null,
) : Tool {
    override val name = "create_reminder"
    override val permissionId = ToolPermissions.CLOCK_REMINDERS
    override val description = "Creates a timed reminder (saved as a note with a local notification)."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "title" to JsonSchema.stringProp("Reminder title."),
            "note" to JsonSchema.stringProp("Optional extra note text."),
            "at" to JsonSchema.stringProp("ISO-8601 date-time with offset (e.g. 2026-12-26T18:00:00+05:30)."),
            "repeat" to JsonSchema.enumStringProp("Repeat rule.", REPEAT_VALUES),
        ),
        required = listOf("title", "at"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val title = (args["title"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing 'title'"))
        val noteText = (args["note"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val atRaw = (args["at"] as? JsonPrimitive)?.contentOrNull
        val remindAt = IsoTimeParser.parseToEpochMillis(atRaw)
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Invalid ISO-8601 timestamp 'at'"))
        val repeat = ReminderRepeat.parse((args["repeat"] as? JsonPrimitive)?.contentOrNull)

        val created = noteRepository.createNote(
            title = title,
            body = noteText,
            remindAt = remindAt,
            repeat = repeat,
            conversationId = currentConversationId(),
        )
        reminderScheduler.schedule(created)
        taskRepository?.recordDeviceItem(
            kind = DeviceItemKind.REMINDER,
            title = created.title,
            timeMs = remindAt,
            externalId = created.id,
            conversationId = created.conversationId,
        )
        return ToolResult.Success(
            buildJsonObject {
                put("status", "scheduled")
                put("reminder", created.toSummaryJson())
            }.toString(),
        )
    }
}

class ListRemindersTool(
    private val noteRepository: NoteRepository,
) : Tool {
    override val name = "list_reminders"
    override val permissionId = ToolPermissions.CLOCK_REMINDERS
    override val description = "Lists pending and snoozed reminders."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false
    override val params: JsonObject = JsonSchema.objectSchema(properties = emptyMap())

    override suspend fun execute(args: JsonObject): ToolResult {
        val items = noteRepository.getActiveReminders()
        return ToolResult.Success(
            buildJsonObject {
                put("count", items.size)
                put("reminders", buildJsonArray { items.forEach { add(it.toSummaryJson()) } })
            }.toString(),
        )
    }
}

class SnoozeReminderTool(
    private val noteRepository: NoteRepository,
    private val reminderScheduler: ReminderScheduler,
) : Tool {
    override val name = "snooze_reminder"
    override val permissionId = ToolPermissions.CLOCK_REMINDERS
    override val description = "Snoozes a reminder by the specified number of minutes."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "id" to JsonSchema.stringProp("Reminder/note ID."),
            "minutes" to JsonSchema.intProp("Minutes to snooze.", minimum = 1, maximum = 1440),
        ),
        required = listOf("id", "minutes"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val id = (args["id"] as? JsonPrimitive)?.contentOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing 'id'"))
        val minutes = (args["minutes"] as? JsonPrimitive)?.intOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing 'minutes'"))
        val updated = noteRepository.snoozeReminder(id, minutes)
            ?: return ToolResult.Failure(AppError.ToolFailed(name, "Reminder '$id' not found"))
        reminderScheduler.schedule(updated)
        return ToolResult.Success(updated.toSummaryJson().toString())
    }
}

class CompleteReminderTool(
    private val noteRepository: NoteRepository,
    private val reminderScheduler: ReminderScheduler,
    private val taskRepository: TaskRepository? = null,
) : Tool {
    override val name = "complete_reminder"
    override val permissionId = ToolPermissions.CLOCK_REMINDERS
    override val description = "Marks a reminder as completed and cancels its alarm."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf("id" to JsonSchema.stringProp("Reminder/note ID.")),
        required = listOf("id"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val id = (args["id"] as? JsonPrimitive)?.contentOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing 'id'"))
        reminderScheduler.cancel(id)
        val updated = noteRepository.completeReminder(id)
            ?: return ToolResult.Failure(AppError.ToolFailed(name, "Reminder '$id' not found"))
        taskRepository?.markDeviceItemStatusByExternal(
            kind = DeviceItemKind.REMINDER,
            externalId = id,
            status = DeviceItemStatus.DONE,
        )
        return ToolResult.Success(updated.toSummaryJson().toString())
    }
}

class DeleteReminderTool(
    private val noteRepository: NoteRepository,
    private val reminderScheduler: ReminderScheduler,
    private val taskRepository: TaskRepository? = null,
) : Tool {
    override val name = "delete_reminder"
    override val permissionId = ToolPermissions.CLOCK_REMINDERS
    override val description = "Deletes a reminder (and its underlying note) and cancels its alarm."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf("id" to JsonSchema.stringProp("Reminder/note ID.")),
        required = listOf("id"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val id = (args["id"] as? JsonPrimitive)?.contentOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing 'id'"))
        reminderScheduler.cancel(id)
        noteRepository.deleteNote(id)
        taskRepository?.markDeviceItemStatusByExternal(
            kind = DeviceItemKind.REMINDER,
            externalId = id,
            status = DeviceItemStatus.CANCELLED,
        )
        return ToolResult.Success("Deleted reminder $id.")
    }
}

class GetNextAlarmTool(
    private val context: Context,
) : Tool {
    override val name = "get_next_alarm"
    override val permissionId = ToolPermissions.CLOCK_ALARMS
    override val description = "Returns the next scheduled system alarm time, if any."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false
    override val params: JsonObject = JsonSchema.objectSchema(properties = emptyMap())

    override suspend fun execute(args: JsonObject): ToolResult {
        val am = context.getSystemService(AlarmManager::class.java)
            ?: return ToolResult.Failure(AppError.ToolFailed(name, "AlarmManager unavailable"))
        val next = am.nextAlarmClock
            ?: return ToolResult.Success(buildJsonObject { put("next_alarm", null as String?) }.toString())
        return ToolResult.Success(
            buildJsonObject {
                put("trigger_at", IsoTimeParser.formatIso(next.triggerTime))
                put("trigger_epoch_ms", next.triggerTime)
            }.toString(),
        )
    }
}

class CreateNoteTool(
    private val noteRepository: NoteRepository,
    private val reminderScheduler: ReminderScheduler,
    private val taskRepository: TaskRepository? = null,
) : Tool {
    override val name = "create_note"
    override val permissionId = ToolPermissions.NOTES_MANAGE
    override val description = "Creates a note with optional timed reminder."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "title" to JsonSchema.stringProp("Note title."),
            "body" to JsonSchema.stringProp("Note body text."),
            "remind_at" to JsonSchema.stringProp("Optional ISO-8601 reminder time."),
            "repeat" to JsonSchema.enumStringProp("Optional repeat rule.", REPEAT_VALUES),
        ),
        required = listOf("title", "body"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val title = (args["title"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing 'title'"))
        val body = (args["body"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val remindRaw = (args["remind_at"] as? JsonPrimitive)?.contentOrNull
        val remindAt = if (!remindRaw.isNullOrBlank()) {
            IsoTimeParser.parseToEpochMillis(remindRaw)
                ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Invalid 'remind_at'"))
        } else {
            null
        }
        val repeat = ReminderRepeat.parse((args["repeat"] as? JsonPrimitive)?.contentOrNull)
        val created = noteRepository.createNote(
            title = title,
            body = body,
            remindAt = remindAt,
            repeat = repeat,
            conversationId = currentConversationId(),
        )
        if (remindAt != null) {
            reminderScheduler.schedule(created)
            taskRepository?.recordDeviceItem(
                kind = DeviceItemKind.REMINDER,
                title = created.title,
                timeMs = remindAt,
                externalId = created.id,
                conversationId = created.conversationId,
            )
        }
        return ToolResult.Success(created.toSummaryJson().toString())
    }
}

class ListNotesTool(
    private val noteRepository: NoteRepository,
) : Tool {
    override val name = "list_notes"
    override val permissionId = ToolPermissions.NOTES_MANAGE
    override val description = "Lists notes, optionally filtered by a search query."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf("query" to JsonSchema.stringProp("Optional search filter.")),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val query = (args["query"] as? JsonPrimitive)?.contentOrNull
        val notes = noteRepository.search(query)
        return ToolResult.Success(
            buildJsonObject {
                put("count", notes.size)
                put("notes", buildJsonArray { notes.forEach { add(it.toSummaryJson()) } })
            }.toString(),
        )
    }
}

class GetNoteTool(
    private val noteRepository: NoteRepository,
) : Tool {
    override val name = "get_note"
    override val permissionId = ToolPermissions.NOTES_MANAGE
    override val description = "Gets the full content of a note by ID."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf("id" to JsonSchema.stringProp("Note ID.")),
        required = listOf("id"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val id = (args["id"] as? JsonPrimitive)?.contentOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing 'id'"))
        val note = noteRepository.getById(id)
            ?: return ToolResult.Failure(AppError.ToolFailed(name, "Note '$id' not found"))
        return ToolResult.Success(
            buildJsonObject {
                put("id", note.id)
                put("title", note.title)
                put("body", note.body)
                if (note.remindAt != null) put("remind_at", IsoTimeParser.formatIso(note.remindAt))
                put("repeat", note.repeat)
                put("reminder_state", note.reminderState)
            }.toString(),
        )
    }
}

class UpdateNoteTool(
    private val noteRepository: NoteRepository,
) : Tool {
    override val name = "update_note"
    override val permissionId = ToolPermissions.NOTES_MANAGE
    override val description = "Updates a note's title and/or body."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "id" to JsonSchema.stringProp("Note ID."),
            "title" to JsonSchema.stringProp("New title."),
            "body" to JsonSchema.stringProp("New body text."),
        ),
        required = listOf("id"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val id = (args["id"] as? JsonPrimitive)?.contentOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing 'id'"))
        val title = (args["title"] as? JsonPrimitive)?.contentOrNull
        val body = (args["body"] as? JsonPrimitive)?.contentOrNull
        val updated = noteRepository.updateNote(id = id, title = title, body = body)
            ?: return ToolResult.Failure(AppError.ToolFailed(name, "Note '$id' not found"))
        return ToolResult.Success(updated.toSummaryJson().toString())
    }
}

class DeleteNoteTool(
    private val noteRepository: NoteRepository,
    private val reminderScheduler: ReminderScheduler,
    private val taskRepository: TaskRepository? = null,
) : Tool {
    override val name = "delete_note"
    override val permissionId = ToolPermissions.NOTES_MANAGE
    override val description = "Deletes a note and cancels any attached reminder."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf("id" to JsonSchema.stringProp("Note ID.")),
        required = listOf("id"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val id = (args["id"] as? JsonPrimitive)?.contentOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing 'id'"))
        reminderScheduler.cancel(id)
        noteRepository.deleteNote(id)
        taskRepository?.markDeviceItemStatusByExternal(
            kind = DeviceItemKind.REMINDER,
            externalId = id,
            status = DeviceItemStatus.CANCELLED,
        )
        return ToolResult.Success("Deleted note $id.")
    }
}

class SetNoteReminderTool(
    private val noteRepository: NoteRepository,
    private val reminderScheduler: ReminderScheduler,
    private val taskRepository: TaskRepository? = null,
) : Tool {
    override val name = "set_note_reminder"
    override val permissionId = ToolPermissions.NOTES_MANAGE
    override val description = "Sets or updates a reminder time on an existing note."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "id" to JsonSchema.stringProp("Note ID."),
            "remind_at" to JsonSchema.stringProp("ISO-8601 date-time with offset."),
            "repeat" to JsonSchema.enumStringProp("Repeat rule.", REPEAT_VALUES),
        ),
        required = listOf("id", "remind_at"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val id = (args["id"] as? JsonPrimitive)?.contentOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing 'id'"))
        val remindAt = IsoTimeParser.parseToEpochMillis((args["remind_at"] as? JsonPrimitive)?.contentOrNull)
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Invalid 'remind_at'"))
        val repeat = ReminderRepeat.parse((args["repeat"] as? JsonPrimitive)?.contentOrNull)
        val updated = noteRepository.setReminder(id, remindAt, repeat)
            ?: return ToolResult.Failure(AppError.ToolFailed(name, "Note '$id' not found"))
        reminderScheduler.schedule(updated)
        taskRepository?.markDeviceItemStatusByExternal(
            kind = DeviceItemKind.REMINDER,
            externalId = updated.id,
            status = DeviceItemStatus.CANCELLED,
        )
        taskRepository?.recordDeviceItem(
            kind = DeviceItemKind.REMINDER,
            title = updated.title,
            timeMs = remindAt,
            externalId = updated.id,
            conversationId = updated.conversationId,
        )
        return ToolResult.Success(updated.toSummaryJson().toString())
    }
}

class ClearNoteReminderTool(
    private val noteRepository: NoteRepository,
    private val reminderScheduler: ReminderScheduler,
    private val taskRepository: TaskRepository? = null,
) : Tool {
    override val name = "clear_note_reminder"
    override val permissionId = ToolPermissions.NOTES_MANAGE
    override val description = "Removes any reminder from an existing note."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf("id" to JsonSchema.stringProp("Note ID.")),
        required = listOf("id"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val id = (args["id"] as? JsonPrimitive)?.contentOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing 'id'"))
        reminderScheduler.cancel(id)
        val updated = noteRepository.clearReminder(id)
            ?: return ToolResult.Failure(AppError.ToolFailed(name, "Note '$id' not found"))
        taskRepository?.markDeviceItemStatusByExternal(
            kind = DeviceItemKind.REMINDER,
            externalId = id,
            status = DeviceItemStatus.CANCELLED,
        )
        return ToolResult.Success(updated.toSummaryJson().toString())
    }
}
