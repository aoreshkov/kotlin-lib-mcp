package app.oreshkov.kotlinlibmcp.server.telemetry

import app.oreshkov.kotlinlibmcp.model.LibraryCoordinate
import app.oreshkov.kotlinlibmcp.model.LibraryIndex
import app.oreshkov.kotlinlibmcp.model.PackageInfo
import app.oreshkov.kotlinlibmcp.server.FakeConnection
import app.oreshkov.kotlinlibmcp.server.bridgeProtocolVersionOf
import app.oreshkov.kotlinlibmcp.server.modernBridge
import app.oreshkov.kotlinlibmcp.server.transport.ScriptedFetcher
import app.oreshkov.kotlinlibmcp.server.transport.WarmCache
import app.oreshkov.kotlinlibmcp.server.transport.fetchArgs
import app.oreshkov.kotlinlibmcp.server.transport.fetchServer
import app.oreshkov.kotlinlibmcp.server.transport.toolCall
import app.oreshkov.ktmcpx.testing.withModernStdioClient
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequestParams
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Spans of 2026-07-28 requests. The bridge runs each one in a session it opens for that request, so
 * its id names nothing a reader of the trace could follow: the span carries the protocol revision
 * instead. A legacy session keeps its id. The caller's `traceparent` reaches the handler through the
 * bridge, so the span joins the client's trace.
 */
class ModernSpanTest {

    private val exporter = InMemorySpanExporter.create()
    private lateinit var tracerProvider: SdkTracerProvider

    private val coordinate = LibraryCoordinate("io.ktor", "ktor-client-core", "3.5.1")
    private val warm = WarmCache(LibraryIndex(coordinate, packages = listOf(PackageInfo("p", 1)), fetchedAt = Instant.fromEpochSeconds(0)))

    @BeforeTest
    fun installTestTracer() {
        tracerProvider = SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(exporter)).build()
        Telemetry.tracer = tracerProvider.get("test")
    }

    @AfterTest
    fun restoreNoopTracer() {
        Telemetry.reset()
        tracerProvider.close()
        exporter.reset()
    }

    @Test
    fun aModernSpanNamesTheRevisionNotTheSyntheticSession() = runBlocking {
        val server = fetchServer(ScriptedFetcher(), warm)
        Telemetry.bridgeProtocolVersion = bridgeProtocolVersionOf(server)
        withModernStdioClient(server, modernBridge(server)) { client ->
            val meta = JsonObject(client.defaultMeta() + ("traceparent" to JsonPrimitive(TRACEPARENT)))
            client.send("tools/call", toolCall("fetch_library", fetchArgs(coordinate.toString())), meta = meta).resultOrThrow()
        }

        val span = exporter.finishedSpanItems.single { it.name == "tools/call fetch_library" }
        assertEquals("2026-07-28", span.attributes.get(PROTOCOL_VERSION))
        assertNull(span.attributes.get(SESSION_ID), "a synthetic session id reached the span")
        assertEquals(TRACE_ID, span.traceId, "the client's traceparent did not reach the handler")
    }

    @Test
    fun aLegacySpanKeepsItsSessionId() = runBlocking {
        val server = fetchServer(ScriptedFetcher(), warm)
        Telemetry.bridgeProtocolVersion = bridgeProtocolVersionOf(server)
        val request = CallToolRequest(CallToolRequestParams("fetch_library", fetchArgs(coordinate.toString())))
        server.tools.getValue("fetch_library").handler(FakeConnection("legacy-session"), request)

        val span = exporter.finishedSpanItems.single()
        assertEquals("legacy-session", span.attributes.get(SESSION_ID))
        assertNull(span.attributes.get(PROTOCOL_VERSION))
    }

    private companion object {
        const val TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736"
        const val TRACEPARENT = "00-$TRACE_ID-00f067aa0ba902b7-01"
        val SESSION_ID: AttributeKey<String> = AttributeKey.stringKey("mcp.session.id")
        val PROTOCOL_VERSION: AttributeKey<String> = AttributeKey.stringKey("mcp.protocol.version")
    }
}
