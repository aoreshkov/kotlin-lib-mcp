package app.oreshkov.kotlinlibmcp.server.tasks

import app.oreshkov.kotlinlibmcp.model.LibraryCoordinate
import app.oreshkov.kotlinlibmcp.model.LibraryIndex
import app.oreshkov.kotlinlibmcp.model.PackageInfo
import app.oreshkov.kotlinlibmcp.server.modernBridge
import app.oreshkov.kotlinlibmcp.server.transport.ScriptedFetcher
import app.oreshkov.kotlinlibmcp.server.transport.TASKS_EXTENSION
import app.oreshkov.kotlinlibmcp.server.transport.WarmCache
import app.oreshkov.kotlinlibmcp.server.transport.elicitAnswer
import app.oreshkov.kotlinlibmcp.server.transport.fetchArgs
import app.oreshkov.kotlinlibmcp.server.transport.fetchServer
import app.oreshkov.kotlinlibmcp.server.transport.long
import app.oreshkov.kotlinlibmcp.server.transport.string
import app.oreshkov.kotlinlibmcp.server.UnusedCache
import app.oreshkov.kotlinlibmcp.core.LibraryCache
import app.oreshkov.ktmcpx.tasks.ModernTasks
import app.oreshkov.ktmcpx.testing.ModernTestClient
import app.oreshkov.ktmcpx.testing.withModernStdioClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * `fetch_library` as a 2026-07-28 task (kt-mcpx-tasks, behind `--tasks`), for a client that declares
 * the extension. The tool is `Optional`, so a fetch that ends inside the creation window (250 ms)
 * answers as usual and only a slow one becomes a task.
 */
class ModernTasksTest {

    private val coordinate = LibraryCoordinate("io.ktor", "ktor-client-core", "3.5.1")

    private fun withTasks(
        fetcher: ScriptedFetcher,
        cache: LibraryCache = UnusedCache,
        tasks: Boolean = true,
        block: suspend (ModernTestClient) -> Unit,
    ) = runBlocking {
        val server = fetchServer(fetcher, cache)
        withModernStdioClient(server, modernBridge(server, tasks = tasks)) { client ->
            block(ModernTestClient(client.transport, TASKS_EXTENSION))
        }
    }

    @Test
    fun aSlowFetchBecomesATaskThatCompletesWithTheSummary() {
        withTasks(ScriptedFetcher(onFetch = { delay(600.milliseconds) })) { client ->
            val created = client.callTool("fetch_library", fetchArgs(coordinate.toString()))
            assertEquals("task", created.string("resultType"), "$created")
            // The legacy limits: an hour's retention, a one-second poll.
            assertEquals(MAX_TTL_MS, created.long("ttlMs"))
            assertEquals(POLL_INTERVAL_MS, created.long("pollIntervalMs"))

            val done = withTimeout(10.seconds) { client.awaitTask(created.string("taskId")!!) }
            assertEquals("completed", done.string("status"), "$done")
            val result = done.getValue("result").jsonObject
            assertFalse(result["isError"]?.jsonPrimitive?.content == "true", "$result")
            val summary = result.getValue("structuredContent").jsonObject
            assertEquals(1, summary.long("packageCount"), "$result")
            assertEquals(coordinate.version, summary.getValue("coordinate").jsonObject.string("version"), "$result")
        }
    }

    @Test
    fun aCachedFetchAnswersWithoutATask() {
        val cache = WarmCache(LibraryIndex(coordinate, packages = listOf(PackageInfo("p", 1)), fetchedAt = Instant.fromEpochSeconds(0)))
        val fetcher = ScriptedFetcher()
        withTasks(fetcher, cache) { client ->
            val result = client.callTool("fetch_library", fetchArgs(coordinate.toString()))
            assertEquals("complete", result.string("resultType"), "$result")
            assertEquals(emptyList(), fetcher.fetched)
        }
    }

    /** `tasks/cancel` must reach the download itself, which is why handlers let cancellation through. */
    @Test
    fun cancellingTheTaskStopsTheDownload() {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val fetcher = ScriptedFetcher(onFetch = {
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                stopped.complete(Unit)
            }
        })
        withTasks(fetcher) { client ->
            val created = client.callTool("fetch_library", fetchArgs(coordinate.toString()))
            val taskId = assertNotNull(created.string("taskId"), "$created")
            withTimeout(10.seconds) { started.await() }

            client.cancelTask(taskId)

            withTimeout(10.seconds) { stopped.await() }
            assertEquals("cancelled", client.getTask(taskId).string("status"))
        }
    }

    /**
     * A version-less fetch whose catalog read outlasts the creation window asks its question as a
     * task: the task goes `input_required`, and `tasks/update` answers it.
     */
    @Test
    fun aQuestionAskedAfterTheWindowIsAnsweredWithTasksUpdate() {
        val fetcher = ScriptedFetcher(catalogDelay = 500.milliseconds)
        withTasks(fetcher) { client ->
            val created = client.callTool("fetch_library", fetchArgs("io.ktor:ktor-client-core"))
            assertEquals("task", created.string("resultType"), "$created")
            val taskId = created.string("taskId")!!

            val waiting = withTimeout(10.seconds) { client.awaitTask(taskId) }
            assertEquals("input_required", waiting.string("status"), "$waiting")
            val key = (waiting.getValue("inputRequests") as JsonObject).keys.single()
            client.updateTask(taskId, mapOf(key to elicitAnswer("accept", "3.5.0")))

            val done = withTimeout(10.seconds) { client.awaitTask(taskId) }
            assertEquals("completed", done.string("status"), "$done")
            assertEquals(listOf(coordinate.copy(version = "3.5.0")), fetcher.fetched)
        }
    }

    /** Inside the window the question still goes out through MRTR, as without tasks. */
    @Test
    fun aQuestionAskedInsideTheWindowGoesThroughMrtr() {
        withTasks(ScriptedFetcher()) { client ->
            val result = client.callTool("fetch_library", fetchArgs("io.ktor:ktor-client-core"))
            assertEquals("input_required", result.string("resultType"), "$result")
        }
    }

    /** Without `--tasks` nothing advertises the extension, and declaring it changes nothing. */
    @Test
    fun withoutTheFlagASlowFetchIsAPlainResult() {
        withTasks(ScriptedFetcher(onFetch = { delay(400.milliseconds) }), tasks = false) { client ->
            val extensions = (client.discover()["capabilities"] as JsonObject)["extensions"] as? JsonObject
            assertFalse(extensions?.containsKey(ModernTasks.EXTENSION_ID) == true, "$extensions")

            val result = client.callTool("fetch_library", fetchArgs(coordinate.toString()))
            assertEquals("complete", result.string("resultType"), "$result")
            assertTrue("taskId" !in result, "$result")
        }
    }
}
