package app.oreshkov.kotlinlibmcp.server.transport

import app.oreshkov.kotlinlibmcp.server.tasks.registerTaskHandlers
import app.oreshkov.ktmcpx.testing.ModernContract
import app.oreshkov.ktmcpx.testing.ModernTestClient
import app.oreshkov.ktmcpx.testing.withModernStdioClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 2026-07-28 over stdio, through `serveDualEraStdio` exactly as `runStdioServer` calls it: the
 * production server, the legacy task handlers on the legacy session, and EOF ending the run.
 */
class DualEraStdioTest {

    @Test
    fun theModernContractHoldsOnStdio() = runBlocking {
        SeededServer.stdio().use { server ->
            withModernStdioClient(server.handle.server, server.handle.bridge) { client ->
                ModernContract.verify(client, OFFLINE_PROBE).assertPassed()
            }
        }
    }

    /**
     * With `--tasks`: the legacy session carries the legacy task handlers while modern requests get
     * the Tasks extension. When stdin ends, `serveDualEraStdio` closes the bridge, and the handle's
     * `close()` then closes it again, which must be harmless.
     */
    @Test
    fun withTasksTheContractHoldsAndEofThenCloseEndCleanly() {
        val server = SeededServer.stdio(tasks = true)
        runBlocking {
            withModernStdioClient(
                server.handle.server,
                server.handle.bridge,
                configureLegacySession = { legacy -> legacy.registerTaskHandlers(server.handle.server, server.handle.taskStore!!) },
            ) { client ->
                ModernContract.verify(ModernTestClient(client.transport, TASKS_EXTENSION), OFFLINE_PROBE).assertPassed()
            }
        }
        // Closes the already-closed bridge, then the task store: neither may throw.
        server.close()
    }

    /**
     * `completion/complete` has no SDK hook, so `onEachSession` installs it per session. A modern
     * request runs in a session the bridge opens for it, so this works only if that sweep reaches the
     * bridge's sessions too.
     */
    @Test
    fun completionsAnswerOnTheModernPath() = runBlocking {
        SeededServer.stdio().use { server ->
            withModernStdioClient(server.handle.server, server.handle.bridge) { client ->
                val result = client.request(
                    "completion/complete",
                    buildJsonObject {
                        put("ref", buildJsonObject {
                            put("type", "ref/prompt")
                            put("name", "explain_public_api")
                        })
                        put("argument", buildJsonObject {
                            put("name", "coordinate")
                            put("value", "com.ex")
                        })
                    },
                )
                val values = ((result["completion"] as JsonObject)["values"] as JsonArray).map { it.jsonPrimitive.content }
                assertEquals(listOf(SEEDED.toString()), values)
            }
        }
    }
}
