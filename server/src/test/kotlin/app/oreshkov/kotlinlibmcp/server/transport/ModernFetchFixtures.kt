package app.oreshkov.kotlinlibmcp.server.transport

import app.oreshkov.kotlinlibmcp.core.FetchResult
import app.oreshkov.kotlinlibmcp.core.LibraryCache
import app.oreshkov.kotlinlibmcp.core.MavenSourceFetcher
import app.oreshkov.kotlinlibmcp.core.SourceAnalyzer
import app.oreshkov.kotlinlibmcp.core.VersionCatalog
import app.oreshkov.kotlinlibmcp.model.DependencyNode
import app.oreshkov.kotlinlibmcp.model.LibraryCoordinate
import app.oreshkov.kotlinlibmcp.model.LibraryIndex
import app.oreshkov.kotlinlibmcp.model.PackageInfo
import app.oreshkov.kotlinlibmcp.server.LibraryService
import app.oreshkov.kotlinlibmcp.server.UnusedCache
import app.oreshkov.kotlinlibmcp.server.serverCapabilities
import app.oreshkov.kotlinlibmcp.server.serverInfo
import app.oreshkov.kotlinlibmcp.server.tools.registerFetchLibraryTool
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A realistic catalog: several stable releases, one newer pre-release, one older line. */
internal val KTOR_CATALOG = VersionCatalog(
    versions = listOf("3.4.0", "3.5.0", "3.5.1", "3.6.0-beta-1", "2.3.12"),
    release = "3.5.1",
    latest = "3.6.0-beta-1",
)

/**
 * A fetcher that serves [catalog] after [catalogDelay], records every download in [fetched], runs
 * [onFetch] (where a test makes a download slow, or blocks it), and then succeeds.
 */
internal class ScriptedFetcher(
    private val catalog: VersionCatalog = KTOR_CATALOG,
    private val catalogDelay: Duration = Duration.ZERO,
    private val onFetch: suspend (LibraryCoordinate) -> Unit = {},
) : MavenSourceFetcher {
    val fetched: MutableList<LibraryCoordinate> = CopyOnWriteArrayList()

    override suspend fun fetchVersionCatalog(group: String, artifact: String, repos: List<String>): VersionCatalog {
        delay(catalogDelay)
        return catalog
    }

    override suspend fun fetch(coordinate: LibraryCoordinate, repos: List<String>): FetchResult {
        fetched += coordinate
        onFetch(coordinate)
        return FetchResult(coordinate, resolvedTargets = emptyList(), downloadedJars = emptyList(), extractedDir = "unused")
    }

    override suspend fun resolveDependencies(coordinate: LibraryCoordinate, repos: List<String>, maxDepth: Int): DependencyNode =
        throw UnsupportedOperationException("not used")
}

/** Answers every analysis with a one-package index. */
internal object StubAnalyzer : SourceAnalyzer {
    override fun analyze(coordinate: LibraryCoordinate, sourceRoots: List<String>, classpathRoots: List<String>): LibraryIndex =
        LibraryIndex(coordinate, packages = listOf(PackageInfo("com.example.stub", 1)), fetchedAt = Instant.fromEpochSeconds(0))
}

/** A cache that already holds [index] and stores nothing else. */
internal class WarmCache(private val index: LibraryIndex) : LibraryCache {
    override suspend fun get(coordinate: LibraryCoordinate): LibraryIndex? = index.takeIf { it.coordinate == coordinate }
    override suspend fun putIndex(index: LibraryIndex) = Unit
    override suspend fun putSources(coordinate: LibraryCoordinate, extractedDir: String) = Unit
    override suspend fun list(): List<LibraryCoordinate> = listOf(index.coordinate)
    override suspend fun clear(coordinate: LibraryCoordinate) = Unit
    override suspend fun size(): Long = 0
}

/** A server with only `fetch_library`, over [fetcher] and [cache], introduced as the real one is. */
internal fun fetchServer(fetcher: MavenSourceFetcher, cache: LibraryCache = UnusedCache): Server {
    val server = Server(serverInfo(), ServerOptions(capabilities = serverCapabilities(forwardLogsToClient = false)))
    server.registerFetchLibraryTool(LibraryService(fetcher = fetcher, analyzer = StubAnalyzer, cache = cache))
    return server
}

/** `fetch_library` arguments for a coordinate given as text, version-less ones included. */
internal fun fetchArgs(coordinate: String): JsonObject = buildJsonObject { put("coordinate", coordinate) }

/** An elicitation answer, as a client sends it in `inputResponses` or `tasks/update`. */
internal fun elicitAnswer(action: String, version: String? = null): JsonObject = buildJsonObject {
    put("action", action)
    if (version != null) put("content", buildJsonObject { put("version", version) })
}
