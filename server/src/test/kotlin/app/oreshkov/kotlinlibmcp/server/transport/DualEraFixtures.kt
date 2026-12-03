package app.oreshkov.kotlinlibmcp.server.transport

import app.oreshkov.kotlinlibmcp.cache.OnDiskLibraryCache
import app.oreshkov.kotlinlibmcp.model.LibraryCoordinate
import app.oreshkov.kotlinlibmcp.model.LibraryIndex
import app.oreshkov.kotlinlibmcp.model.PackageInfo
import app.oreshkov.kotlinlibmcp.server.HTTP_TRANSPORT
import app.oreshkov.kotlinlibmcp.server.McpServerFactory
import app.oreshkov.kotlinlibmcp.server.McpServerHandle
import app.oreshkov.kotlinlibmcp.server.STDIO_TRANSPORT
import app.oreshkov.kotlinlibmcp.server.ServerConfig
import app.oreshkov.ktmcpx.tasks.ModernTasks
import app.oreshkov.ktmcpx.testing.ModernTestClient
import app.oreshkov.ktmcpx.testing.ToolProbe
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import java.nio.file.Files
import java.nio.file.Path
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** The one library the fixture cache holds, so its tools answer without any network. */
internal val SEEDED: LibraryCoordinate = LibraryCoordinate("com.example", "demo", "1.0.0")

internal fun coordinateArgs(coordinate: LibraryCoordinate = SEEDED): JsonObject =
    buildJsonObject { put("coordinate", coordinate.toString()) }

/** A tool call that succeeds offline: `list_packages` reads only the cache. */
internal val OFFLINE_PROBE: ToolProbe = ToolProbe("list_packages", coordinateArgs())

/**
 * The production server — [McpServerFactory], its bridge, its task store — over a temporary cache
 * that already holds [SEEDED]'s index.
 */
internal class SeededServer(tasks: Boolean = false, transport: String = HTTP_TRANSPORT) : AutoCloseable {
    private val root: Path = Files.createTempDirectory("dual-era")
    val handle: McpServerHandle

    init {
        val cacheDir = root.resolve("cache")
        runBlocking {
            OnDiskLibraryCache(cacheDir).putIndex(
                LibraryIndex(
                    coordinate = SEEDED,
                    packages = listOf(PackageInfo("com.example.demo", 1)),
                    fetchedAt = Instant.fromEpochSeconds(0),
                ),
            )
        }
        handle = McpServerFactory.create(ServerConfig(cacheDir = cacheDir, tasks = tasks, transport = transport))
    }

    override fun close() {
        handle.close()
        root.toFile().deleteRecursively()
    }

    companion object {
        fun stdio(tasks: Boolean = false): SeededServer = SeededServer(tasks, STDIO_TRANSPORT)
    }
}

/** Serves [server] over HTTP on an ephemeral loopback port and runs [block] with that port. */
internal fun <T> serving(server: SeededServer, block: suspend (port: Int) -> T): T {
    val engine = createHttpEngine(server.handle.server, server.handle.bridge, port = 0)
    engine.start(wait = false)
    try {
        return runBlocking { block(engine.engine.resolvedConnectors().first().port) }
    } finally {
        engine.stop(gracePeriodMillis = 0, timeoutMillis = 2_000)
    }
}

internal fun cioClient(): HttpClient = HttpClient(CIO) { expectSuccess = false }

/** A 2026-07-28 client for `/mcp` on [port]. */
internal fun modernHttpClient(
    http: HttpClient,
    port: Int,
    clientCapabilities: JsonObject = JsonObject(emptyMap()),
): ModernTestClient = ModernTestClient(http, "http://127.0.0.1:$port/mcp", clientCapabilities)

/** Client capabilities declaring form-mode elicitation. */
internal val FORM_ELICITATION: JsonObject = buildJsonObject {
    put("elicitation", buildJsonObject { put("form", JsonObject(emptyMap())) })
}

/** Client capabilities declaring the Tasks extension (and form-mode elicitation). */
internal val TASKS_EXTENSION: JsonObject = buildJsonObject {
    put("elicitation", buildJsonObject { put("form", JsonObject(emptyMap())) })
    put("extensions", buildJsonObject { put(ModernTasks.EXTENSION_ID, JsonObject(emptyMap())) })
}

/** `tools/call` params for [name] with [arguments]. */
internal fun toolCall(name: String, arguments: JsonObject = JsonObject(emptyMap())): JsonObject = buildJsonObject {
    put("name", name)
    put("arguments", arguments)
}

internal fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
