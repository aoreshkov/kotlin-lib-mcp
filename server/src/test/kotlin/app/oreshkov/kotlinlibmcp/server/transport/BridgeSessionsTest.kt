package app.oreshkov.kotlinlibmcp.server.transport

import app.oreshkov.kotlinlibmcp.server.FakeTransport
import app.oreshkov.kotlinlibmcp.server.onEachSession
import app.oreshkov.kotlinlibmcp.server.tasks.installTaskHandlersOnEverySession
import app.oreshkov.ktmcpx.isKtMcpxSession
import app.oreshkov.ktmcpx.testing.withModernStdioClient
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * The bridge runs every 2026-07-28 request in a short-lived SDK session of our `Server`, so
 * `onConnect` fires for it like for any client. Legacy task handlers key their records by the
 * session's id, which dies with the request, so they must stay off those sessions; the completion
 * handler must not (see `DualEraStdioTest.completionsAnswerOnTheModernPath`).
 */
class BridgeSessionsTest {

    /** What a sweep saw for one session, after the task handlers' own sweep had run. */
    private data class Seen(val bridge: Boolean, val legacyTaskHandlers: Boolean)

    @Test
    fun legacyTaskHandlersGoOnLegacySessionsOnly() = runBlocking {
        SeededServer(tasks = true).use { fixture ->
            val server = fixture.handle.server
            server.installTaskHandlersOnEverySession(fixture.handle.taskStore!!)
            // Registered second, so on each onConnect it sweeps after the task handlers did. Reading
            // isKtMcpxSession here is also the proof that it is already true when onConnect fires.
            val seen = CopyOnWriteArrayList<Seen>()
            server.onEachSession { session ->
                seen += Seen(session.isKtMcpxSession, TASKS_GET in session.requestHandlers)
            }

            server.createSession(FakeTransport())
            withModernStdioClient(server, fixture.handle.bridge) { client -> client.listTools() }

            val legacy = seen.filterNot { it.bridge }
            val bridge = seen.filter { it.bridge }
            // The stdio client's own legacy session, plus the FakeTransport one.
            assertEquals(2, legacy.size, "$seen")
            assertTrue(legacy.all { it.legacyTaskHandlers }, "a legacy session lacks the task handlers: $seen")
            assertTrue(bridge.isNotEmpty(), "the modern request opened no bridge session: $seen")
            assertTrue(bridge.none { it.legacyTaskHandlers }, "a bridge session got the legacy task handlers: $seen")
        }
    }

    private companion object {
        const val TASKS_GET = "tasks/get"
    }
}
