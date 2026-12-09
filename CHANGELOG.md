# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/2.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.11.0] - 2026-12-03

This release serves MCP 2026-07-28 alongside 2025-11-25, through kt-mcpx 0.3.0, a bridge in front of
the Kotlin SDK. **Upgrading:** nothing to configure; each client picks its revision. Claude Code
2.1.335 picks 2026-07-28 by default. Under 2026-07-28 it gets no forwarded log messages even with
`--forward-logs-to-client` (stderr stays the log channel), and with `--tasks` an interactive session
gets the Tasks extension's in-memory tasks. To keep a client on 2025-11-25, start Claude Code with
`MCP_PROTOCOL_NEGOTIATION=legacy`.

### Added
- **MCP 2026-07-28 is served alongside 2025-11-25**, on the same `/mcp` endpoint over HTTP and on the
  same stream over stdio, through [kt-mcpx](https://github.com/aoreshkov/kt-mcpx), a bridge in front
  of the Kotlin SDK. A 2026-07-28 client gets `server/discover`, every tool, resource, template,
  prompt and completion, progress, `subscriptions/listen` (including `resources/list_changed` after
  a fetch), and the version picker through MRTR (`input_required` and a retry). Legacy clients see no
  change. kt-mcpx goes away once the SDK serves both eras itself.
- **With `--tasks`, 2026-07-28 clients get the Tasks extension** (`io.modelcontextprotocol/tasks`):
  a `fetch_library` that runs past 250 ms becomes a task, polled with `tasks/get`, answered with
  `tasks/update` and stopped with `tasks/cancel`. These tasks live in memory, are lost on restart, and
  their id is their only credential. Legacy tasks are unchanged and still survive a restart.
- **Caching hints on 2026-07-28 results**: an hour for the lists that are fixed at startup, and zero
  for `resources/list` and `resources/read`, which change with every fetch.
- **Traces of 2026-07-28 requests** (`--otel`) carry `mcp.protocol.version` instead of the per-request
  session id the bridge makes up.

### Changed
- **stdio now answers a line that is not JSON-RPC** with -32700 or -32600 instead of dropping it, and
  refuses a line over 4 MiB without reading it into memory.
- **The README is shorter.** Client setup, configuration, protocol features and telemetry moved to
  `guide/`, and building from source moved to `CONTRIBUTING.md`.
- **Release pages lead with the changelog entry**, followed by the generated list of PRs.

## [0.10.1] - 2026-10-29

This release bounds what one fetch may download, makes a fetch replace the cached sources rather
than add to them, and fixes a task that could stay `working` under `--tasks`. Nothing changes on
the wire. **Upgrading:** a library whose fetch needs more than 8 jars or 400 MB of downloads is now
refused (see *Security*). Everyone else needs to do nothing.

### Security
- **A fetch is bounded as a whole, not only per jar.** Sources jars are streamed to disk instead of
  held in memory, and one fetch may take at most 8 distinct jars, 400 MB of downloads and the
  extractor's limits (20 000 entries, 500 MB) across all of its jars together.

### Fixed
- **A fetch replaces the cached sources instead of adding to them.** Sources and jars are staged
  in a fresh directory under the cache root (`.staging/`) and moved into place when complete. Before,
  files left by a cancelled or failed fetch, or by a different variant choice, stayed beside the new
  ones, and the analyzer indexed them as part of the library.
- **Under `--tasks`, a task no longer stays `working` when a status notification fails.** A
  notification that threw a cancellation of its own, as a write to a closed session can, ended the
  task's job before the tool ran, and nothing ever moved the task on. Status notifications are now
  best-effort everywhere: a failed one cannot change how a task ends, and it no longer marks the
  task `cancelled` when nobody cancelled it.

## [0.10.0] - 2026-10-28

This release makes fetches survive failing repositories and shared caches, pages `search_source`,
fixes task handling under `--tasks`, and moves to MCP Kotlin SDK 0.16.0. The protocol is still
2025-11-25. **Upgrading:** `--repo` now adds a repository instead of replacing Maven Central, so a
`--repo` pointing at a mirror of Central needs `--no-maven-central` to keep the old behaviour. On
`--transport http`, a session idle for 60 minutes expires and the client re-initializes. Cached
libraries are analyzed again, automatically, on their next fetch (see *Changed*).

### Added
- **`search_source` pages.** It takes an `offset` and returns a `totalCount`, like the other
  listing tools, so hits past the first page can be reached. Counting stops at 10 000 matches;
  past that `totalCountCapped` is `true`, `totalCount` is a lower bound, and the remaining matches
  are out of paging's reach (narrow the query).
- **`--no-maven-central`** searches only the `--repo` repositories, for a mirror or proxy that
  serves Central's artifacts where Central itself is unreachable. It requires `--repo`.

### Fixed
- **`--repo` adds a repository instead of replacing Maven Central**, as its help, the README and
  the registry entry always said. Before, `--repo https://maven.google.com` stopped every library
  on Central from resolving. Central is searched first, then each `--repo` in order. If you used
  `--repo` to point at a mirror of Central, add `--no-maven-central` to keep the old behaviour.
- **`diff_versions` pages are bounded in characters**, not only in lines. One changed line of a
  minified or generated source was returned whole, however long, as both `-` and `+`. Hunk text is
  now capped per file (40 000 characters) and per page (100 000). A file over either keeps its
  counts and is marked `diffOmitted`; narrowing `path` to that file returns its hunks.
- **`diff_versions` hunk headers are correct with `contextLines: 0`.** A pure insertion or deletion
  started one line late (`@@ -2,0 +2,2 @@` instead of `@@ -1,0 +2,2 @@`), so `git apply
  --unidiff-zero` and `patch` put the lines in the wrong place. Adjacent changed lines also came
  back as one hunk per line at zero context; they now share a hunk, as `diff -U0` prints them.
- **A `search_source` regex that recurses too deeply is a tool error.** A pattern like `(.|x)*` on
  a long line overflowed the stack and reached the client as a protocol failure. It now gets the
  same "too expensive" `isError` result a backtracking pattern does.
- **`tasks/result` carries `io.modelcontextprotocol/related-task` in its `_meta`** (with
  `--tasks`), as the 2025-11-25 spec requires, merged with any `_meta` the tool set.
  `notifications/tasks/status` no longer repeats it, since the spec says it should not.
- **A finished task stays finished** (with `--tasks`). A task body that completed or failed just
  as `tasks/cancel` or a shutdown landed could overwrite `cancelled`, or the shutdown's `failed`,
  so `tasks/get` contradicted what `tasks/cancel` had answered. A shutdown could likewise relabel a
  task that had just completed as killed by it. Terminal statuses now never change, as the spec
  requires, and the record on disk always matches.
- **A task whose tool throws an `Error` fails instead of hanging** (with `--tasks`). A
  `NoSuchMethodError` or `ExceptionInInitializerError` left the task `working` until its TTL ran
  out, and `tasks/result` blocked for up to an hour.
- **Concurrent saves of one task record can no longer corrupt it** (with `--tasks`). They shared
  one temp file, so a restart could find a damaged record and discard the task.
- **Servers sharing a cache directory no longer break each other's tasks** (with `--tasks`). Every
  Claude Code session starts its own server on the default cache directory, and each one that
  started took the others' running tasks for crash survivors: it marked them `failed` on disk and
  deleted their in-flight saves. A server now recovers only the records of a server that is gone,
  told apart by an OS file lock each one holds while it runs.
- **A withdrawn `completion/complete` or `fetch_library` stops.** Both caught the cancellation as an
  ordinary failure: autocomplete answered with an empty list, and a cancelled `fetch_library` went
  on to build its result.
- **Early-access builds no longer outrank the release they precede.** `3.0.0-eap-852` (and
  `-dev`, `-preview`, `-pre`, `-ea` builds) sorted *above* `3.0.0`, so `get_latest_version`'s
  pre-release `latest` could name an EAP over the final release, and `list_versions` and the
  `fetch_library` version picker listed it first. They now sort before `alpha`.
- **Short `a`/`b` qualifiers count as pre-releases.** `2.0b1` and `2.3.0-b170201` were treated as
  stable, so the semantic-version fallback (used when `maven-metadata.xml` names no release) could
  pick a beta as the latest stable version. Stability is now derived from the same qualifier
  ranking the version ordering uses, so the two cannot disagree.
- **A repository that fails is no longer taken for one that lacks the file.** Only a 404 means
  "not published there". A 5xx that outlasts the retries, a 429 or a proxy's 403 now ends the call
  with "Repository returned HTTP 503 for …; try again later" instead of "No sources jar found", and
  caches nothing, so the next call tries again. Before, a failure on one KMP target could cache a
  fetch with that target missing, permanently. With several `--repo`s, a failing one is skipped
  for the next; its error is reported only if no other repository has the file. `list_versions`
  and `get_dependencies` follow the same rule.
- **Libraries publishing both Android and JVM sources** are read from the JVM jar only. Both used
  to be extracted into one `jvm` tree, Android actuals labelled as JVM. Android sources are still
  used when a library has no JVM ones.
- **A withdrawn `fetch_library` stops extracting** within one 64 KB buffer instead of finishing the
  archive (up to 500 MB) in the background.
- **Servers sharing a cache directory no longer corrupt each other's fetches.** Jars, the fetch
  marker and the index are written to a temporary file and moved into place, and a fetch writes
  under a lock on its version directory (`.fetch.lock`), so a Claude Code and a Claude Desktop
  server can share the default cache.
- **A moved cache directory works.** The fetch marker no longer records absolute paths; it is now
  `fetch-result-v2.json`, and a marker whose extracted sources are missing counts as a miss.
  **Upgrading:** reading a source file of an already cached library downloads its sources once
  more; the old `fetch-result.json` is deleted when that happens.
- **Visibility is effective visibility.** The members of an `internal` or `private` class were
  reported as public, so `list_declarations` listed them as public API while `diff_api` left them
  out. A declaration's visibility is now the narrowest on the way out through its enclosing classes,
  and an `override` with no modifier of a `protected` member is `protected`. `list_declarations`
  and `diff_api` read the same answer.
- **Primary-constructor properties are indexed.** `data class Person(val name: String)` had no
  `Person.name`, so a data class's properties were missing from `list_declarations` and
  `get_api_signature`, and `diff_api` could not report one added, removed or retyped. They are now
  properties, documented by the class's `@property` KDoc tag.
- **`list_declarations` lists a declaration once.** A multiplatform library's common code is in
  the cache once per target, and each copy was listed, roughly doubling `totalCount`. Copies are now
  collapsed before paging, keeping the same copy `diff_api` reports; real overloads stay.
- **A name ending in "by" keeps its last two letters** in a signature read without type
  resolution: `class Lobby` read as `class Lob`.
- **A release publishes nothing until it has passed its checks.** The GHCR image was built and
  pushed alongside the job that ran the tests and the tag/version check, so a tag on a failing
  commit, or one that did not match the project version, still published `latest`. Now the zip and
  the image both wait for a job that runs the version check, the build and tests, and a real
  library analysis through the plugin launcher. The image also passes CI's image smoke test, run on
  a locally loaded build, before any tag is pushed.
- **`--transport http` on a port already in use fails with the bind error.** It logged nothing and
  exited with status 130, as if interrupted by Ctrl-C. It now logs the `BindException` and exits
  with status 70.
- **Dashboard: starting the server on a busy port reports the error.** The `BindException` was
  thrown out of the button's click handler, and the status stayed "stopped" with no message. The
  status line now shows the error, and the port can be changed and tried again.
- **Dashboard: Start, Stop and closing the window no longer freeze it.** The server started and
  stopped on the UI thread, and a stop waits for open connections for up to two seconds.
- **Dashboard: the in-process server uses the headless server's HTTP setup.** It gains the SSE
  heartbeat and the `--transport http` defaults, including not telling clients local paths or
  internal error details.
- **Dashboard: `:dashboard:run` and the packaged app start.** Both put `kotlin-compiler`'s stale
  bundled copies of `kotlinx-collections-immutable` and OpenTelemetry ahead of the real jars, so
  building the server failed with `NoSuchMethodError`.
- **Dashboard: the cache list stays current.** A slow refresh could replace a newer listing, so a
  cleared entry came back. A clear that failed, such as on a file Windows still had open, stopped
  "Clear all" at that entry, skipped the refresh and logged nothing.
- **Dashboard: the log pane stays where you scrolled.** It jumped to the bottom on every new line.
- **Plugin: a GitHub failure is no longer reported as a missing release.** Offline, rate-limited
  (GitHub allows 60 unauthenticated API requests an hour per IP address) or refused with a 5xx, the
  launcher said "No release v… on GitHub" and told you to change a pin that was fine. That message
  is now kept for a 404; the others say what went wrong, when a rate limit resets, and how to run a
  hand-downloaded release through `KOTLIN_LIB_MCP_SERVER_HOME`. The setup skill's troubleshooting
  table matches.
- **Plugin: a wrong `KOTLIN_LIB_MCP_SERVER_HOME` gets a one-line reason.** A directory with no
  `lib/`, or no jars in it, ended in a stack trace and exit status 1; it now reports like every other
  setup problem and exits with status 2.
- **Plugin: superseded server versions are removed.** Every release `latest` installed stayed in
  the plugin's data directory, each a full server. After installing a new one, the launcher now
  removes the older installs, keeping the newest previous one as the offline fallback.

### Changed
- **The cache index moves to `index-v4.json`.** Libraries cached by an earlier version are analyzed
  again on their next `fetch_library`, from the sources already on disk, and the older index files
  are deleted when that happens.
- **MCP Kotlin SDK 0.15.0 → 0.16.0.** The protocol is still 2025-11-25. What changes on the wire
  is all Streamable HTTP and all the SDK's:
  - **Idle HTTP sessions expire.** A session that sends no request for 60 minutes is closed, and its
    `Mcp-Session-Id` then answers `404`, so the client re-initializes. An open GET stream does not
    count as activity. The SDK's own default is 30 minutes; 60 matches the longest TTL a task can
    have (with `--tasks`), so a task cannot outlive the session that is the only one allowed to read
    it. At most 10 000 sessions are open at once; beyond that a new one gets `503`.
  - **A client that disconnects cancels its request.** A `fetch_library` whose HTTP client went
    away stops downloading, as one cancelled with `notifications/cancelled` already did.
  - **`prompts/get` for an unknown prompt is a `-32602` (invalid params) error**, as the spec asks,
    rather than an internal error.
  - A task's `ttl` is always present in `tasks/…` results, as `null` for unlimited retention.
    Ours never is unlimited, so this server's output does not change.

## [0.9.2] - 2026-10-27

This release hardens how the server handles what it downloads and how it listens. Nothing changes
on the wire. **Upgrading:** one combination of options is now refused: `--forward-logs-to-client`
with `--transport http` (see *Changed*). Everyone else needs to do nothing.

### Security
- **Hardened jar file-name handling** when saving downloaded sources jars into the cache. Before
  0.9.2, a file name in a library's `.module` metadata could write a file anywhere the server could
  write: [GHSA-vfcp-jw7x-vvvw](https://github.com/aoreshkov/kotlin-lib-mcp/security/advisories/GHSA-vfcp-jw7x-vvvw)
  (high), reported by [@sleicht](https://github.com/sleicht).
- **Response bodies are capped while they stream.** The 200 MB jar cap is now enforced as bytes
  arrive rather than after the body was already in memory, and `.module`, `.pom` and
  `maven-metadata.xml` bodies get a cap of their own (10 MB) where they had none.
- **`list_versions` validates its coordinate** the way every other tool does.
- **The dashboard's in-process server binds 127.0.0.1 only.** It used to listen on every interface
  while reporting a loopback endpoint.

### Changed
- **`--forward-logs-to-client` is stdio-only.** With `--transport http` it is now a usage error
  (exit 2): the forwarder sends every log record to every session, so on HTTP one client would
  read another's. **Upgrading:** drop the flag from HTTP launches; stderr and `--otel` are
  unchanged.

## [0.9.1] - 2026-10-26

This release changes nothing on the wire and nothing on the command line. The Claude Code plugin
now runs the server on your own JDK instead of in Docker, and new server releases reach it without
a plugin update. The rest is dependency upkeep. **Upgrading:** plugin users need a JDK 25+; everyone
else needs to do nothing.

### Changed
- **The Claude Code plugin runs on your JDK instead of Docker** (plugin version 1.0.0). Its
  `.mcp.json` now starts a small launcher, `plugin/launcher/KotlinLibMcpLauncher.java`, which
  downloads the release zip into the plugin's data directory once, checks it against the SHA-256
  digest GitHub recorded for the asset, and runs the server in its own JVM. Two options configure
  it in `/plugin`: `java`, the `java` executable of a JDK 25+ (default: the one on `PATH`; give
  `<JDK home>/bin/java` to use one that isn't), and `server_version` (`latest`, checked once a
  day, or a pinned release). New releases now reach plugin users without a plugin update.
  **Upgrading:** the plugin needs a JDK 25+ and no longer needs Docker. Without a JDK 25, keep
  the plugin for its skills, turn its server off in `/mcp`, and register the Docker image with
  `claude mcp add` — the Docker image, the VS Code install buttons and the MCP registry entry are
  unchanged. `/kotlin-lib:setup` covers both.
- **cli-kit 0.2.0 → 0.3.0.** The command line and `--help` are unchanged. Its new configuration
  files are deliberately not used: a launch is configured only by the client, through `server.json`
  or the plugin's `.mcp.json`. An option renamed from now on keeps accepting its old name, with a
  warning on stderr, so a client config written against an earlier release keeps working.
- **kotlinx-serialization 1.11.0 → 1.12.0**, a Temurin 25 JRE base-image digest re-pin, and, in the
  build only, Gradle 9.8.1 → 9.8.2 and four GitHub Actions bumps.

### Fixed
- **`/kotlin-lib:setup` named the wrong Java for the release zip** (Java 21+; it has needed Java
  25+ since 0.8.0) and listed ten tools of twelve.

## [0.9.0] - 2026-10-20

This release is about upgrades. The new `diff_api` tool reports how a library's public API changed
between two fetched versions in one call, and the index now records deprecations, so a removed or
deprecated declaration arrives with its author's own `ReplaceWith`. The plugin's
`/kotlin-lib:migrate` is rebuilt on both. `fetch_library` and `list_packages` also link their
results to the library resources. **Upgrading:** libraries cached by an earlier version are
analyzed again once, on their next `fetch_library`, from the sources already on disk; nothing is
downloaded again.

### Added
- **`diff_api`** — how the public API changed between two already-fetched versions of one artifact,
  in one call: declarations `added`, `removed`, `changed` (same name, new signature) and
  `deprecated` (newly, or at a stricter level). It compares the two cached indexes and reads no
  source. Summary counts come first, then a page of changes (up to 500), filterable by `package` and
  `change`. A removed declaration carries the deprecation it had before it went, so its author's
  `ReplaceWith` comes with it. Only public and protected declarations inside public classes count.
  Overloads are matched by signature, not by position, and signatures are compared without
  annotations, `expect`/`actual` or layout. A KMP declaration indexed once per target, or moved
  between `expect`/`actual` and common code, is therefore not reported. A change read from
  unresolved declaration text is marked `approximate`.
- **Deprecations are part of the index.** A deprecated declaration's `ApiSymbol` now carries
  `deprecation`: its level (`warning`, `error`, `hidden`), its message, and the author's own
  `ReplaceWith` expression and imports. `list_declarations` and `get_api_signature` return it; a
  symbol that is not deprecated carries nothing, so their payloads don't grow. The level is the
  compiler's own verdict, and messages given as constants are evaluated. A symbol that fails to
  resolve falls back to reading the annotation's literal text, as its signature already does.
- **`list_declarations` filters by deprecation**: `deprecated: true` lists only deprecated
  declarations, `false` only the rest.
- **The `…/package/{package}` resource marks deprecated declarations** with one `deprecated`
  line, such as `error: Use newGreet → newGreet(name)`, capped at 200 characters.
- **Tool results link to the library resources.** `fetch_library` adds a `resource_link` to the
  library's `…/index` resource, and `list_packages` adds one to each `…/package/{package}` resource
  for the first 20 packages of the page, so a client can attach them rather than ask again. The links
  come after the text block, which still carries the whole result. They carry no icons, which would
  add about 1 KB of base64 per link.

### Changed
- **The cache index moves to `index-v3.json`.** Libraries cached by an earlier version are analyzed
  again on their next `fetch_library`, from the sources already on disk, so they pick up deprecations.
- **The plugin's `/kotlin-lib:migrate` is built on `diff_api`.** It fetches both versions and takes
  the API diff in one call, instead of listing every package's declarations twice and comparing
  signatures by hand, and it suggests the author's `ReplaceWith` before inferring a replacement from
  KDoc or source search. A deprecation at level `error` or `hidden` is reported as breaking, one at
  `warning` as a follow-up. The plugin moves to 0.6.0 and pins the 0.9 image.

## [0.8.0] - 2026-10-19

This release changes how the server starts and how it stops. The command line is parsed by cli-kit,
which reports an option that cannot apply as a usage error instead of ignoring it, and `--version`
is new. SIGTERM and Ctrl-C now close the server cleanly, so a `docker stop` no longer loses task
records or buffered spans. The registry entry declares `--repo` and `--max-concurrent-fetches`.
The build now enforces the Analysis API's compiler pin, which a transitive BOM would otherwise
have quietly replaced. **Upgrading:** the release zip needs Java 25 (the Docker image is
unchanged). A launch command that passes `--port`, `--host`, `--allowed-host` or
`--allowed-origin` without `--transport http` now exits 2: drop the option, or add the transport.

### Added
- **`--version`** (and `-V`) prints `kotlin-lib-mcp <version>`, the same version the server
  advertises in `serverInfo`.
- **A clean stop on SIGTERM and Ctrl-C.** The server now stops its transport and closes within
  5 seconds, so task records are persisted and buffered OpenTelemetry spans are flushed. Before, a
  `docker stop` or a client's SIGTERM ended the process without either.
- **The MCP registry entry declares `--repo` (repeatable) and `--max-concurrent-fetches`** as
  optional `packageArguments`, so a registry-aware client can ask for an extra Maven repository at
  install time. Without them, the entry left no way to reach anything but Maven Central.
- **CI fails when the plugin changes without a version bump.** Claude Code updates an installed
  plugin only when `plugin.json`'s `version` changes, so such a change would never reach anyone who
  already has it. The job also runs `claude plugin validate --strict` on the marketplace and the
  plugin, which covers the plugin's MCP server entries.

### Changed
- **The command line is parsed by [cli-kit](https://github.com/aoreshkov/delva) 0.2.0**, which
  declares each option once for parsing and `--help` together. Visible differences:
  - **Breaking:** `--port`, `--host`, `--allowed-host` and `--allowed-origin` without
    `--transport http` are now a usage error (exit 2) that says why. Before, they were accepted and
    silently ignored.
  - An internal error exits **70** (`EX_SOFTWARE`) instead of 1, still with its stack trace on stderr.
  - `--flag=value` is accepted as well as `--flag value`, and `--` ends the options.
  - A mistyped option is reported as `error: …` with a "did you mean" hint and the usage line,
    rather than the whole help page.
  - `--help` lists the `OTEL_*` variables in an Environment section and wraps to the terminal,
    up to 100 columns.
- The release zip's start scripts pass `--enable-native-access=ALL-UNNAMED` (JEP 472). On Windows,
  cli-kit uses the FFM API at a console; without the grant the JVM would print a warning on stderr.
- **Java 25 is now required** to run the release zip (`bin/server`), and to build from source.
  The Docker image is unaffected: it has always run on a Temurin 25 JRE. Every module now compiles
  with and targets JDK 25 (Gradle toolchain, set once as `jdk` in `gradle/libs.versions.toml`),
  so the distribution is built and tested on the JDK it ships on. A missing JDK 25 is downloaded
  by Gradle's toolchain auto-provisioning (foojay resolver).
- **OpenTelemetry 1.66.0 → 1.67.0**, **Logback 1.6.4 → 1.6.5**, **Compose Multiplatform 1.12.1 →
  1.12.2**, a Temurin 25 JRE base-image digest re-pin, and, in the build only, Gradle 9.8.0 → 9.8.1
  and six GitHub Actions bumps. OpenTelemetry 1.67.0 deprecates `TextMapGetter.keys`; the `_meta`
  trace-context getter now implements only `get`, which is all the W3C propagator reads. Kotlin
  stays at 2.4.10: 2.4.21 still lacks what the standalone Analysis API needs from the compiler jar.
- **The Analysis API's compiler version is now enforced by the build.** `opentelemetry-extension-kotlin`
  1.67.0 imports `kotlin-bom` 2.4.21, which on its own would have silently replaced the 2.4.10
  `kotlin-compiler` in the shipped server and failed every `fetch_library` at runtime. `core` now
  pins that compiler `strictly`, so any future drift fails the build instead, and a server test
  checks the runtime classpath carries the version the Analysis API jars were built against.

## [0.7.0] - 2026-10-02

The server now says what the sources say, and refuses what it would otherwise get quietly wrong.
`get_api_signature` renders a declaration as written — parameter defaults and `public` included —
so an optional argument no longer reads as a required one; a misspelt or mistyped tool argument is
an error instead of a silent fallback to the default; and the library index resource, the last
result whose size grew with the library, is bounded. It is also cheaper to run: compact JSON
results, at most two analyses at a time, a Docker image that starts about 3.5× faster, and a stdio
process that exits when its client goes away. **Upgrading:** the index resource's shape changed
(see *Changed*), and a library cached by an earlier version answers "not fetched yet" until
`fetch_library` is called for it once — that re-analyzes the sources already on disk, without
downloading them again.

### Added
- **`kotlinlib://{group}/{artifact}/{version}/package/{package}` resource template** — one
  package's public API: each declaration's signature and KDoc summary, up to 200
  (`truncated`/`totalCount` say what was left out; `list_declarations` pages through the rest). Its
  `package` variable autocompletes from the cached index, like the coordinate variables.
- **At most two libraries download and analyze at once** (`--max-concurrent-fetches <int>` to
  change it). Concurrent calls for the *same* coordinate were already collapsed into one, but
  nothing bounded calls for different ones: since SDK 0.15.0 runs requests concurrently, an agent
  issuing a parallel batch of `fetch_library` calls started one Analysis API session per library,
  each holding that library's sources in memory. Calls beyond the limit now queue, and say so with
  a progress step 0 (`Queued: …`) so that a waiting fetch does not look like a hung one. A queued
  call that the client cancels leaves the queue without ever downloading. Fetches that only wait on
  an in-flight fetch of the same coordinate do not occupy a slot.
- **CI runs the official MCP conformance suite, and analyzes a real library on the shipped image.**
  The `conformance` job starts the server over Streamable HTTP and runs
  `@modelcontextprotocol/conformance` against it, every message validated against the 2025-11-25
  schema; the suite is pinned in `.github/conformance/`, and the scenarios that need the suite's own
  fixture server are baselined with the reason. The Docker smoke job now drives the image over stdio
  the way a client does — `fetch_library` on `ktor-client-core` 3.5.1, then a `get_api_signature`
  that must come back resolved rather than as the text fallback — and requires the process to exit
  on its own once stdin closes. An Analysis API pin out of step fails only at runtime, never at
  compile time, and the unit tests analyze fixtures, so this is the first automated check that
  would see it.
- **A behavioural eval suite for the plugin** (`plugin/evals/`, run by `claude plugin eval`)
  measures whether the plugin beats a model answering from memory and one allowed to browse the
  web. Its first two-arm run found the signature-rendering bug fixed below.

### Changed
- **The Docker image starts about 3.5× faster.** It now ships a JDK 25 AOT cache, built during
  `docker build` from a training session of the handshake and list calls a client makes on connect:
  `initialize` is answered in ~0.3 s instead of ~1.1 s (median of cold starts on Temurin 25, with G1
  or SerialGC alike). The cache is per-architecture and adds ~44 MB to each image. If it ever cannot
  be used, the JVM says so on stderr and starts without it.
- **The JVM's own log output goes to stderr** in every distribution (`-Xlog:disable
  -Xlog:all=warning:stderr`). It defaults to stdout, which over stdio is the protocol channel.
- **The library index resource is a bounded summary.** `kotlinlib://{group}/{artifact}/{version}/index`
  returned the whole parsed index — every declaration with its full KDoc — which is unbounded in the
  size of the library, and a resource has no arguments to page with: attaching it to a conversation
  could pull megabytes into context. It now returns KMP targets, declaration/file/package counts,
  the first 200 packages and the URI template for each package's API. For `ktor-client-core` 3.5.1
  that is 2 KB. *Breaking* for anything that parsed the full index out of this resource; the tools
  serve the same data, paged.
- **`list_declarations` rejects a package the library does not have.** A misspelt `package` used to
  return an empty page, which reads as "this package declares nothing"; it is now an error that
  points to `list_packages`. The `explain_public_api` prompt and the new package resource behave the
  same way.
- **Tool arguments are validated.** A misspelt argument (`max_results` for `maxResults`) or a value
  of the wrong type (`"maxResults": "lots"`, `"regex": "yes"`) used to be ignored, so the call ran on
  the default while the model believed it had asked for something else. Both are now `isError`
  results naming the problem — and, for an unknown argument, the ones the tool does accept — which is
  what the MCP spec prescribes for invalid input. Unambiguous encodings still work: `"10"` or `10.0`
  for an integer, `"true"` for a boolean.
- **Input schemas declare their bounds.** Every integer argument carries `minimum`, `maximum` (except
  offsets and line numbers) and `default`; `visibility` is an `enum`; optional booleans declare
  `default: false`. The numbers come from the same constants the server enforces, so the advertised
  and the applied limits cannot drift. Out-of-range values are still clamped, as before.
- **Unexpected tool failures no longer expose server internals over HTTP.** Every exception's
  message used to be returned to the client as is, and an IO failure or an Analysis API crash can
  carry absolute paths in the server's cache — the layout `extractedDir` already withholds from HTTP
  clients. Messages this server writes for the caller (bad arguments, a library not fetched yet,
  missing sources, a checksum mismatch, …) are still returned verbatim on every transport; anything
  else now reaches an HTTP client as `<tool> failed with an internal error (<ExceptionType>)`, while
  stdio clients still see the full message. The detail is logged to stderr in both cases, and is
  still recorded on the trace span under `--otel`.
- **Tool results and resource reads are compact JSON.** The text block was pretty-printed, and
  indentation alone was 22–41% of its characters on the captured responses the plugin evals mock
  (`list_declarations` at the top of that range) — paid on every call, since the text block is what a
  model reads. `structuredContent` is unchanged, and still the same payload as the text.
- **Library-authored text is labelled as third-party data.** Source, KDoc, search snippets and diffs
  are written by whoever published the artifact, so they can carry instructions aimed at the model
  reading them; the MCP spec makes the server responsible for its tool output. `get_kdoc`,
  `get_source`, `search_source` and `diff_versions` now end their descriptions by saying their text
  is data, not instructions, and the server `instructions` say the same for every result. The
  content itself is untouched — rewriting source would defeat the tools.
- **Ktor 3.5.2 → 3.6.0.** For the client that fetches from Maven repositories this is mostly CIO
  robustness. Two of its fixes land on paths we actually run: `Failed to parse HTTP response:
  unexpected EOF` when pipelining is on — pipelining *is* on (`pipelineMaxSize` defaults to 20) and
  a dependency-tree walk is exactly the long run of keep-alive GETs that triggers it — and a
  `Connection: close` response being cancelled too early, which surfaces as a spurious mid-fetch
  failure that the retry policy, scoped to server errors, would not have retried. The release also
  deprecates `ByteReadChannel.readRemaining` in favour of `readBuffer`; the capped download path
  moved over, which is a rename with no behavioural change. Four Ktor modules that only the MCP SDK
  pulls in deliberately stay at its own 3.5.1 — the reasoning is in `gradle/libs.versions.toml`.
- **OpenTelemetry 1.65.0 → 1.66.0**, **slf4j-api 2.0.19 → 2.0.20**, **Logback 1.6.3 → 1.6.4**,
  **Compose Multiplatform 1.12.0 → 1.12.1**, the IntelliJ coroutines fork the Analysis API expects
  1.10.2-intellij-1 → 1.11.0-intellij-1, two Temurin 25 JRE base-image digest re-pins, and, in the
  build only, Gradle 9.7.1 → 9.8.0, Kover 0.9.9 → 0.9.11 and fourteen GitHub Actions bumps. Kotlin
  stays at 2.4.10: with 2.4.20 no standalone Analysis API session can start, and moving past it
  needs a classpath restructure rather than a version pin.

### Fixed
- **Signatures keep parameter defaults and `public`.** `get_api_signature` rendered ktor's
  `public expect fun HttpClient(block: HttpClientConfig<*>.() -> Unit = {}): HttpClient` without
  either, so an optional parameter was indistinguishable from a required one — an agent reading it
  would conclude that `HttpClient()` does not compile — and visibility had to be inferred from
  absence. Defaults are now printed from their own source text; one longer than 60 characters, or
  inherited from an `expect` or overridden declaration with no local text, renders as `...`, which
  still says the argument may be omitted. Visibility is always rendered. The on-disk index
  (`index.json` → `index-v2.json`) is versioned with the rendering, so cached libraries do not keep
  serving the old signatures; see *Upgrading* above.
- **The stdio server exits when its client disconnects.** After the first library it analyzed, the
  process never exited once the client closed stdin: the Analysis API leaves an IntelliJ pooled
  thread behind that is not a daemon, so the JVM — and, under `docker run --rm`, the container —
  stayed up until the client escalated to a signal. MCP's stdio shutdown expects the server to exit
  on its own; it now does, as soon as the transport closes and the cache, task records and
  telemetry have been flushed.
- **`explain_public_api` no longer drops declarations without saying so.** The prompt meant to
  embed up to 150 public declarations and note how many it left out, but it took them from
  `list_declarations`' default page of 100 — so a library with more than 100 public declarations got
  an incomplete list, the "N more omitted" note could never fire, and the model was still told to
  base its explanation strictly on what it was given. It now asks for its own cap and counts the
  omission from `totalCount`.
- **A hung DNS lookup no longer outlives `fetch_library`'s timeout.** CIO resolves hostnames through
  the platform name service, which blocks *uninterruptibly*, so a stuck lookup sat underneath
  `connectTimeoutMillis` where no Ktor timeout could reach it and a fetch could hang well past 15
  seconds. Ktor 3.6.0 adds a `dnsResolver` hook to the engine config; the client now passes
  `JvmDnsResolver`, which performs the same OS lookup — `/etc/hosts`, search domains and corporate
  or mirrored DNS all keep working — but under `runInterruptible`, so cancellation and timeouts
  actually unblock it.

## [0.6.0] - 2026-09-12

The output of every tool is now bounded by its arguments rather than by the size of the library
being inspected, and the one question the surface could not answer — "what changed between these
two versions?" — has a tool. Both came out of an end-to-end review of using this server for real
work, which kept hitting the same two walls: a result that overflows the context window, and a
workflow that has to reach around MCP into the cache directory.

### Added
- **`diff_versions`** — a bounded unified diff of the sources of two already-fetched versions of
  one artifact. A summary (`filesAdded`/`filesRemoved`/`filesModified`) describes the shape of a
  release in three numbers before any diff text is read; a `path` filter narrows the comparison
  itself rather than just the page; `maxResults`/`offset` page the file list and hunks are computed
  only for the page returned; a per-file hunk budget keeps one rewritten file from eating the page;
  added and removed files report line counts but no hunks, since `get_source` already serves those.
  KMP target duplication is collapsed before diffing — a KMP index lists each source once per
  target tree (`ktor-client-core`: 1214 `common/` paths beside 1233 `jvm/` ones for the same files),
  so a verbatim diff would report every change twice and name paths after target trees rather than
  sources. The underlying `LineDiff` trims the common prefix and suffix before building its LCS
  table, which makes a one-line change in a 10,000-line file cheap, and refuses a wholesale rewrite
  (surfaced as `diffOmitted`, with the line counts still filled in) rather than quietly paying
  O(n·m).
- **`fetch_library` returns `extractedDir`** — the root of the extracted sources on disk — **over
  stdio only.** A stdio server is launched by its client as a child process on the same machine, so
  the path is both usable and already within the caller's reach; reading the tree directly with
  ordinary file tools is far cheaper than paging it through `get_source`. That workflow previously
  depended on the cache's private layout, which nothing documented and nothing promised. Over HTTP
  the field stays `null`: the caller may be on another machine, where the string is useless and
  merely discloses the server's layout. The decision treats *any* unrecognized transport as
  potentially remote, so adding a transport cannot start leaking paths merely by existing. The
  warm-cache path resolves the root too, at one extra cache-marker read — otherwise the field would
  appear on a session's first fetch of a coordinate and vanish on every one after it.

### Changed
- **`get_source` returns a page, not a whole file.** Its whole-file branch made the result size a
  function of the library rather than of the arguments — the same shape as the unpaged
  `list_declarations` that overflowed at 272 KB in 0.2.0. It is reachable and worse here: the
  sources this server fetches include single generated files of 1.7 MB (`JsAstProtoBuf.java` in
  `kotlin-compiler-embeddable`), and every result is emitted twice, as text and as
  `structuredContent`. New `maxLines` (default 500, clamped to 5000) and a 1-based absolute
  `startLine` that lines up with the line numbers `search_source` reports, defaulting to a
  declaration's own first line when one is named; `totalLines` and `truncated` come back with it. A
  line cap alone is not a size cap — generated and minified sources reach thousands of characters
  per line — so a second, independent character bound applies, and hitting either sets `truncated`.
- **`list_packages`, `list_versions` and `get_dependencies` are capped**, closing the audit rather
  than leaving three survivable exceptions to its rule. The first two page like `list_declarations`
  (`maxResults` + `offset`, clamped, with `totalCount` and `truncated`); the package page defaults
  higher, at 200, because a package entry is a fraction of a declaration's size, so the common case
  still comes back whole (`ktor-client-core` has 71 packages, `kotlin-stdlib` 96) and
  `kotlin-compiler-embeddable`'s 610 is what pages. `get_dependencies` is a tree, so rows are the
  wrong unit: it prunes breadth-first to `maxNodes`. `depth` already bounds how far resolution walks
  — that is what costs network requests — but breadth was unbounded, and a depth-5 tree can carry
  thousands of nodes. Breadth-first because answering "what does this drag in" with the deepest
  transitives and none of the direct dependencies would be worse than not answering. The README
  table now states each tool's bound.
- **Kermit 2.1.0 → 2.2.0**, **slf4j-api 2.0.18 → 2.0.19**, **Compose Multiplatform 1.11.1 →
  1.12.0**, a Temurin 25 JRE base-image digest re-pin, and seven GitHub Actions bumps.

### Fixed
- **Concurrent `fetch_library` calls for one coordinate no longer download and analyze it twice.**
  Each caller missed the cache and then each ran the whole download, extract and Analysis API pass
  over the same sources — the analysis being the expensive half. Since kotlin-sdk 0.15.0 dispatches
  inbound requests concurrently, a model issuing two `fetch_library` calls in one parallel tool
  block genuinely runs both handlers at once, so this was reachable rather than theoretical. The
  miss path is now gated per coordinate, with a cache re-check inside the gate; unrelated
  coordinates never wait on each other. Deliberately a gate rather than a shared `Deferred` of the
  in-flight fetch: 0.15.0 also made `notifications/cancelled` actually cancel a `tools/call`
  handler, and sharing a `Deferred` would tie both callers to the first one's fate. The gate map is
  reference-counted and pruned by the last leaver, since `coordinate` is caller-supplied and a
  permanent entry per coordinate would be a slow leak driven by untrusted input.
- **A concurrent re-fetch no longer turns a successful `fetch_library` into an error.** Index
  resource registration was check-then-act, and two kotlin-sdk 0.15.0 changes compose into a live
  defect: `FeatureRegistry.add` now *rejects* an already-registered key where 0.14.0 silently
  replaced it, and requests dispatch concurrently. Both callers observed the URI as absent and the
  loser threw — inside `guarded`, turning a fetch that had downloaded, parsed and cached
  successfully into an `isError` result that prompts the model to redo the work. Registration now
  claims the URI in one atomic step, which also preserves the "don't re-notify `listChanged` on a
  warm re-fetch" behaviour for free.

### Documentation
- **The 2026-07-28 horizon is recorded** in `CLAUDE.md`, verified rather than inherited: the Kotlin
  SDK has shipped none of that revision (newest release still 0.15.0, upstream tracking issue #842
  open and untouched), so 2025-11-25 remains the right target, and adopting early would mean
  inventing wire surface ahead of the SDK. The note carries its verification date on purpose. It
  also records the three decisions the eventual migration depends on — `VersionElicitation.kt` stays
  one file, `--tasks` stays opt-in, `logging` stays opt-in with stderr primary — and names session
  identity as the first exposure to look at when a beta lands.
- Corrected the elicitation-validation claim in `selectedVersion`'s KDoc: since kotlin-sdk 0.15.0
  the SDK validates accepted form-mode content against the requested schema itself, so our `oneOf`
  membership check is the second gate, not the whole of it. The local check stays — the value
  reaches a Maven URL path, the upstream check is `internal` and applied on one call path only, and
  the 2026-07-28 MRTR migration moves the answer onto a retried request where nothing guarantees
  the same validation runs.

## [0.5.0] - 2026-08-20

A discoverability and hardening release. The server is now installable as a **Claude Code
plugin** and listed on github.com/mcp; `search_source` got materially faster and no longer runs
a model-supplied regex unguarded; and the shipped Docker image is finally exercised in CI, which
caught a defect that made its cache volume unwritable.

### Added
- **Claude Code plugin (`plugin/`).** Bundles the MCP server with four skills:
  `library-ground-truth` (model-invoked — resolves the coordinate from the project's build files,
  warms the cache and answers from the sources jar instead of recall), `/kotlin-lib:api`,
  `/kotlin-lib:migrate` (public-API diff across two versions plus the call sites it breaks in the
  workspace) and `/kotlin-lib:setup`. Installable from the repository itself via the root
  `.claude-plugin/marketplace.json`:
  `/plugin marketplace add aoreshkov/kotlin-lib-mcp` then
  `/plugin install kotlin-lib@kotlin-lib-mcp`. The bundled server runs the GHCR image pinned to its
  `<major>.<minor>` tag and needs Docker; `/kotlin-lib:setup` covers the release-zip alternative.
- **Listed on github.com/mcp** — the registry metadata, icons and repository signals that make the
  server discoverable without already knowing its coordinate.
- **Privacy section in the README** — what leaves the machine, what is stored and where, retention,
  and the two opt-in log/telemetry flags.
- **Install instructions for IntelliJ IDEA / Android Studio** (AI Assistant's MCP settings).
- **CI now exercises the shipped artifacts.** The Docker image is built and smoke-tested on every
  run: the non-root `mcp` user is checked to be able to write the declared VOLUME, and the server
  is driven through a real MCP handshake and `tools/list` on the JDK 25 JRE it actually ships on —
  the only place a classpath conflict with kotlin-compiler's shaded jars can surface before a user
  hits it. The `plugin/` manifests are validated too, including the assertion that
  `plugin/.mcp.json`'s image pin still matches `gradle.properties`.
- **SBOM attestation and supply-chain hardening.** An SPDX SBOM is now attested for both release
  artifacts — the zip via `anchore/sbom-action` + `actions/attest-sbom`, the image via buildx's
  per-platform SPDX attestation. This matters more than usual here: the distribution ships ~100
  jars including kotlin-compiler's shaded copies of libraries it does not name, so "am I exposed to
  CVE-X?" was not answerable from the dependency list. Every `actions/checkout` now runs with
  `persist-credentials: false`, and an OpenSSF Scorecard workflow publishes SARIF to code scanning.

### Changed
- The advertised server title is now **`Kotlin & Java Library Sources`** (`serverInfo.title` and
  `server.json`), and the registry description was rewritten for discovery. No protocol or tool
  behavior changes.
- **`search_source` resolves the extraction directory once per search instead of once per file.**
  It previously reached the sources through `readSource`, which re-read and re-deserialized the
  on-disk fetch marker on every call — one extra file read and one extra JSON parse per source
  file, so 2000 of each to answer a single search of a 2000-file library.
- **`tools/list` ordering is pinned by a test.** The order was already stable and deliberate
  (`fetch_library` leads, since every other tool needs it to have run), but nothing asserted it and
  the registration map's iteration order *is* the wire order. The 2026-07-28 revision asks servers
  for a stable order so clients can cache the list and models get prompt-cache hits on it.
- **Kotlin 2.4.0 → 2.4.10**, moving all eight version-locked Analysis API `-for-ide` artifacts with
  it; `core`'s public ABI is unchanged. Also Gradle 9.7.0 → 9.7.1 (distribution checksum re-pinned)
  and Logback 1.6.2 → 1.6.3.
- **Coverage is measured and gated on `:server` too**, not only `:core` — per-module floors (80%
  `:core`, 60% `:server`) enforced by `build`, since an aggregate would let a thin module hide
  behind a well-covered one. Kotlin warnings are now errors in all four convention plugins.
- **`:tools` is narrowed to the SEP-973 icon generator.** The social-preview generator and its
  committed PNG are gone — nothing in the repository read that image. The remaining generator is
  product source: its output under `server/src/main/resources/icons/` rides inline in every
  `tools/list` response.

### Security
- **A caller-supplied `search_source` regex is now bounded.** The pattern comes straight from the
  model's arguments and was previously compiled and run unguarded. Patterns are length-capped, a
  syntax error becomes an argument error rather than a raw `PatternSyntaxException`, and matching
  runs against a `CharSequence` that aborts after a per-line budget of character reads. The read
  budget is the only guard that works here: matching never suspends, so `withTimeout` cannot
  interrupt what is an uncancellable CPU loop, and capping the input length does not help because
  the blow-up is superlinear in it. Thresholds were measured on JDK 21 rather than assumed — the
  classic nested-quantifier examples are no longer exponential there, but back-references are.

### Fixed
- **The Docker image's cache volume was unwritable.** `/home/mcp/.cache` was never created in the
  image, so Docker auto-created the mount point root-owned and the non-root runtime user could not
  write its own cache. The Dockerfile now creates the directory owned by `mcp` before `VOLUME`, so
  Docker seeds a fresh volume from it with the right ownership.

## [0.4.0] - 2026-07-31

This release brings the server up to the MCP **2025-11-25** specification: tasks,
elicitation, icons, completions and the 2020-12 schema dialect, plus opt-in OpenTelemetry
tracing. Everything new that changes how a client talks to the server is either negotiated
(elicitation) or behind a flag (`--tasks`, `--otel`, `--forward-logs-to-client`), so a
0.3.0 client sees the same server until it asks for more.

### Added
- **Tasks (SEP-1686), opt-in behind `--tasks`, on both transports.** `fetch_library` declares
  `execution.taskSupport: "optional"`, so a client may send a task-augmented `tools/call` and get a
  handle back immediately instead of holding a request open for the seconds-to-tens-of-seconds a
  download → analyze → cache cycle takes; `tasks/get`, `tasks/result`, `tasks/list`, `tasks/cancel`
  and `notifications/tasks/status` are served, and progress notifications still fire for clients
  that prefer to watch them. The Kotlin SDK ships the full wire surface but **no execution engine**
  — `Server.handleCallTool` ignores `params.task` — so the `tools/call` handler is replaced via
  `Protocol.setRequestHandler`, with its non-task branch reproducing the SDK's semantics exactly.

  Properties worth knowing:
  - **Records are durable.** Each task is written to `<cache-dir>/tasks/<taskId>.json`
    (temp-file-then-move, so a crash cannot leave a half-written record), and a completed task and
    its result are still retrievable after a restart. Anything still `working` when the server
    stopped is restored as `failed` — the record survived, the work did not — which also keeps a
    zombie `working` record from blocking `tasks/result` until its TTL expires. This is restart
    survival on a single node; multi-replica would additionally need shared storage and a real
    authorization context.
  - **Records are owned by the session that created them**, so over HTTP — where the SDK creates a
    session per connection — each client sees only its own tasks, and a `taskId` belonging to
    another session raises the same error as one that never existed rather than confirming it
    exists. The exception is a record recovered after a restart: its session is gone, so it is
    reachable by exact `taskId` from any caller but never listed by `tasks/list`. That is the model
    the spec prescribes for a receiver with no authorization context — as here, loopback-first with
    no auth — and task ids are 122-bit `SecureRandom` UUIDs accordingly. The limitation is
    documented in the README, as the spec asks.
  - **Spec-exact terminal states**: a tool result carrying `isError: true` fails the task (the
    result is still returned by `tasks/result`); `tasks/cancel` on an already-terminal task returns
    `-32602` rather than pretending the cancel took effect; and `tasks/result` on a `working` or
    `input_required` task **blocks until terminal** instead of erroring — which is what makes the
    elicitation flow below work through tasks.
- **Elicitation for a version-less `fetch_library` (SEP-1330).** A coordinate with no version (or
  `:latest`) used to silently resolve the latest stable release. When the client advertises the
  `elicitation` capability the server now asks instead, with a form-mode `elicitation/create`
  carrying a single-select version picker in SEP-1330's titled `oneOf` shape and the latest stable
  release as the schema default: `accept` fetches the chosen version, `decline` fetches latest
  stable (the previous behavior), `cancel` returns `isError` having downloaded nothing. There is no
  flag — capability negotiation is the opt-in, so a client that advertises nothing behaves exactly
  as before, and a client advertising url-mode only is never sent a form. Accepted values are
  validated against the offered list before they reach a repository URL. Under `--tasks` the call
  parks in `input_required` while the question is outstanding and returns to `working` on the
  answer.
- **Icons (SEP-973)** on every MCP object the server exposes: `serverInfo`, all ten tools, the
  `explain_public_api` prompt, and the library-index resource and resource template. `serverInfo`
  also gained the `title` and `websiteUrl` branding fields it already declares in `server.json`.
  Icons are inlined as `data:` PNG URIs — PNG because it is the one format icon-rendering clients
  MUST support, inline because a stdio server has no origin for the spec's same-origin guidance and
  inlining needs no fetch, works offline, and ships in the container image. The glyphs are drawn by
  `assets/icons/GenerateIcons.java` and kept to ~800 bytes encoded, since they ride in every
  `tools/list`.
- **OpenTelemetry traces over OTLP/HTTP, opt-in behind `--otel`.** One `SERVER` span per MCP
  request (`tools/call`, `resources/read`, `prompts/get`, `completion/complete`), named
  `{method} {target}` and carrying `mcp.method.name`, `gen_ai.tool.name`, `mcp.session.id` and
  `network.transport`; a tool returning `isError` is marked `error.type=tool_error`. Inbound trace
  context is read from `params._meta` per SEP-414, so a tracing client gets one connected trace.
  Configuration is purely the standard `OTEL_*` environment variables via
  `AutoConfiguredOpenTelemetrySdk` — no bespoke flags — and off means genuinely inert: a no-op
  tracer, no SDK, no exporter threads, no network. The MCP `mcp.*`/`gen_ai.*` attribute names are
  still Development status upstream, which is a second reason the feature is opt-in.
- **Argument completion (`completion/complete`).** Completion-aware clients can now autocomplete
  the `explain_public_api` prompt arguments (`coordinate`, `package`) and the
  `kotlinlib://{group}/{artifact}/{version}/index` resource-template variables — all served from
  the on-disk cache with no network. Completions narrow on the context already supplied (artifact
  by group, version by group + artifact, package by coordinate), are prefix-matched
  case-insensitively, de-duplicated, sorted and capped at 100 with an accurate `hasMore`. The
  handler never throws; any failure yields an empty completion. It is registered on **every**
  session as it connects, not just the newest one — `Server.onConnect` says nothing about *which*
  session connected, and picking `sessions.values.last()` loses a session when two connections
  interleave, leaving it answering `-32601` for its whole lifetime.
- **Registry discoverability metadata**: `title`, `websiteUrl` and `icons` (new `assets/icon.svg`)
  in `server.json`, so registry UIs — including github.com/mcp — can surface them. This is the
  first release in which they go live.

### Changed
- **MCP Kotlin SDK 0.14.0 → 0.15.0.** The wire types are unchanged; the substance is that
  `Protocol` now dispatches inbound handlers concurrently itself (bounded, order-preserving, gated
  on `notifications/initialized`) and tracks in-flight requests. Consequences:
  - **A long `fetch_library` can now be cancelled by the client** and the download actually stops,
    rather than running on unobserved.
  - A server→client request issued from inside a tool handler — elicitation, and sampling or roots
    should they ever be used — no longer deadlocks the single-frame-at-a-time stdio pipeline, and
    works over Streamable HTTP too. `ConcurrentDispatchTest` pins the behaviour.
- **Logging capability retired to opt-in** (MCP 2025-11-25 blesses stderr for all stdio
  logging): the server no longer advertises the deprecated `logging` capability by default,
  and log-forwarding to clients (`notifications/message`) is now gated behind the new
  `--forward-logs-to-client` flag. Stderr (via `logback.xml`) is the primary channel; the
  forwarder remains available for stdio clients that surface MCP log messages but drop stderr.
- **`fetch_library` progress notifications now carry `relatedRequestId`**, so Streamable HTTP
  routes them onto the originating `tools/call`'s SSE stream instead of the standalone one.
- **The HTTP transport now sends an SSE heartbeat every 30s.** The SDK's default is none, and a
  `fetch_library` that downloads and parses a large library can idle past a proxy's timeout.
- **JSON Schema 2020-12 declared explicitly on every tool input and output schema (SEP-1613).**
  2020-12 is already the MCP default when `$schema` is absent, so this is interop hardening for
  strict or legacy clients, not a behavioral change — the schemas were already 2020-12-clean.
- **The advertised MCP server version is now build-derived from `gradle.properties`**
  (baked into a classpath resource read by `ServerVersion`) instead of a hand-maintained
  `SERVER_VERSION` constant, so it can never drift from the release version. The release
  tag guard drops its third-file check accordingly.
- **Dependency refresh**: logback 1.5.38 → 1.6.0, Kover 0.9.8 → 0.9.9, a fresh
  `eclipse-temurin:25-jre` base-image digest, grouped GitHub Actions bumps, and the pinned
  `mcp-publisher` v1.7.9 → v1.8.0. Kotlin stays at 2.4.0. OpenTelemetry 1.64.0 is a new runtime
  dependency of the server, BOM-governed and using the JDK sender rather than OkHttp so it adds no
  transitive dependencies.
- **Build only — ABI validation moved into the Kotlin Gradle plugin.** The standalone
  `binary-compatibility-validator` plugin is frozen (JetBrains folded it into KGP), so
  `kmp-library.gradle.kts` now enables `abiValidation {}` instead. The dump format and
  `core/api/core.api` are byte-identical; the task names changed: `apiCheck` → `checkKotlinAbi`
  (still run by `./gradlew build`) and `apiDump` → `updateKotlinAbi`. The DSL is experimental,
  so a Kotlin bump can break it.
- **Build only — version catalog cleaned up** against Gradle's published guidance: entries no
  build script consumed are gone (`junit`, `slf4j-android`, `kotlin-metadata-jvm`, two unused
  Ktor artifacts, and every `[plugins]` alias except the one a module applies with `alias(…)`),
  and aliases now follow the documented naming convention (1–3 dash-separated segments,
  camelCase inside a segment) — e.g. `analysis-api-symbol-light-classes` →
  `analysisApi-symbolLightClasses`. No dependency of the published modules changed — the
  removed entries were declared nowhere and the renames only move aliases.

### Fixed
- **`kotlinx.collections.immutable` classpath shadowing.** `kotlin-compiler` (pulled in by `:core`
  for the Analysis API) bundles 127 classes of an unrelocated pre-0.5 copy, which wins on the
  runtime classpath; kotlin-sdk 0.15.0 builds `Protocol` and `FeatureRegistry` on the newer
  `PersistentMap.putting`/`removing`, so even `Server.addTool` threw `NoSuchMethodError` at
  startup. `server/build.gradle.kts` now hoists the genuine jar ahead of `kotlin-compiler` on the
  `test`, `run` and `startScripts` classpaths, alongside the OpenTelemetry jars that need the same
  treatment against an old bundled `io.opentelemetry.api`. This affects the shipped distribution,
  not just tests.

## [0.3.0] - 2026-07-14

### Added
- **`list_declarations` paging**: `maxResults` (default 100, capped at 500) and `offset`
  inputs, with `totalCount` and `truncated` in the response, so listing a large library
  returns a bounded page instead of flooding the client's context. (#23)
- **`--host <addr>` flag** for the HTTP transport, to opt into a non-loopback bind address
  (intended for use behind an authenticating reverse proxy). (#23)

### Changed
- The Streamable HTTP transport now binds **`127.0.0.1` by default** instead of `0.0.0.0`,
  so the endpoint is not reachable from other hosts unless `--host` widens it. The SDK's
  Host/Origin allowlist only filters request headers, not the listening interface. (#23)

### Security
- **Coordinate validation**: Maven coordinate segments are now restricted to
  `[A-Za-z0-9._+-]` and reject `.`, `..`, and path separators, closing a path-traversal
  where a crafted `group:artifact:version` could resolve outside the on-disk cache root. (#23)
- **Zip-bomb guard**: the extractor enforces its uncompressed-size budget *during* each
  entry copy rather than after, so a single highly-compressed entry can no longer be written
  to disk in full before the limit trips. (#23)
- **Download size cap**: artifact downloads are limited to 200 MiB — an over-large declared
  `Content-Length` is rejected up front and the stream is aborted if it exceeds the cap —
  preventing out-of-memory from a hostile or oversized artifact. (#23)

## [0.2.0] - 2026-07-11

### Added
- **MCP resource template**: `kotlinlib://{group}/{artifact}/{version}/index` is published
  via `resources/templates/list`, so clients can address any cached library index directly;
  reading an uncached coordinate returns a friendly "call `fetch_library` first" error. (#17)
- **MCP logging capability**: server logs are mirrored to connected clients as
  `notifications/message`, honoring each session's `logging/setLevel` — useful on stdio,
  where clients routinely discard stderr. (#17)
- **`fetch_library` progress notifications** at each phase boundary
  (download → analyze → cache) when the request carries a `progressToken`. (#17)
- **HTTP hardening flags**: repeatable `--allowed-host` / `--allowed-origin` extend the
  localhost-only DNS-rebinding defaults for non-localhost deployments. (#17)
- README demo animation and dashboard screenshot. (#15)

### Changed
- Supply-chain hardening: all GitHub Actions pinned to full commit SHAs, `mcp-publisher`
  pinned to v1.7.9 with SHA-256 verification, Docker base image digest-pinned (with a
  Dependabot `docker` ecosystem to keep it fresh), Gradle wrapper distribution checksum
  added, and JetBrains repositories content-filtered to `org.jetbrains.*`. (#18)
- Release pipeline now runs the full test suite before packaging and publishes SLSA build
  provenance attestations for the release zip and the GHCR image
  (verifiable with `gh attestation verify`).
- Docker base image bumped from `eclipse-temurin:21-jre` to `eclipse-temurin:25-jre`. (#19)
- CI/build dependency refresh: GitHub Actions majors (checkout v7, CodeQL v4, Docker
  actions, `gradle/actions` v6) and logback 1.5.38. (#14, #16)

### Removed
- Unused `ksp` plugin entry from the version catalog.

## [0.1.0] - 2026-07-10

Initial public release.

### Added
- **10 MCP tools**: `fetch_library`, `list_packages`, `list_declarations`,
  `get_api_signature`, `get_kdoc`, `get_source`, `search_source`, `get_dependencies`,
  `list_versions`, `get_latest_version`.
- Every tool ships a display `title`, MCP behavior annotations
  (`readOnlyHint`/`openWorldHint`/`destructiveHint`/`idempotentHint`) and a typed
  `outputSchema`; results carry both JSON text and matching `structuredContent`.
- `fetch_library` accepts `group:artifact`, `group:artifact:latest` or a full coordinate
  and resolves the latest stable release from `maven-metadata.xml`.
- **MCP resources**: every cached library index readable at
  `kotlinlib://{group}/{artifact}/{version}/index`.
- **MCP prompt**: `explain_public_api(coordinate, package?)`.
- **Transports**: stdio (default) and Streamable HTTP (`--transport http --port <n>`).
- Source analysis with the Kotlin **Analysis API** (standalone K2/FIR), with graceful
  best-effort PSI fallback when type resolution fails.
- KMP-aware source resolution: per-target sources jars resolved via `.module` Gradle
  metadata with filename heuristics as fallback.
- On-disk cache keyed by `group/artifact/version` under the OS cache directory.
- Optional **Compose Desktop dashboard** embedding the server (control, logs, cache browser).

[Unreleased]: https://github.com/aoreshkov/kotlin-lib-mcp/compare/v0.11.0...HEAD
[0.11.0]: https://github.com/aoreshkov/kotlin-lib-mcp/compare/v0.10.1...v0.11.0
[0.10.1]: https://github.com/aoreshkov/kotlin-lib-mcp/compare/v0.10.0...v0.10.1
[0.10.0]: https://github.com/aoreshkov/kotlin-lib-mcp/compare/v0.9.2...v0.10.0
[0.9.2]: https://github.com/aoreshkov/kotlin-lib-mcp/compare/v0.9.1...v0.9.2
[0.9.1]: https://github.com/aoreshkov/kotlin-lib-mcp/compare/v0.9.0...v0.9.1
[0.9.0]: https://github.com/aoreshkov/kotlin-lib-mcp/compare/v0.8.0...v0.9.0
[0.8.0]: https://github.com/aoreshkov/kotlin-lib-mcp/compare/v0.7.0...v0.8.0
[0.7.0]: https://github.com/aoreshkov/kotlin-lib-mcp/compare/v0.6.0...v0.7.0
[0.6.0]: https://github.com/aoreshkov/kotlin-lib-mcp/compare/v0.5.0...v0.6.0
[0.5.0]: https://github.com/aoreshkov/kotlin-lib-mcp/compare/v0.4.0...v0.5.0
[0.4.0]: https://github.com/aoreshkov/kotlin-lib-mcp/compare/v0.3.0...v0.4.0
[0.3.0]: https://github.com/aoreshkov/kotlin-lib-mcp/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/aoreshkov/kotlin-lib-mcp/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/aoreshkov/kotlin-lib-mcp/releases/tag/v0.1.0
