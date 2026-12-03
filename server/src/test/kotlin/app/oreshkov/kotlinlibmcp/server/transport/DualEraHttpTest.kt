package app.oreshkov.kotlinlibmcp.server.transport

import app.oreshkov.kotlinlibmcp.server.resources.libraryIndexUri
import app.oreshkov.ktmcpx.tasks.ModernTasks
import app.oreshkov.ktmcpx.testing.ModernContract
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration as JavaDuration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Both protocol revisions on the one `/mcp` endpoint of the production server: 2026-07-28 through
 * kt-mcpx's bridge, 2025-11-25 through the SDK, side by side.
 */
class DualEraHttpTest {

    private val legacyHttp = HttpClient.newHttpClient()

    @Test
    fun theModernContractHoldsOnMcp() {
        SeededServer().use { server ->
            serving(server) { port ->
                cioClient().use { http -> ModernContract.verify(modernHttpClient(http, port), OFFLINE_PROBE).assertPassed() }
            }
        }
    }

    /** With `--tasks`, discover advertises the extension, and the contract kit checks its negotiation too. */
    @Test
    fun theModernContractHoldsWithTasks() {
        SeededServer(tasks = true).use { server ->
            serving(server) { port ->
                cioClient().use { http ->
                    ModernContract.verify(modernHttpClient(http, port, TASKS_EXTENSION), OFFLINE_PROBE).assertPassed()
                }
            }
        }
    }

    @Test
    fun theTasksExtensionIsAdvertisedOnlyWithTheFlag() {
        for (tasks in listOf(false, true)) {
            SeededServer(tasks = tasks).use { server ->
                serving(server) { port ->
                    val discover = cioClient().use { http -> modernHttpClient(http, port).discover() }
                    val extensions = (discover["capabilities"] as? JsonObject)?.get("extensions") as? JsonObject
                    assertEquals(tasks, extensions?.containsKey(ModernTasks.EXTENSION_ID) == true, "tasks=$tasks: $discover")
                    // The legacy capability belongs to the legacy era; the bridge never advertises it.
                    assertNull((discover["capabilities"] as JsonObject)["tasks"], "tasks=$tasks: $discover")
                }
            }
        }
    }

    /**
     * Same tools in both eras: the bridge forwards to the very same `Server`. The only difference the
     * bridge makes is dropping `execution` (the legacy task hint) from `tools/list`.
     */
    @Test
    fun bothRevisionsListTheSameTools() {
        SeededServer(tasks = true).use { server ->
            serving(server) { port ->
                val modern = cioClient().use { http -> tools(modernHttpClient(http, port).listTools()) }
                val session = legacyInitialize(port)
                val legacy = tools(legacyRequest(port, session, "tools/list").getValue("result").jsonObject)

                assertEquals(legacy.keys.toList(), modern.keys.toList(), "same tools, same order")
                assertNotNull(legacy.getValue("fetch_library")["execution"], "the legacy era keeps the task hint")
                assertEquals(legacy.mapValues { JsonObject(it.value - "execution") }, modern)
            }
        }
    }

    /**
     * The caching hints are claims a client may act on, so each must be true: the lists fixed at
     * startup for an hour, while `resources/list` grows with every fetch and `resources/read` reads a
     * cache a re-fetch rewrites.
     */
    @Test
    fun cachingHintsMatchWhatCanChange() {
        SeededServer().use { server ->
            serving(server) { port ->
                cioClient().use { http ->
                    val client = modernHttpClient(http, port)
                    val hour = 1.hours.inWholeMilliseconds
                    assertEquals(hour, client.discover().long("ttlMs"))
                    assertEquals(hour, client.listTools().long("ttlMs"))
                    assertEquals(hour, client.request("prompts/list").long("ttlMs"))
                    assertEquals(hour, client.request("resources/templates/list").long("ttlMs"))
                    assertEquals(0, client.request("resources/list").long("ttlMs"))
                    val read = client.request("resources/read", buildJsonObject { put("uri", libraryIndexUri(SEEDED)) })
                    assertEquals(0, read.long("ttlMs"))
                }
            }
        }
    }

