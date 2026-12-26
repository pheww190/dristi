package com.dristi.app.platform.tools

import android.Manifest
import com.dristi.app.core.error.AppError
import com.dristi.app.data.scheduler.DeviceItemKind
import com.dristi.app.data.scheduler.DeviceItemStatus
import com.dristi.app.data.scheduler.TaskRepository
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.currentConversationId
import com.dristi.app.domain.tools.schema.JsonSchema
import com.dristi.app.platform.calendar.CalendarEventItem
import com.dristi.app.platform.calendar.CalendarHelper
import com.dristi.app.platform.permissions.PermissionChecker
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

private const val WEEK_MS = 7L * 24L * 60L * 60L * 1000L

private fun CalendarEventItem.toJson(): JsonObject = buildJsonObject {
    put("id", id)
    put("title", title)
    put("start", IsoTimeParser.formatIso(startMs))
    put("end", IsoTimeParser.formatIso(endMs))
    put("location", location)
    if (description.isNotBlank()) put("description", description.take(200))
    put("all_day", allDay)
}

class ListEventsTool(
    private val calendarHelper: CalendarHelper,
    private val permissionChecker: PermissionChecker,
) : Tool {
    override val name = "list_events"
    override val permissionId = ToolPermissions.CALENDAR_READ
    override val description = "Lists calendar events within a date range (default: now to +7 days)."
    override val permission: String = Manifest.permission.READ_CALENDAR
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "start" to JsonSchema.stringProp("Optional ISO-8601 start date-time."),
            "end" to JsonSchema.stringProp("Optional ISO-8601 end date-time."),
            "limit" to JsonSchema.intProp("Max events to return.", minimum = 1, maximum = 100),
        ),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        if (!permissionChecker.isRuntimeGranted(Manifest.permission.READ_CALENDAR)) {
            return ToolResult.Failure(AppError.PermissionDenied(Manifest.permission.READ_CALENDAR))
        }
        val now = System.currentTimeMillis()
        val startMs = (args["start"] as? JsonPrimitive)?.contentOrNull
            ?.let { IsoTimeParser.parseToEpochMillis(it) } ?: now
        val endMs = (args["end"] as? JsonPrimitive)?.contentOrNull
            ?.let { IsoTimeParser.parseToEpochMillis(it) } ?: (startMs + WEEK_MS)
        val limit = (args["limit"] as? JsonPrimitive)?.intOrNull ?: 25

        return try {
            val events = calendarHelper.listEvents(startMs, endMs, limit)
            ToolResult.Success(
                buildJsonObject {
                    put("count", events.size)
                    put("events", buildJsonArray { events.forEach { add(it.toJson()) } })
                }.toString(),
            )
        } catch (_: SecurityException) {
            ToolResult.Failure(AppError.PermissionDenied(Manifest.permission.READ_CALENDAR))
        } catch (e: Exception) {
            ToolResult.Failure(AppError.ToolFailed(name, e.message ?: "Failed to list events"))
        }
    }
}

