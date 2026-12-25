package com.dristi.app.platform.tools

import android.Manifest
import android.content.Context
import android.provider.CallLog
import com.dristi.app.core.error.AppError
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import com.dristi.app.platform.permissions.PermissionChecker
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.text.DateFormat
import java.util.Date

class CallLogTool(
    private val context: Context,
    private val permissionChecker: PermissionChecker,
) : Tool {
    override val name = "read_call_log"
    override val permissionId = ToolPermissions.CALL_LOG_READ
    override val description = "Reads recent entries from the device call log."
    override val permission: String = Manifest.permission.READ_CALL_LOG
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "limit" to JsonSchema.intProp("Maximum number of call log entries to return (1-50).", minimum = 1, maximum = 50),
        ),
    )

    override val paramDefaults: Map<String, String> = mapOf(
        "limit" to "10",
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        if (!permissionChecker.isRuntimeGranted(permission)) {
            return ToolResult.Failure(AppError.PermissionDenied(permission))
        }

        val limit = (args["limit"] as? JsonPrimitive)?.intOrNull ?: 10
        val projection = arrayOf(
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
        )
        val dateFormat = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        val entries = mutableListOf<String>()

        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            projection,
            null,
            null,
            "${CallLog.Calls.DATE} DESC",
        )?.use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME)
            val numIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
            val typeIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.TYPE)
            val dateIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.DATE)
            val durationIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.DURATION)
            while (cursor.moveToNext() && entries.size < limit) {
                val number = cursor.getString(numIdx).orEmpty()
                val label = cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: number
                val type = when (cursor.getInt(typeIdx)) {
                    CallLog.Calls.INCOMING_TYPE -> "Incoming"
                    CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
                    CallLog.Calls.MISSED_TYPE -> "Missed"
                    CallLog.Calls.REJECTED_TYPE -> "Rejected"
                    else -> "Other"
                }
                val date = dateFormat.format(Date(cursor.getLong(dateIdx)))
                val duration = cursor.getLong(durationIdx)
                entries.add("$type · $label ($number) · $date · ${duration}s")
            }
        }

        return if (entries.isEmpty()) {
            ToolResult.Success("Call log is empty.")
        } else {
            ToolResult.Success(entries.joinToString("\n"))
        }
    }
}