    @Test
    fun legacyInitializeGetAndDeleteStillReachTheSdk() {
        SeededServer().use { server ->
            serving(server) { port ->
                val session = legacyInitialize(port)
                val get = HttpRequest.newBuilder(URI("http://127.0.0.1:$port/mcp"))
                    .timeout(JavaDuration.ofSeconds(30))
                    .header("Accept", "text/event-stream")
                    .header("Mcp-Session-Id", session)
                    .header("MCP-Protocol-Version", LEGACY_VERSION)
                    .GET()
                    .build()
                // An SSE stream never ends on its own: take the status off the headers and hang up.
                legacyHttp.send(get, HttpResponse.BodyHandlers.ofInputStream()).let { response ->
                    response.body().close()
                    assertEquals(200, response.statusCode())
                }
                val delete = HttpRequest.newBuilder(URI("http://127.0.0.1:$port/mcp"))
                    .timeout(JavaDuration.ofSeconds(30))
                    .header("Mcp-Session-Id", session)
                    .header("MCP-Protocol-Version", LEGACY_VERSION)
                    .DELETE()
                    .build()
                assertEquals(200, legacyHttp.send(delete, HttpResponse.BodyHandlers.discarding()).statusCode())
            }
        }
    }

    /** The SDK's Host check covers the modern route too, because both are mounted on `/mcp`. */
    @Test
    fun aModernRequestWithAForeignHostIsRefused() {
        SeededServer().use { server ->
            serving(server) { port ->
                val request = HttpRequest.newBuilder(URI("http://127.0.0.1:$port/mcp"))
                    .timeout(JavaDuration.ofSeconds(30))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json, text/event-stream")
                    .header("MCP-Protocol-Version", "2026-07-28")
                    .header("Mcp-Method", "server/discover")
                    .header("Origin", "http://evil.example")
                    .POST(HttpRequest.BodyPublishers.ofString("""{"jsonrpc":"2.0","id":1,"method":"server/discover","params":{}}"""))
                    .build()
                val response = legacyHttp.send(request, HttpResponse.BodyHandlers.ofString())
                assertEquals(403, response.statusCode(), "a foreign Origin reached the bridge: ${response.body()}")
            }
        }
    }

    private fun legacyPost(port: Int, body: String, session: String? = null): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("http://127.0.0.1:$port/mcp"))
            .timeout(JavaDuration.ofSeconds(30))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .apply {
                if (session != null) {
                    header("Mcp-Session-Id", session)
                    header("MCP-Protocol-Version", LEGACY_VERSION)
                }
            }
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        return legacyHttp.send(request, HttpResponse.BodyHandlers.ofString())
    }

    /** A completed 2025-11-25 handshake; returns the session id. */
    private fun legacyInitialize(port: Int): String {
        val response = legacyPost(port, LEGACY_INITIALIZE)
        assertEquals(200, response.statusCode(), response.body())
        val session = assertNotNull(response.headers().firstValue("Mcp-Session-Id").orElse(null))
        assertEquals(202, legacyPost(port, """{"jsonrpc":"2.0","method":"notifications/initialized"}""", session).statusCode())
        return session
    }

    /** One legacy request; the SDK answers in JSON or as a one-event SSE stream. */
    private fun legacyRequest(port: Int, session: String, method: String): JsonObject {
        val response = legacyPost(port, """{"jsonrpc":"2.0","id":2,"method":"$method"}""", session)
        assertEquals(200, response.statusCode(), response.body())
        val body = response.body().lines().firstOrNull { it.startsWith("data:") }?.removePrefix("data:") ?: response.body()
        return Json.parseToJsonElement(body.trim()).jsonObject
    }

    /** Tool name → its definition, in wire order. */
    private fun tools(result: JsonObject): Map<String, JsonObject> =
        (result["tools"] as JsonArray).associate { tool -> tool.jsonObject.string("name")!! to tool.jsonObject }

    private companion object {
        const val LEGACY_VERSION = "2025-11-25"
        const val LEGACY_INITIALIZE = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"$LEGACY_VERSION",""" +
            """"capabilities":{},"clientInfo":{"name":"dual-era-test","version":"0"}}}"""
    }
}