class SearchEventsTool(
    private val calendarHelper: CalendarHelper,
    private val permissionChecker: PermissionChecker,
) : Tool {
    override val name = "search_events"
    override val permissionId = ToolPermissions.CALENDAR_READ
    override val description = "Searches upcoming and recent calendar events by keyword."
    override val permission: String = Manifest.permission.READ_CALENDAR
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf("query" to JsonSchema.stringProp("Keyword to match in title, description, or location.")),
        required = listOf("query"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        if (!permissionChecker.isRuntimeGranted(Manifest.permission.READ_CALENDAR)) {
            return ToolResult.Failure(AppError.PermissionDenied(Manifest.permission.READ_CALENDAR))
        }
        val query = (args["query"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        return try {
            val events = calendarHelper.searchEvents(query)
            ToolResult.Success(
                buildJsonObject {
                    put("count", events.size)
                    put("events", buildJsonArray { events.forEach { add(it.toJson()) } })
                }.toString(),
            )
        } catch (_: SecurityException) {
            ToolResult.Failure(AppError.PermissionDenied(Manifest.permission.READ_CALENDAR))
        } catch (e: Exception) {
            ToolResult.Failure(AppError.ToolFailed(name, e.message ?: "Failed to search events"))
        }
    }
}

class CreateEventTool(
    private val calendarHelper: CalendarHelper,
    private val permissionChecker: PermissionChecker,
    private val taskRepository: TaskRepository? = null,
) : Tool {
    override val name = "create_event"
    override val permissionId = ToolPermissions.CALENDAR_WRITE
    override val description = "Creates a new event in the device's primary writable calendar."
    override val permission: String = Manifest.permission.WRITE_CALENDAR
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "title" to JsonSchema.stringProp("Event title."),
            "start" to JsonSchema.stringProp("ISO-8601 start date-time with offset."),
            "end" to JsonSchema.stringProp("ISO-8601 end date-time with offset."),
            "location" to JsonSchema.stringProp("Optional location."),
            "description" to JsonSchema.stringProp("Optional description."),
            "reminder_minutes" to JsonSchema.intProp("Minutes before event for alert.", minimum = 0, maximum = 10080),
            "all_day" to JsonSchema.boolProp("True for an all-day event."),
        ),
        required = listOf("title", "start", "end"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        if (!permissionChecker.isRuntimeGranted(Manifest.permission.WRITE_CALENDAR)) {
            return ToolResult.Failure(AppError.PermissionDenied(Manifest.permission.WRITE_CALENDAR))
        }
        val title = (args["title"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing 'title'"))
        val startMs = IsoTimeParser.parseToEpochMillis((args["start"] as? JsonPrimitive)?.contentOrNull)
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Invalid 'start'"))
        val endMs = IsoTimeParser.parseToEpochMillis((args["end"] as? JsonPrimitive)?.contentOrNull)
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Invalid 'end'"))
        val location = (args["location"] as? JsonPrimitive)?.contentOrNull
        val description = (args["description"] as? JsonPrimitive)?.contentOrNull
        val reminderMinutes = (args["reminder_minutes"] as? JsonPrimitive)?.intOrNull
        val allDay = (args["all_day"] as? JsonPrimitive)?.booleanOrNull ?: false

        return try {
            val eventId = calendarHelper.createEvent(
                title = title,
                startMs = startMs,
                endMs = endMs,
                location = location,
                description = description,
                reminderMinutes = reminderMinutes,
                allDay = allDay,
            )
            taskRepository?.recordDeviceItem(
                kind = DeviceItemKind.CALENDAR_EVENT,
                title = title,
                timeMs = startMs,
                externalId = eventId.toString(),
                conversationId = currentConversationId(),
            )
            ToolResult.Success(
                buildJsonObject {
                    put("status", "created")
                    put("id", eventId)
                    put("title", title)
                    put("start", IsoTimeParser.formatIso(startMs))
                    put("end", IsoTimeParser.formatIso(endMs))
                }.toString(),
            )
        } catch (_: SecurityException) {
            ToolResult.Failure(AppError.PermissionDenied(Manifest.permission.WRITE_CALENDAR))
        } catch (e: IllegalStateException) {
            ToolResult.Failure(AppError.ToolFailed(name, e.message ?: "no calendar"))
        } catch (e: Exception) {
            ToolResult.Failure(AppError.ToolFailed(name, e.message ?: "Failed to create event"))
        }
    }
}

class UpdateEventTool(
    private val calendarHelper: CalendarHelper,
    private val permissionChecker: PermissionChecker,
) : Tool {
    override val name = "update_event"
    override val permissionId = ToolPermissions.CALENDAR_WRITE
    override val description = "Updates an existing calendar event by ID."
    override val permission: String = Manifest.permission.WRITE_CALENDAR
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "event_id" to JsonSchema.stringProp("Calendar event ID."),
            "title" to JsonSchema.stringProp("New title."),
            "start" to JsonSchema.stringProp("New ISO-8601 start date-time."),
            "end" to JsonSchema.stringProp("New ISO-8601 end date-time."),
            "location" to JsonSchema.stringProp("New location."),
            "description" to JsonSchema.stringProp("New description."),
        ),
        required = listOf("event_id"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        if (!permissionChecker.isRuntimeGranted(Manifest.permission.WRITE_CALENDAR)) {
            return ToolResult.Failure(AppError.PermissionDenied(Manifest.permission.WRITE_CALENDAR))
        }
        val eventId = (args["event_id"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Invalid 'event_id'"))
        val title = (args["title"] as? JsonPrimitive)?.contentOrNull
        val startMs = (args["start"] as? JsonPrimitive)?.contentOrNull
            ?.let { IsoTimeParser.parseToEpochMillis(it) }
        val endMs = (args["end"] as? JsonPrimitive)?.contentOrNull
            ?.let { IsoTimeParser.parseToEpochMillis(it) }
        val location = (args["location"] as? JsonPrimitive)?.contentOrNull
        val description = (args["description"] as? JsonPrimitive)?.contentOrNull

        return try {
            val updated = calendarHelper.updateEvent(eventId, title, startMs, endMs, location, description)
            if (updated) {
                ToolResult.Success("Updated event $eventId.")
            } else {
                ToolResult.Failure(AppError.ToolFailed(name, "Event $eventId not found or no fields provided"))
            }
        } catch (_: SecurityException) {
            ToolResult.Failure(AppError.PermissionDenied(Manifest.permission.WRITE_CALENDAR))
        } catch (e: Exception) {
            ToolResult.Failure(AppError.ToolFailed(name, e.message ?: "Failed to update event"))
        }
    }
}

class DeleteEventTool(
    private val calendarHelper: CalendarHelper,
    private val permissionChecker: PermissionChecker,
    private val taskRepository: TaskRepository? = null,
) : Tool {
    override val name = "delete_event"
    override val permissionId = ToolPermissions.CALENDAR_WRITE
    override val description = "Deletes a calendar event by ID."
    override val permission: String = Manifest.permission.WRITE_CALENDAR
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf("event_id" to JsonSchema.stringProp("Calendar event ID.")),
        required = listOf("event_id"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        if (!permissionChecker.isRuntimeGranted(Manifest.permission.WRITE_CALENDAR)) {
            return ToolResult.Failure(AppError.PermissionDenied(Manifest.permission.WRITE_CALENDAR))
        }
        val eventId = (args["event_id"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Invalid 'event_id'"))
        return try {
            val deleted = calendarHelper.deleteEvent(eventId)
            if (deleted) {
                taskRepository?.markDeviceItemStatusByExternal(
                    kind = DeviceItemKind.CALENDAR_EVENT,
                    externalId = eventId.toString(),
                    status = DeviceItemStatus.CANCELLED,
                )
                ToolResult.Success("Deleted event $eventId.")
            } else {
                ToolResult.Failure(AppError.ToolFailed(name, "Event $eventId not found"))
            }
        } catch (_: SecurityException) {
            ToolResult.Failure(AppError.PermissionDenied(Manifest.permission.WRITE_CALENDAR))
        } catch (e: Exception) {
            ToolResult.Failure(AppError.ToolFailed(name, e.message ?: "Failed to delete event"))
        }
    }
}
