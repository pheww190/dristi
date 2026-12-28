package com.dristi.app

import com.dristi.app.data.routing.PrismRouter
import com.dristi.app.domain.routing.DeviceDomain
import com.dristi.app.domain.routing.RouteDecision
import com.dristi.app.domain.routing.RouteIntent
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissionGate
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolRegistry
import com.dristi.app.domain.tools.ToolResult
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PrismRouterTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val capturedBody = AtomicReference<String>("")
    private val capturedAuth = AtomicReference<String?>()

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        baseUrl = "http://127.0.0.1:${server.address.port}"

        server.createContext("/v2/systemone") { ex ->
            capturedAuth.set(ex.requestHeaders.getFirst("api-subscription-key"))
            val body = ex.requestBody.readBytes().decodeToString()
            capturedBody.set(body)

            val resp = when {
                body.contains("set an alarm") -> """
                    {
                      "answers": {
                        "intent": {
                          "choice": "DEVICE_ACTION",
                          "probabilities": {"DEVICE_ACTION": 0.92, "CHAT": 0.08},
                          "confidence": 0.99
                        },
                        "device_domain": {
                          "choice": "CLOCK",
                          "probabilities": {"CLOCK": 0.95, "ALL": 0.05}
                        }
                      },
                      "usage": {"input_tokens": 42}
                    }
                """.trimIndent()
                body.contains("low confidence") -> """
                    {
                      "answers": {
                        "intent": {
                          "choice": "DEVICE_ACTION",
                          "probabilities": {"DEVICE_ACTION": 0.31, "CHAT": 0.69},
                          "confidence": 0.85
                        }
                      }
                    }
                """.trimIndent()
                body.contains("what is photosynthesis") -> """
                    {
                      "answers": {
                        "intent": {
                          "choice": "CHAT",
                          "probabilities": {"CHAT": 0.97, "DEVICE_ACTION": 0.03}
                        }
                      }
                    }
                """.trimIndent()
                body.contains("recite this verse") || body.contains("transcribe this audio") -> """
                    {
                      "answers": {
                        "intent": {
                          "choice": "AUDIO",
                          "probabilities": {"AUDIO": 0.94, "CHAT": 0.06}
                        }
                      }
                    }
                """.trimIndent()
                body.contains("what is on my camera") -> """
                    {
                      "answers": {
                        "intent": {
                          "choice": "VISION",
                          "probabilities": {"VISION": 0.95, "CHAT": 0.05}
                        }
                      }
                    }
                """.trimIndent()
                else -> {
                    val err = """{"error":"server_error"}""".toByteArray()
                    ex.sendResponseHeaders(500, err.size.toLong())
                    ex.responseBody.use { it.write(err) }
                    return@createContext
                }
            }
            val bytes = resp.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `alarm request sends strict Prism payload and picks CLOCK domain`() = runTest {
        val router = PrismRouter(
            apiKeyProvider = { "test-key" },
            baseUrl = baseUrl,
        )
        val decision = router.route("set an alarm for 7am")

        assertFalse(decision.usedFallback)
        assertEquals(RouteIntent.DEVICE_ACTION, decision.intent)
        assertEquals(DeviceDomain.CLOCK, decision.deviceDomain)
        assertEquals(0.92, decision.probability, 0.001)
        assertEquals("test-key", capturedAuth.get())

        val sent = Json.parseToJsonElement(capturedBody.get()).jsonObject
        assertEquals("sarvam-prism", sent["model"]?.jsonPrimitive?.content)
        // Verify refused fields are never sent.
        assertFalse(sent.containsKey("temperature"))
        assertFalse(sent.containsKey("max_tokens"))
        assertFalse(sent.containsKey("stream"))
        assertFalse(sent.containsKey("images"))
    }

    @Test
    fun `low raw probability falls back even when rescaled confidence is high`() = runTest {
        val router = PrismRouter(
            apiKeyProvider = { "test-key" },
            baseUrl = baseUrl,
            minProbability = 0.50,
        )
        val decision = router.route("low confidence prompt")
        assertTrue(decision.usedFallback)
    }

    @Test
    fun `server error or disabled router falls back cleanly`() = runTest {
        val failing = PrismRouter(apiKeyProvider = { "test-key" }, baseUrl = baseUrl)
        assertTrue(failing.route("trigger 500").usedFallback)

        val disabled = PrismRouter(
            apiKeyProvider = { "test-key" },
            enabledProvider = { false },
            baseUrl = baseUrl,
        )
        assertTrue(disabled.route("set an alarm for 7am").usedFallback)
    }

    @Test
    fun `schema filtering narrows alarm to clock tools, chat to empty, and keeps voice tools in Lively`() {
        val registry = ToolRegistry(
            tools = listOf(
                fakeTool("set_alarm"),
                fakeTool("get_device_time"),
                fakeTool("create_note"),
                fakeTool("set_voice_language"),
                fakeTool("get_voice_state"),
            ),
            permissionGate = object : ToolPermissionGate {
                override suspend fun isEnabled(permissionId: String) = true
            },
        )

        val clockSchemas = registry.schemasForDecision(
            RouteDecision(RouteIntent.DEVICE_ACTION, 0.92, DeviceDomain.CLOCK),
            alwaysIncludeVoiceTools = false,
        )
        val clockNames = clockSchemas.map {
            it["function"]!!.jsonObject["name"]!!.jsonPrimitive.content
        }.toSet()
        assertEquals(setOf("set_alarm", "get_device_time"), clockNames)

        val chatSchemas = registry.schemasForDecision(
            RouteDecision(RouteIntent.CHAT, 0.97),
            alwaysIncludeVoiceTools = false,
        )
        val chatNames = chatSchemas.map {
            it["function"]!!.jsonObject["name"]!!.jsonPrimitive.content
        }.toSet()
        // D1: CHAT intent keeps the small always-on core tool set (get_device_time / chat_internals).
        assertEquals(setOf("get_device_time"), chatNames)

        val livelyChatSchemas = registry.schemasForDecision(
            RouteDecision(RouteIntent.CHAT, 0.97),
            alwaysIncludeVoiceTools = true,
        )
        val livelyNames = livelyChatSchemas.map {
            it["function"]!!.jsonObject["name"]!!.jsonPrimitive.content
        }.toSet()
        assertEquals(setOf("get_device_time", "set_voice_language", "get_voice_state"), livelyNames)

        val fallbackSchemas = registry.schemasForDecision(RouteDecision.FALLBACK)
        assertEquals(5, fallbackSchemas.size)
    }

    @Test
    fun `plan enriches CHAT with vision, audio, and model hints from TurnContext`() = runTest {
        val router = PrismRouter(apiKeyProvider = { "test-key" }, baseUrl = baseUrl)

        val visionPlan = router.plan(
            com.dristi.app.domain.routing.TurnContext(
                text = "what is photosynthesis",
                modality = com.dristi.app.domain.routing.TurnModality.VOICE,
                visualSource = com.dristi.app.domain.vision.VisualSource.SCREEN,
                lastVisionAnswer = "A slide showing plant cells.",
                recentTurns = listOf("User: Look at my screen"),
                ttsSpeaker = "shubh",
            ),
        )
        assertTrue(visionPlan.extraToolNames.containsAll(setOf("see", "read_text", "translate_text")))
        assertEquals("glm5.3-flash", visionPlan.models.visionModel)
        assertEquals(PrismRouter.PROVIDER_MAYURA, visionPlan.models.translationProvider)
        assertEquals("shubh", visionPlan.models.ttsVoice)

        val speakPlan = router.plan(
            com.dristi.app.domain.routing.TurnContext(text = "recite this verse"),
        )
        assertEquals(RouteIntent.AUDIO, speakPlan.decision.intent)
        assertTrue("speak" in speakPlan.extraToolNames)

        val transcribePlan = router.plan(
            com.dristi.app.domain.routing.TurnContext(text = "transcribe this audio"),
        )
        assertEquals(RouteIntent.AUDIO, transcribePlan.decision.intent)
        assertTrue("transcribe" in transcribePlan.extraToolNames)

        val cameraPlan = router.plan(
            com.dristi.app.domain.routing.TurnContext(
                text = "what is on my camera",
                visualSource = com.dristi.app.domain.vision.VisualSource.CAMERA,
            ),
        )
        assertEquals(RouteIntent.VISION, cameraPlan.decision.intent)
        assertEquals("gemma4", cameraPlan.models.visionModel)
        assertTrue(cameraPlan.extraToolNames.containsAll(setOf("see", "read_text", "translate_text")))
    }

    private fun fakeTool(toolName: String): Tool = object : Tool {
        override val name = toolName
        override val description = "Fake $toolName"
        override val params = JsonObject(emptyMap())
        override val permissionId = ToolPermissions.NONE
        override val permission: String? = null
        override val specialAccess = com.dristi.app.domain.tools.SpecialAccess.NONE
        override val stateChanging = false
        override suspend fun execute(args: JsonObject) = ToolResult.Success("ok")
    }
}
