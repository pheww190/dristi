package com.dristi.app.ui.tools

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dristi.app.core.error.DristiError
import com.dristi.app.core.error.errorCode
import com.dristi.app.core.error.toUserMessage
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolRegistry
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.platform.permissions.PermissionChecker
import com.dristi.app.platform.permissions.PermissionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull

enum class ToolParamType {
    STRING,
    INTEGER,
    BOOLEAN,
}

data class ToolParamField(
    val key: String,
    val type: ToolParamType,
    val required: Boolean,
    val enumValues: List<String> = emptyList(),
)

data class ToolItem(
    val name: String,
    val description: String,
    val permission: String?,
    val specialAccess: SpecialAccess,
    val stateChanging: Boolean,
    val permissionState: PermissionState,
    val params: List<ToolParamField>,
    val argValues: Map<String, String>,
    val running: Boolean = false,
    val lastResult: String? = null,
    val lastError: String? = null,
    val lastErrorCode: String? = null,
    val lastDurationMs: Long? = null,
)

data class ToolsUiState(
    val tools: List<ToolItem> = emptyList(),
)

class ToolsViewModel(
    private val appContext: Context,
    private val toolRegistry: ToolRegistry,
    private val permissionChecker: PermissionChecker,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ToolsUiState(
            tools = toolRegistry.all().map { tool ->
                ToolItem(
                    name = tool.name,
                    description = tool.description,
                    permission = tool.permission,
                    specialAccess = tool.specialAccess,
                    stateChanging = tool.stateChanging,
                    permissionState = resolvePermissionState(tool, null),
                    params = extractParamFields(tool),
                    argValues = tool.paramDefaults,
                )
            },
        ),
    )
    val uiState: StateFlow<ToolsUiState> = _uiState.asStateFlow()

    fun refreshPermissions(activity: Activity? = null) {
        _uiState.update { state ->
            state.copy(
                tools = state.tools.map { item ->
                    val tool = toolRegistry.find(item.name) ?: return@map item
                    item.copy(permissionState = resolvePermissionState(tool, activity))
                },
            )
        }
    }

    fun markPermissionAsked(permission: String, activity: Activity? = null) {
        permissionChecker.markAsked(permission)
        refreshPermissions(activity)
    }

    fun onParamChange(toolName: String, key: String, value: String) {
        _uiState.update { state ->
            state.copy(
                tools = state.tools.map { item ->
                    if (item.name == toolName) {
                        item.copy(argValues = item.argValues + (key to value))
                    } else {
                        item
                    }
                },
            )
        }
    }

    fun formatArgsSummary(toolName: String): String {
        val item = _uiState.value.tools.find { it.name == toolName } ?: return ""
        return item.params.joinToString("\n") { field ->
            val value = item.argValues[field.key].orEmpty().ifBlank { "(empty)" }
            "${field.key}: $value"
        }
    }

    fun runTool(toolName: String) {
        val currentItem = _uiState.value.tools.find { it.name == toolName } ?: return
        if (currentItem.running) return

        val builtArgs = buildJsonArgs(currentItem)

        _uiState.update { state ->
            state.copy(
                tools = state.tools.map {
                    if (it.name == toolName) {
                        it.copy(
                            running = true,
                            lastResult = null,
                            lastError = null,
                            lastErrorCode = null,
                            lastDurationMs = null,
                        )
                    } else {
                        it
                    }
                },
            )
        }

        viewModelScope.launch {
            val startMs = SystemClock.elapsedRealtime()
            val result = when (builtArgs) {
                is ArgsBuildResult.Success -> toolRegistry.execute(toolName, builtArgs.json)
                is ArgsBuildResult.Failure -> ToolResult.Failure(builtArgs.error)
            }
            val durationMs = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(0L)

            _uiState.update { state ->
                state.copy(
                    tools = state.tools.map { item ->
                        if (item.name != toolName) {
                            item
                        } else {
                            when (result) {
                                is ToolResult.Success -> item.copy(
                                    running = false,
                                    lastResult = result.text,
                                    lastError = null,
                                    lastErrorCode = null,
                                    lastDurationMs = durationMs,
                                )
                                is ToolResult.Failure -> item.copy(
                                    running = false,
                                    lastResult = null,
                                    lastError = result.error.toUserMessage(appContext),
                                    lastErrorCode = result.error.errorCode(),
                                    lastDurationMs = durationMs,
                                )
                            }
                        }
                    },
                )
            }
        }
    }

    private fun resolvePermissionState(tool: Tool, activity: Activity?): PermissionState = when {
        tool.permission != null -> permissionChecker.getRuntimeState(tool.permission!!, activity)
        tool.specialAccess != SpecialAccess.NONE -> permissionChecker.getSpecialAccessState(tool.specialAccess)
        else -> PermissionState.Granted
    }

    private fun extractParamFields(tool: Tool): List<ToolParamField> {
        val properties = tool.params["properties"] as? JsonObject ?: return emptyList()
        val required = (tool.params["required"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?.toSet()
            .orEmpty()

        return properties.entries.map { (key, schemaElement) ->
            val schema = schemaElement as? JsonObject
            val typeName = (schema?.get("type") as? JsonPrimitive)?.contentOrNull
            val type = when (typeName) {
                "integer" -> ToolParamType.INTEGER
                "boolean" -> ToolParamType.BOOLEAN
                else -> ToolParamType.STRING
            }
            val enumValues = (schema?.get("enum") as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                .orEmpty()

            ToolParamField(
                key = key,
                type = type,
                required = key in required,
                enumValues = enumValues,
            )
        }
    }

    private fun buildJsonArgs(item: ToolItem): ArgsBuildResult {
        val entries = mutableMapOf<String, JsonPrimitive>()
        for (field in item.params) {
            val raw = item.argValues[field.key].orEmpty().trim()
            if (raw.isEmpty()) {
                if (field.required) {
                    return ArgsBuildResult.Failure(
                        DristiError.InvalidArguments(item.name, "Missing required argument '${field.key}'"),
                    )
                }
                continue
            }
            when (field.type) {
                ToolParamType.STRING -> entries[field.key] = JsonPrimitive(raw)
                ToolParamType.INTEGER -> {
                    val parsed = raw.toIntOrNull()
                        ?: return ArgsBuildResult.Failure(
                            DristiError.InvalidArguments(item.name, "Argument '${field.key}' must be an integer"),
                        )
                    entries[field.key] = JsonPrimitive(parsed)
                }
                ToolParamType.BOOLEAN -> {
                    val parsed = raw.lowercase().toBooleanStrictOrNull()
                        ?: return ArgsBuildResult.Failure(
                            DristiError.InvalidArguments(item.name, "Argument '${field.key}' must be true or false"),
                        )
                    entries[field.key] = JsonPrimitive(parsed)
                }
            }
        }
        return ArgsBuildResult.Success(buildJsonObject { entries.forEach { (k, v) -> put(k, v) } })
    }

    private sealed interface ArgsBuildResult {
        data class Success(val json: JsonObject) : ArgsBuildResult
        data class Failure(val error: DristiError) : ArgsBuildResult
    }

    class Factory(
        private val context: Context,
        private val toolRegistry: ToolRegistry,
        private val permissionChecker: PermissionChecker,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ToolsViewModel(context.applicationContext, toolRegistry, permissionChecker) as T
    }
}
