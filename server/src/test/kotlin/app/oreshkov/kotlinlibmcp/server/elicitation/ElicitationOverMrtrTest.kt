package app.oreshkov.kotlinlibmcp.server.elicitation

import app.oreshkov.kotlinlibmcp.model.LibraryCoordinate
import app.oreshkov.kotlinlibmcp.server.modernBridge
import app.oreshkov.kotlinlibmcp.server.transport.FORM_ELICITATION
import app.oreshkov.kotlinlibmcp.server.transport.ScriptedFetcher
import app.oreshkov.kotlinlibmcp.server.transport.elicitAnswer
import app.oreshkov.kotlinlibmcp.server.transport.fetchArgs
import app.oreshkov.kotlinlibmcp.server.transport.fetchServer
import app.oreshkov.kotlinlibmcp.server.transport.string
import app.oreshkov.kotlinlibmcp.server.transport.toolCall
import app.oreshkov.ktmcpx.testing.ModernTestClient
import app.oreshkov.ktmcpx.testing.withModernStdioClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The version picker over 2026-07-28's MRTR (`input_required` + a retry), with `VersionElicitation.kt`
 * unchanged: the bridge turns its `createElicitation` into an input request, and the retry answers it.
 *
 * Round 1 must come back `input_required`, and not as the silent latest-stable fetch. `ask()` falls
 * back to that default on any exception, so a bridge that refused the question would otherwise pass
 * every test below that only looks at the fetched version.
 */
class ElicitationOverMrtrTest {

    private val versionLess = "io.ktor:ktor-client-core"

    private fun coordinate(version: String) = LibraryCoordinate("io.ktor", "ktor-client-core", version)

    /** Round 1, checked, then round 2 with [answer]; returns round 2's result. */
    private suspend fun ModernTestClient.pick(answer: JsonObject): JsonObject {
        val round1 = send("tools/call", toolCall("fetch_library", fetchArgs(versionLess))).resultOrThrow()
        assertEquals("input_required", round1.string("resultType"), "round 1: $round1")
        val (key, question) = (round1["inputRequests"] as JsonObject).entries.single()
        val request = question.jsonObject
        assertEquals("elicitation/create", request.string("method"))
        val schema = request.getValue("params").jsonObject.getValue("requestedSchema").jsonObject
        assertTrue("version" in schema.getValue("properties").jsonObject, "not the version form: $request")

        return send("tools/call", retry(key, answer, round1.getValue("requestState"))).resultOrThrow()
    }

    private fun retry(key: String, answer: JsonObject, requestState: JsonElement) = buildJsonObject {
        put("name", "fetch_library")
        put("arguments", fetchArgs(versionLess))
        put("inputResponses", buildJsonObject { put(key, answer) })
        put("requestState", requestState)
    }

    private fun withPicker(fetcher: ScriptedFetcher, block: suspend (ModernTestClient) -> Unit) = runBlocking {
        val server = fetchServer(fetcher)
        withModernStdioClient(server, modernBridge(server)) { client ->
            block(ModernTestClient(client.transport, FORM_ELICITATION))
        }
    }

    @Test
    fun acceptFetchesTheChosenVersion() {
        val fetcher = ScriptedFetcher()
        withPicker(fetcher) { client ->
            val result = client.pick(elicitAnswer("accept", "3.5.0"))
            assertEquals("complete", result.string("resultType"), "$result")
            assertEquals(listOf(coordinate("3.5.0")), fetcher.fetched)
        }
    }

    @Test
    fun declineFetchesTheLatestStable() {
        val fetcher = ScriptedFetcher()
        withPicker(fetcher) { client ->
            client.pick(elicitAnswer("decline"))
            assertEquals(listOf(coordinate("3.5.1")), fetcher.fetched)
        }
    }

    @Test
    fun cancelFetchesNothingAndIsAToolError() {
        val fetcher = ScriptedFetcher()
        withPicker(fetcher) { client ->
            val result = client.pick(elicitAnswer("cancel"))
            assertEquals("true", result["isError"]?.jsonPrimitive?.content, "$result")
            assertEquals(emptyList(), fetcher.fetched)
        }
    }

    /** The retry carries the answer, so `selectedVersion` must still refuse a value never offered. */
    @Test
    fun anUnofferedVersionInTheRetryFallsBackToLatestStable() {
        val fetcher = ScriptedFetcher()
        withPicker(fetcher) { client ->
            client.pick(elicitAnswer("accept", "../../../etc"))
            assertEquals(listOf(coordinate("3.5.1")), fetcher.fetched)
        }
    }

    /** url-mode only: never answered with a form, so no input round, just the silent default. */
    @Test
    fun aUrlOnlyClientGetsNoQuestion() = runBlocking {
        val fetcher = ScriptedFetcher()
        val server = fetchServer(fetcher)
        withModernStdioClient(server, modernBridge(server)) { stdio ->
            val urlOnly = buildJsonObject { put("elicitation", buildJsonObject { put("url", JsonObject(emptyMap())) }) }
            val result = ModernTestClient(stdio.transport, urlOnly).callTool("fetch_library", fetchArgs(versionLess))
            assertEquals("complete", result.string("resultType"), "$result")
            assertEquals(listOf(coordinate("3.5.1")), fetcher.fetched)
        }
    }
}
