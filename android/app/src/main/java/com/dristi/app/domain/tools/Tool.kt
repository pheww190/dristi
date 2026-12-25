package com.dristi.app.domain.tools

import com.dristi.app.core.error.DristiError
import kotlinx.serialization.json.JsonObject

interface Tool {
    val name: String
    val description: String
    val params: JsonObject
    val permission: String?
    val specialAccess: SpecialAccess
    val stateChanging: Boolean
    val paramDefaults: Map<String, String>
        get() = emptyMap()

    suspend fun execute(args: JsonObject): ToolResult
}

sealed interface ToolResult {
    data class Success(val text: String) : ToolResult
    data class Failure(val error: DristiError) : ToolResult
}
