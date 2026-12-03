---
name: mcp-sdk-bump
description: Upgrade the MCP Kotlin SDK (`kotlin-sdk-server`) together with kt-mcpx, using the map of which upcoming SDK milestone touches which file here. Use when bumping `mcpKotlinSdk` or `ktMcpx`, when asked about MCP spec revision 2026-07-28 or retiring kt-mcpx, or when planning around an SDK release.
disable-model-invocation: true
argument-hint: "[target SDK version, e.g. 0.17.0]"
---

# Bump the MCP Kotlin SDK

## 1. Check where the SDK actually is

Look up the newest `io.modelcontextprotocol:kotlin-sdk-server` release and read the SDK's releases
and milestones on GitHub. Then read the new version's **sources and control flow**, not only its
release notes: 0.15.0's real breakage here was a classpath collision the notes could not mention
(`.claude/rules/classpath-shadowing.md`).

## 2. Where things stand

The SDK declares **2025-11-25** (`LATEST_PROTOCOL_VERSION`) and serves only that era. We serve
**2026-07-28 too, through kt-mcpx** (`app.oreshkov.ktmcpx`, `ktMcpx` in the catalog), a bridge in
front of the SDK: `dualEra` beside `mcpStreamableHttp` on `/mcp`, `serveDualEraStdio` in place of
`StdioServerTransport`, and the Tasks extension behind `--tasks`. Each modern request runs through a
short-lived SDK session of our own `Server`, so tools, resources and prompts don't know which era
called them. **Each kt-mcpx minor is built against exactly one SDK minor (0.3 ↔ 0.16)**: an SDK bump
waits until the kt-mcpx minor built against the new SDK exists, and then the two move together,
kt-mcpx first.

As of **2026-12-03** the SDK's newest release is 0.16.0, and its milestones set the order: **0.17.0**
serves both eras on the **stateless** Streamable HTTP route only, **0.18.0** brings MRTR, **0.20.0**
moves the Ktor integration (`mcpStreamableHttp`) into a separate `kotlin-sdk-server-ktor` artifact,
**0.23.0** ships the Tasks extension, and **0.24.0** typed JSON Schema 2020-12 tool schemas. Re-check
the SDK's releases and milestones before trusting this paragraph: it carries a date because it goes
stale.

## 3. Decisions to keep

- **No 2026-07-28 surface is hand-written here.** What the bridge lacks goes into kt-mcpx. kt-mcpx is
  referenced only by `modernBridge` (`McpServerFactory.kt`), `transport/HttpTransport.kt`,
  `transport/StdioTransport.kt`, the `isKtMcpxSession` skips (`tasks/TaskHandlers.kt`, `Logging.kt`)
  and the build, so retiring it stays a small diff.
- **`elicitation/VersionElicitation.kt` stays one file.** Under MRTR it needed no change at all: the
  bridge turns its `createElicitation` into an input request and answers it on the retry.
- **`--tasks` stays opt-in**, for both eras: legacy tasks in `tasks/` and the bridge's Tasks extension.
- **`logging` stays behind `--forward-logs-to-client`, stderr stays primary.** 2026-07-28 deprecates
  Logging (alongside Roots and Sampling) on a ≥12-month window.

## 4. What each milestone touches

- **0.17.0** (stateless dual-era): not enough to retire kt-mcpx. This server is stateful on purpose:
  legacy tasks are session-owned, and elicitation is a server-to-client request. Run `ModernContract`
  and the 2026-07-28 conformance run against the SDK's own route to see how far it got.
- **0.18.0** (MRTR): nothing here, if the SDK's MRTR answers `createElicitation` the way the bridge
  does. `ElicitationOverMrtrTest` says whether it does.
- **0.20.0** (Ktor split): `transport/HttpTransport.kt`'s `mcpStreamableHttp` import, plus a
  `kotlin-sdk-server-ktor` catalog entry.
- **0.23.0** (Tasks extension): with 0.17 and 0.18 in, the retirement point. Delete the kt-mcpx
  dependency, `dualEra`, `serveDualEraStdio`, `modernBridge` and `installTasks`, and serve modern
  tasks through the SDK. `ModernTasksTest` and the conformance runs must stay green.
- **0.24.0** (typed schemas, `kotlin-sdk#300`, which adds `additionalProperties`): declare
  `additionalProperties: false` on every input schema. Keep `addTool`'s unknown-argument check
  unless the SDK starts validating arguments itself.

## 5. Apply and verify

- Bump `ktMcpx` to the minor built against the new SDK first (its README's compatibility table).
  Until that minor exists, the SDK bump waits.
- Change `mcpKotlinSdk` in `gradle/libs.versions.toml` only.
- `./gradlew build`. `ConcurrentDispatchTest`, `TaskDispatchTest` and `HttpSessionLifetimeTest` pin
  the SDK behaviour this server relies on; a failure there is a semantic change, not a flaky test.
- `./gradlew :server:installDist`, then run the MCP conformance suite (`CONTRIBUTING.md`).
- Update section 2 above with the new date and version.

Report old and new versions, what the release changed for this repo, and the verification results.
Do not commit unless asked.
