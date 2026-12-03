package app.oreshkov.kotlinlibmcp.server.transport

import app.oreshkov.kotlinlibmcp.server.tasks.TaskStore
import app.oreshkov.kotlinlibmcp.server.tasks.registerTaskHandlers
import app.oreshkov.ktmcpx.ModernBridge
import app.oreshkov.ktmcpx.stdio.serveDualEraStdio
import io.modelcontextprotocol.kotlin.sdk.server.Server

/**
 * Runs [server] over stdio and suspends until the client disconnects (EOF on stdin). stdout is
 * the protocol channel — nothing else may write to it (logging goes to stderr via `logback.xml`,
 * and `routeKermitToSlf4j()` has already silenced kotlin-logging's stdout banner).
 *
 * Both protocol revisions share the stream, line by line (kt-mcpx's `serveDualEraStdio`): a
 * 2026-07-28 request goes to [bridge], and everything else (`initialize`, 2025-11-25 requests, the
 * client's answers to our requests) to one long-lived SDK session, as `StdioServerTransport` served it.
 * Unlike that transport, a line that is not JSON-RPC is answered with -32700 or -32600 rather than
 * dropped, and a line over 4 MiB is refused unread. At EOF it closes [bridge], which the handle's
 * `close()` then closes again, harmlessly.
 *
 * When [taskStore] is non-null (`--tasks`), legacy task-augmented `tools/call` is installed on that
 * legacy session before the first line is read: this transport has the session object, whereas the
 * HTTP transport delegates session creation to the SDK. 2026-07-28 tasks are [bridge]'s own.
 *
 * Since kotlin-sdk 0.15.0 `Protocol` dispatches inbound requests concurrently once
 * `notifications/initialized` has arrived, so a handler that makes a server-to-client request (an
 * `elicitation/create`) no longer blocks the read loop that has to deliver the answer. Before 0.15.0
 * that required a local decorator around this transport — see `.claude/rules/mcp-server.md`.
 */
suspend fun runStdioServer(server: Server, bridge: ModernBridge, taskStore: TaskStore? = null) {
    serveDualEraStdio(server, bridge) { legacy ->
        // createSession has installed the SDK's own tools/call handler, which this replaces, and no
        // line has been read yet.
        taskStore?.let { legacy.registerTaskHandlers(server, it) }
    }
}
