package com.dristi.app

import com.dristi.app.core.error.AppError
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolOrigin
import com.dristi.app.domain.tools.ToolPermissionGate
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolRegistry
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolRegistryTest {

    private val allowAllGate = object : ToolPermissionGate {
        override suspend fun isEnabled(permissionId: String): Boolean = true
    }

    private fun denyGate(vararg deniedIds: String) = object : ToolPermissionGate {
        override suspend fun isEnabled(permissionId: String): Boolean = permissionId !in deniedIds
    }

    private class SampleTool(
        override val name: String = "sample_tool",
        override val permission: String? = "android.permission.READ_CONTACTS",
        override val specialAccess: SpecialAccess = SpecialAccess.NONE,
        override val stateChanging: Boolean = false,
        override val permissionId: String = ToolPermissions.CONTACTS_READ,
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
        val registry = ToolRegistry(listOf(tool), allowAllGate)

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
        val registry = ToolRegistry(listOf(SampleTool()), allowAllGate)
        val result = registry.execute("sample_tool", buildJsonObject { })
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).error is AppError.InvalidArguments)
    }

    @Test
    fun outOfRangeIntegerReturnsInvalidArguments() = runTest {
        val registry = ToolRegistry(listOf(SampleTool()), allowAllGate)
        val result = registry.execute(
            "sample_tool",
            buildJsonObject {
                put("query", "abc")
                put("limit", 99)
            },
        )
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).error is AppError.InvalidArguments)
    }

    @Test
    fun invalidEnumReturnsInvalidArguments() = runTest {
        val registry = ToolRegistry(listOf(SampleTool()), allowAllGate)
        val result = registry.execute(
            "sample_tool",
            buildJsonObject {
                put("query", "abc")
                put("mode", "unknown")
            },
        )
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).error is AppError.InvalidArguments)
    }

    @Test
    fun securityExceptionMapsToPermissionDenied() = runTest {
        val tool = SampleTool(
            block = { throw SecurityException("denied") },
        )
        val registry = ToolRegistry(listOf(tool), allowAllGate)
        val result = registry.execute("sample_tool", buildJsonObject { put("query", "abc") })
        assertEquals(
            ToolResult.Failure(AppError.PermissionDenied("android.permission.READ_CONTACTS")),
            result,
        )
    }

    @Test
    fun securityExceptionWithSpecialAccessMapsToSpecialAccessMissing() = runTest {
        val tool = SampleTool(
            permission = null,
            specialAccess = SpecialAccess.DND,
            permissionId = ToolPermissions.SYSTEM_DND,
            block = { throw SecurityException("no dnd") },
        )
        val registry = ToolRegistry(listOf(tool), allowAllGate)
        val result = registry.execute("sample_tool", buildJsonObject { put("query", "abc") })
        assertEquals(
            ToolResult.Failure(AppError.SpecialAccessMissing(SpecialAccess.DND)),
            result,
        )
    }

    @Test
    fun unknownToolReturnsInvalidArguments() = runTest {
        val registry = ToolRegistry(emptyList(), allowAllGate)
        val result = registry.execute("missing_tool", JsonObject(emptyMap()))
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).error is AppError.InvalidArguments)
    }

    @Test
    fun disabledPermissionBlocksExecutionWithAppErrorPermissionDenied() = runTest {
        var handlerCalled = false
        val tool = SampleTool(
            permissionId = ToolPermissions.NOTIFICATIONS_SEND,
            block = {
                handlerCalled = true
                ToolResult.Success("sent")
            },
        )
        val registry = ToolRegistry(
            tools = listOf(tool),
            permissionGate = denyGate(ToolPermissions.NOTIFICATIONS_SEND),
        )
        // Missing required args intentionally to verify gate runs before validation/execution for AGENT.
        val result = registry.execute("sample_tool", buildJsonObject { }, ToolOrigin.AGENT)
        assertEquals(
            ToolResult.Failure(AppError.PermissionDenied(ToolPermissions.NOTIFICATIONS_SEND)),
            result,
        )
        assertFalse(handlerCalled)
    }

    @Test
    fun interactiveOriginBypassesToolPermissionGate() = runTest {
        var handlerCalled = false
        val tool = SampleTool(
            permissionId = ToolPermissions.NOTIFICATIONS_SEND,
            block = {
                handlerCalled = true
                ToolResult.Success("sent")
            },
        )
        val registry = ToolRegistry(
            tools = listOf(tool),
            permissionGate = denyGate(ToolPermissions.NOTIFICATIONS_SEND),
        )
        val result = registry.execute(
            "sample_tool",
            buildJsonObject { put("query", "hello") },
            ToolOrigin.INTERACTIVE,
        )
        assertEquals(ToolResult.Success("sent"), result)
        assertTrue(handlerCalled)
    }

    @Test
    fun interactiveOriginStillValidatesArguments() = runTest {
        val registry = ToolRegistry(
            tools = listOf(SampleTool(permissionId = ToolPermissions.NOTIFICATIONS_SEND)),
            permissionGate = denyGate(ToolPermissions.NOTIFICATIONS_SEND),
        )
        val result = registry.execute("sample_tool", buildJsonObject { }, ToolOrigin.INTERACTIVE)
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).error is AppError.InvalidArguments)
    }

    @Test
    fun defaultToolPermissionStatesMatchPolicy() {
        val defaults = ToolPermissions.defaultEnabledIds()
        assertEquals(
            setOf(
                ToolPermissions.CLOCK_ALARMS,
                ToolPermissions.CLOCK_TIMERS,
                ToolPermissions.SYSTEM_DND,
                ToolPermissions.CALL_LOG_READ,
                ToolPermissions.SMS_READ,
            ),
            defaults,
        )
        assertNotNull(ToolPermissions.find(ToolPermissions.NOTIFICATIONS_SEND))
        assertNotNull(ToolPermissions.find(ToolPermissions.NOTIFICATIONS_READ))
    }
}
