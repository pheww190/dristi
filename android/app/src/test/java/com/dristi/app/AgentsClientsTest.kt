package com.dristi.app

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import com.dristi.app.data.agents.CoworkClient
import com.dristi.app.data.agents.VoiceAgentsClient
import com.dristi.app.data.settings.VoiceAgentsConfig
import com.dristi.app.domain.scheduler.OfflineToolAllowlist
import com.dristi.app.domain.scheduler.TaskType
import com.dristi.app.domain.tools.ToolPermissions
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentsClientsTest {

    @Test
    fun voiceAgentsClientUsesXApiKeyAndSeparateHostPath() = runTest {
        var seenAuth = ""
        var seenSubKey: String? = null
        var seenBody = ""
        var seenPath = ""
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val baseUrl = "http://127.0.0.1:${server.address.port}"

        server.createContext("/api/outbounds") { ex ->
            seenPath = ex.requestURI.path
            seenAuth = ex.requestHeaders.getFirst("X-API-Key").orEmpty()
            seenSubKey = ex.requestHeaders.getFirst("api-subscription-key")
            seenBody = ex.requestBody.bufferedReader().readText()
            val resp = """{"attempt_id":"att-42"}"""
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, resp.toByteArray().size.toLong())
            ex.responseBody.use { it.write(resp.toByteArray()) }
        }
        server.start()

        try {
            val client = VoiceAgentsClient(baseUrl = baseUrl)

            // Missing single Sarvam API key returns MissingKey cleanly.
            val missingKey = client.placeCall("", VoiceAgentsConfig(agentPhoneNumber = "+911", userPhoneNumber = "+912"), "Reminder", "en-IN")
            assertTrue(missingKey is AppResult.Failure && missingKey.error == AppError.MissingKey)

            // Unconfigured phone numbers must fail cleanly with plain BadRequest (no network call, no crash).
            val unconfigured = client.placeCall("va-secret", VoiceAgentsConfig(), "Reminder", "en-IN")
            assertTrue(unconfigured is AppResult.Failure && unconfigured.error is AppError.BadRequest)
            val errMsg = ((unconfigured as AppResult.Failure).error as AppError.BadRequest).requestId.orEmpty()
            assertTrue("Expected plain phone-number message, got: $errMsg", errMsg.contains("phone", ignoreCase = true))

            // Minimal config (only phone numbers) counts as configured — no second API key or IDs required.
            val minimalConfig = VoiceAgentsConfig(
                agentPhoneNumber = "+919900000001",
                userPhoneNumber = "+919900000002",
            )
            assertTrue(minimalConfig.isConfigured)

            val config = VoiceAgentsConfig(
                orgId = "org1",
                workspaceId = "ws1",
                appId = "app1",
                appVersion = "2",
                connectionId = "conn1",
                agentPhoneNumber = "+919900000001",
                userPhoneNumber = "+919900000002",
            )
            val result = client.placeCall("va-secret", config, "Time for standup", "en-IN")
            assertTrue(result is AppResult.Success)
            assertEquals("att-42", (result as AppResult.Success).value.attemptId)
            assertEquals("+919900000002", result.value.toNumber)
            assertEquals("/api/outbounds/v1/orgs/org1/workspaces/ws1/outbounds", seenPath)
            assertEquals("va-secret", seenAuth)
            assertNull("Must NOT send api-subscription-key to Voice Agents", seenSubKey)
            assertTrue(seenBody.contains("\"app_id\":\"app1\""))
            assertTrue(seenBody.contains("\"app_version\":2"))
            assertTrue("connection_id must be nested under connection_config", seenBody.contains("\"connection_config\""))
            assertTrue(seenBody.contains("\"connection_id\":\"conn1\""))
            assertTrue(seenBody.contains("\"agent_phone_number\":\"+919900000001\""))
            assertTrue(seenBody.contains("\"user_phone_number\":\"+919900000002\""))
            assertFalse("Must not send undocumented metadata key", seenBody.contains("\"metadata\""))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun coworkClientUsesBearerAndManagedAgentsOriginHeader() = runTest {
        var seenAuth = ""
        var seenOrigin = ""
        var seenSubKey: String? = null
        var seenPath = ""
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val baseUrl = "http://127.0.0.1:${server.address.port}"

        server.createContext("/v1/agents") { ex ->
            seenPath = ex.requestURI.path
            seenAuth = ex.requestHeaders.getFirst("Authorization").orEmpty()
            seenOrigin = ex.requestHeaders.getFirst("X-Panja-Origin").orEmpty()
            seenSubKey = ex.requestHeaders.getFirst("api-subscription-key")
            val resp = """{"run_id":"run-77","output":"Key findings summary."}"""
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, resp.toByteArray().size.toLong())
            ex.responseBody.use { it.write(resp.toByteArray()) }
        }
        server.start()

        try {
            val client = CoworkClient(baseUrl = baseUrl)

            val blankKey = client.run("", "agent-1", "Research AI")
            assertTrue(blankKey is AppResult.Failure && blankKey.error == AppError.MissingKey)

            val blankAgent = client.run("cw-key", "", "Research AI")
            assertTrue(blankAgent is AppResult.Failure && blankAgent.error is AppError.BadRequest)

            val result = client.run("cw-key", "agent-1", "Research Sarvam models")
            assertTrue(result is AppResult.Success)
            val value = (result as AppResult.Success).value
            assertEquals("run-77", value.runId)
            assertEquals("Key findings summary.", value.summary)
            assertEquals("/v1/agents/agent-1/runs", seenPath)
            assertEquals("Bearer cw-key", seenAuth)
            assertEquals("managed_agents", seenOrigin)
            assertNull("Must NOT send api-subscription-key to Cowork", seenSubKey)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun phaseFToolsAndPermissionsStayOptInAndOnlineOnly() {
        assertFalse(OfflineToolAllowlist.isAllowed("call_me"))
        assertFalse(OfflineToolAllowlist.isAllowed("deep_research"))
        assertFalse(OfflineToolAllowlist.isAllowed("dub_media"))
        assertFalse(OfflineToolAllowlist.isAllowed("translate_text"))
        assertFalse(OfflineToolAllowlist.isAllowed("translate_document"))

        assertTrue(TaskType.entries.contains(TaskType.CALL))
        assertTrue(TaskType.entries.contains(TaskType.WORK))

        val servicePerms = ToolPermissions.all.filter {
            it.id in setOf(
                ToolPermissions.TRANSLATE_TEXT,
                ToolPermissions.CONTENT_DUB,
                ToolPermissions.VOICE_AGENTS_CALL,
                ToolPermissions.WORK_RESEARCH,
            )
        }
        assertEquals(4, servicePerms.size)
        assertTrue(servicePerms.none { it.defaultOn })
    }
}
