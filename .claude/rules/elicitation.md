---
paths:
  - "server/src/**/elicitation/**/*.kt"
---

# Elicitation

**Elicitation** (`elicitation/VersionElicitation.kt`): a version-less `fetch_library` coordinate asks the
user to pick a version via a **form-mode** `elicitation/create` — SEP-1330's titled `oneOf` single-select,
default = latest stable. Gated purely on the client advertising `elicitation` (no flag); `accept` → that
version, `decline` → latest stable, `cancel` → `isError`. **Everything elicitation-related lives in that one
file on purpose.** 2026-07-28 replaced this nested-request shape with MRTR (`input_required` + a client
retry), and the migration turned out to be zero files: kt-mcpx's bridge turns the `createElicitation`
into an input request and answers it on the retry, so this file runs unchanged in both eras. That
requires the handler to stay **replay-safe up to the question** (today it only reads `maven-metadata.xml`
before asking, which the retry re-reads). `ElicitationOverMrtrTest` asserts that round 1 is
`input_required`, because `ask()` falls back to the default on any exception and would hide a refused
question. Two traps:
`ClientConnection` (the tool handler's receiver) exposes **only `sessionId`** — capabilities come from
`server.sessions[sessionId]?.clientCapabilities`; and a client may advertise **url-mode only**, which must
not be answered with a form (see `supportsForm`, the counterpart of the SDK's `supportsUrl`).
