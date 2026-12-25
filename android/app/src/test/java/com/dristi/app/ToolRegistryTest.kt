package com.dristi.app

import com.dristi.app.core.error.DristiError
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolRegistry
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolRegistryTest {

    private class SampleTool(
        override val name: String = "sample_tool",
        override val permission: String? = "android.permission.READ_CONTACTS",
        override val specialAccess: SpecialAccess = SpecialAccess.NONE,
        override val stateChanging: Boolean = false,
        private val block: suspend (JsonObject) -> ToolResult = { ToolResult.Success("ok") },
    ) : Tool {
        override val description = "A sample device tool."
        override val params: JsonObject = JsonSchema.objectSchema(
            properties = mapOf(
                "query" to JsonSchema.stringProp("Search query"),
                "limit" to JsonSchema.intProp("Max items", minimum = 1, maximum = 20),
                "mode" to JsonSchema.enumStringProp("Mode", listOf("fast", "full")),
            ),
            required = listOf("query"),
        )

        override suspend fun execute(args: JsonObject): ToolResult = block(args)
    }

    @Test
    fun schemasReturnsFullOpenAiFunctionWrapper() {
        val tool = SampleTool()
        val registry = ToolRegistry(listOf(tool))

        val schemas = registry.schemas()
        assertEquals(1, schemas.size)
        val wrapped = schemas.first()
        assertEquals("function", wrapped["type"]?.jsonPrimitive?.content)
        val functionObj = wrapped["function"]!!.jsonObject
        assertEquals("sample_tool", functionObj["name"]?.jsonPrimitive?.content)
        assertEquals("A sample device tool.", functionObj["description"]?.jsonPrimitive?.content)
        assertEquals(tool.params, functionObj["parameters"])
    }

    @Test
    fun missingRequiredArgumentReturnsInvalidArguments() = runTest {
        val registry = ToolRegistry(listOf(SampleTool()))
        val result = registry.execute("sample_tool", buildJsonObject { })
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).error is DristiError.InvalidArguments)
    }

    @Test
    fun outOfRangeIntegerReturnsInvalidArguments() = runTest {
        val registry = ToolRegistry(listOf(SampleTool()))
        val result = registry.execute(
            "sample_tool",
            buildJsonObject {
                put("query", "abc")
                put("limit", 99)
            },
        )
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).error is DristiError.InvalidArguments)
    }

    @Test
    fun invalidEnumReturnsInvalidArguments() = runTest {
        val registry = ToolRegistry(listOf(SampleTool()))
        val result = registry.execute(
            "sample_tool",
            buildJsonObject {
                put("query", "abc")
                put("mode", "unknown")
            },
        )
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).error is DristiError.InvalidArguments)
    }

    @Test
    fun securityExceptionMapsToPermissionDenied() = runTest {
        val tool = SampleTool(
            block = { throw SecurityException("denied") },
        )
        val registry = ToolRegistry(listOf(tool))
        val result = registry.execute("sample_tool", buildJsonObject { put("query", "abc") })
        assertEquals(
            ToolResult.Failure(DristiError.PermissionDenied("android.permission.READ_CONTACTS")),
            result,
        )
    }

    @Test
    fun securityExceptionWithSpecialAccessMapsToSpecialAccessMissing() = runTest {
        val tool = SampleTool(
            permission = null,
            specialAccess = SpecialAccess.DND,
            block = { throw SecurityException("no dnd") },
        )
        val registry = ToolRegistry(listOf(tool))
        val result = registry.execute("sample_tool", buildJsonObject { put("query", "abc") })
        assertEquals(
            ToolResult.Failure(DristiError.SpecialAccessMissing(SpecialAccess.DND)),
            result,
        )
    }

    @Test
    fun unknownToolReturnsInvalidArguments() = runTest {
        val registry = ToolRegistry(emptyList())
        val result = registry.execute("missing_tool", JsonObject(emptyMap()))
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).error is DristiError.InvalidArguments)
    }
}
