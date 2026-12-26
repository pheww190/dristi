package com.dristi.app.platform.tools

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.data.documents.DocumentRepository
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

class ListDocumentsTool(
    private val documentRepository: DocumentRepository,
) : Tool {
    override val name = "list_documents"
    override val description = "List parsed and pending documents saved in Dristi."
    override val permissionId = ToolPermissions.DOCUMENTS_READ
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = false
    override val params: JsonObject = JsonSchema.objectSchema(emptyMap())

    override suspend fun execute(args: JsonObject): ToolResult {
        val docs = documentRepository.getAll()
        if (docs.isEmpty()) return ToolResult.Success("No documents stored.")
        val text = docs.joinToString("\n") { d ->
            "- ${d.title} (id=${d.id}, status=${d.status}, mime=${d.mimeType}, pages=${d.pageCount ?: "?"})"
        }
        return ToolResult.Success(text)
    }
}

class GetDocumentTool(
    private val documentRepository: DocumentRepository,
) : Tool {
    override val name = "get_document"
    override val description = "Read the parsed Markdown text of a stored document by ID."
    override val permissionId = ToolPermissions.DOCUMENTS_READ
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = false
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf("id" to JsonSchema.stringProp("Document ID")),
        required = listOf("id"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val id = (args["id"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val doc = documentRepository.getById(id)
            ?: return ToolResult.Failure(AppError.NotFound("Document '$id' not found"))
        val content = doc.markdown?.takeIf { it.isNotBlank() }
            ?: return ToolResult.Success("Document '${doc.title}' status is ${doc.status} (no text available yet).")
        return ToolResult.Success("# ${doc.title}\n\n${content.take(8_000)}")
    }
}

class ExtractDocumentTool(
    private val documentRepository: DocumentRepository,
) : Tool {
    override val name = "extract_document"
    override val description = "Extract structured JSON fields from a stored document using a JSON Schema."
    override val permissionId = ToolPermissions.DOCUMENTS_READ
    override val permission: String? = null
    override val specialAccess: SpecialAccess = SpecialAccess.NONE
    override val stateChanging: Boolean = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "id" to JsonSchema.stringProp("Document ID"),
            "schema_json" to JsonSchema.stringProp("JSON Schema string describing fields to extract"),
        ),
        required = listOf("id", "schema_json"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val id = (args["id"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val schemaJson = (args["schema_json"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (id.isEmpty() || schemaJson.isEmpty()) {
            return ToolResult.Failure(AppError.InvalidArguments(name, "id and schema_json are required"))
        }
        return when (val res = documentRepository.extractFields(id, schemaJson)) {
            is AppResult.Success -> ToolResult.Success(res.value)
            is AppResult.Failure -> ToolResult.Failure(res.error)
        }
    }
}
