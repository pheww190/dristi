package com.dristi.app.platform.tools

import android.Manifest
import android.content.Context
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import com.dristi.app.core.error.AppError
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import com.dristi.app.platform.permissions.PermissionChecker
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.text.DateFormat
import java.util.Date

class ReadSmsTool(
    private val context: Context,
    private val permissionChecker: PermissionChecker,
) : Tool {
    override val name = "read_sms"
    override val permissionId = ToolPermissions.SMS_READ
    override val description = "Reads recent SMS messages from the inbox."
    override val permission: String = Manifest.permission.READ_SMS
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "limit" to JsonSchema.intProp("Maximum number of messages to return (1-50).", minimum = 1, maximum = 50),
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
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
        )
        val dateFormat = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        val messages = mutableListOf<String>()

        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            projection,
            null,
            null,
            "${Telephony.Sms.DATE} DESC",
        )?.use { cursor ->
            val addrIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val bodyIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val dateIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
            while (cursor.moveToNext() && messages.size < limit) {
                val address = cursor.getString(addrIdx).orEmpty()
                val body = cursor.getString(bodyIdx).orEmpty()
                val date = dateFormat.format(Date(cursor.getLong(dateIdx)))
                messages.add("[$date] $address: $body")
            }
        }

        return if (messages.isEmpty()) {
            ToolResult.Success("No SMS messages found.")
        } else {
            ToolResult.Success(messages.joinToString("\n\n"))
        }
    }
}

class SendSmsTool(
    private val context: Context,
    private val permissionChecker: PermissionChecker,
) : Tool {
    override val name = "send_sms"
    override val permissionId = ToolPermissions.SMS_SEND
    override val description = "Sends an SMS message to a phone number."
    override val permission: String = Manifest.permission.SEND_SMS
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "number" to JsonSchema.stringProp("Recipient phone number."),
            "body" to JsonSchema.stringProp("Message text to send."),
        ),
        required = listOf("number", "body"),
    )

    override val paramDefaults: Map<String, String> = mapOf(
        "number" to "",
        "body" to "",
    )

    @Suppress("DEPRECATION")
    override suspend fun execute(args: JsonObject): ToolResult {
        if (!permissionChecker.isRuntimeGranted(permission)) {
            return ToolResult.Failure(AppError.PermissionDenied(permission))
        }

        val number = (args["number"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing string 'number'"))
        val body = (args["body"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing string 'body'"))

        val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            SmsManager.getDefault()
        } ?: return ToolResult.Failure(AppError.ToolFailed(name, "SmsManager unavailable"))

        val parts = smsManager.divideMessage(body)
        if (parts.size > 1) {
            smsManager.sendMultipartTextMessage(number, null, parts, null, null)
        } else {
            smsManager.sendTextMessage(number, null, body, null, null)
        }
        return ToolResult.Success("SMS sent to $number.")
    }
}
