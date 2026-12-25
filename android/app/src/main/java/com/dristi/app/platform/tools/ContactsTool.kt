package com.dristi.app.platform.tools

import android.Manifest
import android.content.Context
import android.provider.ContactsContract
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

class ContactsTool(
    private val context: Context,
    private val permissionChecker: PermissionChecker,
) : Tool {
    override val name = "search_contacts"
    override val permissionId = ToolPermissions.CONTACTS_READ
    override val description = "Searches device contacts by display name or phone number."
    override val permission: String = Manifest.permission.READ_CONTACTS
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "query" to JsonSchema.stringProp("Name or phone fragment to search for."),
            "limit" to JsonSchema.intProp("Maximum number of contacts to return (1-50).", minimum = 1, maximum = 50),
        ),
        required = listOf("query"),
    )

    override val paramDefaults: Map<String, String> = mapOf(
        "query" to "a",
        "limit" to "10",
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        if (!permissionChecker.isRuntimeGranted(permission)) {
            return ToolResult.Failure(AppError.PermissionDenied(permission))
        }

        val query = (args["query"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing string 'query'"))
        val limit = (args["limit"] as? JsonPrimitive)?.intOrNull ?: 10

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ? OR ${ContactsContract.CommonDataKinds.Phone.NUMBER} LIKE ?"
        val pattern = "%$query%"
        val results = mutableListOf<String>()

        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            selection,
            arrayOf(pattern, pattern),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
        )?.use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext() && results.size < limit) {
                val displayName = cursor.getString(nameIdx).orEmpty()
                val number = cursor.getString(numIdx).orEmpty()
                results.add("$displayName: $number")
            }
        }

        return if (results.isEmpty()) {
            ToolResult.Success("No contacts matched \"$query\".")
        } else {
            ToolResult.Success(results.joinToString("\n"))
        }
    }
}
