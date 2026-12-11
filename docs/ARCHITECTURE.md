# ARCHITECTURE — KubeDroid (Phase 1)

Zero-root, AI-owned Linux & APK sandbox for Android (ARM64). This document is the binding contract for every milestone: module graph, IPC, MCP schemas, agent abstraction, security boundaries, and failure/recovery state machines.

Verified dependency versions live in [`RESEARCH.md`](RESEARCH.md). Brand/visual rules live in [`../.unslop-anything/chart.md`](../.unslop-anything/chart.md). Roadmap lives in [`MILESTONES.md`](MILESTONES.md).

---

## 1. Product invariants (non-negotiable)

1. **Zero privilege:** no Root, no Shizuku, no ADB, no Termux, no `MANAGE_EXTERNAL_STORAGE`, no `AccessibilityService`. Only `POST_NOTIFICATIONS`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, optional `SYSTEM_ALERT_WINDOW`.
2. **AI-only sandbox:** all Linux state under `filesDir/sandbox/`. The container gets fake `0:0` root *inside*; it must never see `/sdcard`, `/storage/emulated/0`, or any host path outside `filesDir/sandbox/`.
3. **User file flow is push-only:** chat attachments are copied by the app into `filesDir/sandbox/inbox/<uuid>_<name>` and presented to the AI as `/workspace/inbox/<uuid>_<name>`. No directory is ever mounted from shared storage.
4. **Live Preview is read-only for the human:** the spectator pane never forwards touch; only the AI (via MCP tools) drives sandboxed UI. One-tap **Emergency Stop** always visible while preview is open.
5. **No silent failure:** every error surfaces a technical diagnostic + Retry. No `TODO`/stub handlers in production modules. No emojis anywhere in UI.

---

## 2. Multi-module Gradle graph

```
:app                              — MainActivity, nav host, FGS, manifest merge point
│
├── :feature:onboarding           — permission cards + resumable bootstrap UI
├── :feature:workspace            — 120fps chat feed, composer, model/effort/mode sheets, slash drawer
├── :feature:preview              — read-only Live Spectator (APK view ↔ Xvfb), Emergency Stop
├── :feature:settings             — providers/auth vault, Ecosystem Inspector, storage/reset
│
├── :core:core-design             — Material3 Expressive theme, tokens, icons, font loading (zero UI logic)
├── :core:core-common             — result types, logging, dispatchers, JSON codecs (kotlinx.serialization)
├── :core:core-data               — DataStore settings, Android Keystore AES-256-GCM vault, repo impls
├── :core:core-sandbox            — container engine (Shroot probe / PRoot fallback), rootfs bootstrap,
│                                   Xvfb+openbox supervisor, raw shell, process/foreground-service glue
├── :core:core-agent-bridge       — AgentEngine API + OpenCodeAdapter + ClaudeCodeAdapter + config mirror
├── :core:core-mcp-server         — kotlin-sdk-server + Ktor CIO host MCP (127.0.0.1:8787/mcp)
└── :core:core-apk-sandbox        — Bcore module integration + in-process @e1 ViewTree agent (lives in :pN)
```

Rules:

- Dependencies point **down only**: `feature-* → core-* → core-common`. `core-mcp-server` depends on `core-agent-bridge`, `core-sandbox`, `core-apk-sandbox` (it exposes their capabilities as tools). No `feature-*` → `feature-*`.
- `:core:core-apk-sandbox` vendors `Bcore` as a **source module** (`includeBuild`/`project(":bcore")` with manifest trimming, §3.4).
- Every module: `minSdk 26`, `targetSdk 35`, `compileSdk 37.1`, Kotlin 2.2.x, AGP 8.x, `jvmTarget 17`.
- Versions (single source in `gradle/libs.versions.toml`): Compose BOM `2026.11.01`, `material3 1.5.0`, `markdown-renderer-m3 0.46.0`, `kotlinx-coroutines 1.10.x`, `kotlinx-serialization 1.9.x`, `ktor-server-cio 3.x`, `mcp-kotlin-sdk 0.14.0` (pinned — see RESEARCH §6: 0.16.0 needs Kotlin 2.4 metadata AGP 9.5.3 can't read), `androidx-activity-compose 1.11+`, `datastore 1.1.7`.

---

## 3. IPC contracts

Three runtimes, three channels. All local, all loopback or Binder-in-UID.

### 3.1 Host app ↔ Linux sandbox (child process tree)

- The sandbox is a **child process tree of the Foreground Service** (`SandboxService`, type `specialUse`, `foregroundServiceType` declared, persistent notification with **Stop AI** action).
- Engine selection at boot: run `<engine> --probe` → exit 0 = usable. Shroot first (kernel ≥ 5.15), PRoot otherwise. Probe result cached per `Build.FINGERPRINT` + kernel `uname -r`.
- Command execution: `ProcessBuilder` with **sanitized env** (`HOME=/root`, `PATH=/root/.local/bin:/usr/local/bin:/usr/bin:/bin`, `TERM=dumb`, `LANG=C.UTF-8`, `OPENCODE_SERVER_PASSWORD`, `OPENCODE_SERVER_USERNAME=opencode`, `ANTHROPIC_API_KEY` when set) and `directory(sandboxRoot)`. **Never** pass host env through.
- stdout/stderr are drained on IO dispatchers into ring buffers (raw shell drawer + `apk_logcat`-style diagnostics). No PTY scraping of agent output — agents are driven via REST/SSE/NDJSON (§5).
- Loopback ports (per boot, random unless pinned): host MCP `127.0.0.1:8787` (fixed), OpenCode `127.0.0.1:<ephemeral>`, Xvfb display `:1` (unix socket only).

### 3.2 Host app ↔ Bcore worker processes (`:p0` … `:pN`)

Bcore runs guest apps in child processes `:p0..:pN` (same UID). Our **ViewTree Agent** must execute *inside* those processes to touch the guest `DecorView`.

- Channel: `Messenger` (Binder, app-UID only) bound from `SandboxService` to a `ViewTreeAgentService` declared with `android:process=":pN"` (mirroring Bcore's own worker pattern).
- Envelope: `Message.what` = typed command (`SNAPSHOT`, `TAP`, `SWIPE`, `TYPE`, `KEY`, `SCREENSHOT`, `FOCUS`, `STOP`), payload = `Bundle` with `json` (kotlinx.serialization) string. Responses are `replyTo` Messenger with the same envelope.
- The agent registers `Application.ActivityLifecycleCallbacks` in `:pN` (via Bcore's `BlackBoxCore` init hook) to learn the foreground guest `Activity` (class name + `window.decorView`).
- Frame capture uses `PixelCopy.request(window, …)` on the guest window; if the guest window is not yet attached, `VirtualDisplay` + `ImageReader` fallback.

### 3.3 Host MCP server ↔ everything

- `127.0.0.1:8787/mcp` (Streamable HTTP, `mcpStreamableHttp`), **HTTP Bearer** with a random per-boot token (32 bytes, `SecureRandom`), written into both agent configs (§5.3). The MCP server is the *only* component that talks to `:pN`, the container, and Xvfb — agents never get raw host access.
- Auth gate: an `intercept(ApplicationCallPipeline.Call)` handler runs before the MCP routes; any request under `/mcp` without `Authorization: Bearer <token>` gets HTTP `401` and the call finishes — the MCP SDK never sees it. Host starts only while `SandboxService` is attached (`SandboxRuntime.serviceAttached`), stops on detach; token regenerated every boot.

### 3.4 Bcore manifest merge contract

`Bcore` ships a large `<uses-permission>` set meant for guest apps. `:app` manifest applies:

```xml
<uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" tools:node="remove" />
<!-- … all storage/SMS/GMS/telephony entries removed; final allowlist: -->
<!-- POST_NOTIFICATIONS, FOREGROUND_SERVICE(+specialUse), REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
     SYSTEM_ALERT_WINDOW(optional), INTERNET, ACCESS_NETWORK_STATE, WAKE_LOCK,
     QUERY_ALL_PACKAGES (guest app enumeration inside sandbox only) -->
```

Guest-facing permissions requested by Bcore for *guest* apps are re-requested at install time inside the virtual engine, never in our host manifest.

---

## 4. Host MCP server — tool JSON schemas

Server: `io.modelcontextprotocol:kotlin-sdk-server:0.14.0` (identical `mcpStreamableHttp`/`addTool` API under `io.modelcontextprotocol.kotlin.sdk.*`; 0.16.0 is Kotlin-2.4-built and unbuildable on AGP 9.5.3) + `io.ktor:ktor-server-cio`, route `mcpStreamableHttp`, path `/mcp`, bound `127.0.0.1:8787`. Every tool validates input against the schema below before dispatch; violations → `CallToolResult(isError=true, "invalid arguments: <path>")`.

```jsonc
// apk_install
{ "type":"object","required":["path"],"properties":{
    "path":{"type":"string","description":"Absolute path inside filesDir/sandbox (e.g. /workspace/inbox/x.apk)"} } }

// apk_uninstall / apk_launch / apk_stop
{ "type":"object","required":["packageName"],"properties":{
    "packageName":{"type":"string"} } }

// apk_list  → { apps:[{packageName,label,versionName,userId,lastLaunchedAt}] }
{ "type":"object","properties":{} }

// apk_snapshot  → { "@e1": … } numbered list, <10ms budget
{ "type":"object","properties":{
    "maxDepth":{"type":"integer","minimum":1,"maximum":40,"default":25} } }

// apk_tap  (oneOf ref | coordinates)
{ "type":"object","properties":{
    "ref":{"type":"string","pattern":"^@e[0-9]+$"},
    "x":{"type":"number"},"y":{"type":"number"} } }   // required: ref, or x+y

// apk_swipe
{ "type":"object","required":["x1","y1","x2","y2"],"properties":{
    "x1":{"type":"number"},"y1":{"type":"number"},"x2":{"type":"number"},"y2":{"type":"number"},
    "durationMs":{"type":"integer","minimum":50,"maximum":10000,"default":300} } }

// apk_type
{ "type":"object","required":["text"],"properties":{
    "ref":{"type":"string","pattern":"^@e[0-9]+$"},"text":{"type":"string"} } }

// apk_key
{ "type":"object","required":["key"],"properties":{
    "key":{"type":"string","description":"KEYCODE name, e.g. KEYCODE_ENTER, KEYCODE_BACK"} } }

// apk_screenshot → { image: <base64 webp>, width, height, refMap?: { "@e3": [x,y,w,h] } }
{ "type":"object","properties":{
    "maxWidth":{"type":"integer","default":1080},
    "format":{"type":"string","enum":["webp","png"],"default":"webp"} } }

// apk_logcat
{ "type":"object","properties":{
    "packageName":{"type":"string"},"maxLines":{"type":"integer","default":200,"maximum":5000} } }

// linux_gui_screenshot → { image: <base64 png>, display:":1" }
{ "type":"object","properties":{} }

// linux_gui_input
{ "type":"object","required":["action"],"properties":{
    "action":{"type":"string","enum":["click","type","key","drag","scroll"]},
    "x":{"type":"number"},"y":{"type":"number"},
    "text":{"type":"string"},"key":{"type":"string"},
    "x2":{"type":"number"},"y2":{"type":"number"},
    "durationMs":{"type":"integer","default":300} } }

// sandbox_status
{ "type":"object","properties":{} }
// → { engine:"shroot"|"proot", engineVersion, kernelProbe:bool, rootfs:{path,usedBytes,totalBytes},
//     runningApks:[{packageName,pid}], xvfb:{display,pid,running}, opencode:{port,healthy},
//     claude:{installed,version}, mcpTokenValid:bool, uptimeSec:number }
```

**Diff contract for `apk_tap|swipe|type|key`:** after input injection the tool waits for frame quiescence (no `Choreographer` frame callback with changed content for 150 ms, hard cap 3000 ms) and returns **only** the delta:

```jsonc
{ "ok":true, "settledMs":412,
  "diff":[ "+ @e31 button \"Checkout\"",
           "~ @e24 switch \"Dark theme\" off → on",
           "- @e18 progress \"Loading\"" ] }
```

`+` appeared, `-` left, `~` changed (`old → new`). Stable `@e` ids are re-anchored across scrolls by view identity (`View` hash + bounds + text), matching the clean-room protocol study in RESEARCH §4.

---

## 5. `AgentEngine` abstraction (`:core:core-agent-bridge`)

```kotlin
enum class EngineId { OPENCODE, CLAUDE_CODE }

data class ModelRef(val provider: String, val id: String, val displayName: String,
                    val isFree: Boolean, val contextWindow: Long?, val reasoning: Boolean)
data class ReasoningEffort(val id: String) // off|low|medium|high|max (engine-normalized)
enum class AgentMode { BUILD, PLAN }

sealed interface AgentEvent {
    data class Started(val sessionId: String) : AgentEvent
    data class Thinking(val text: String, val elapsedMs: Long, val tokens: Int?) : AgentEvent
    data class TextDelta(val text: String) : AgentEvent
    data class ToolCall(val id: String, val name: String, val inputJson: String,
                        val status: Status) : AgentEvent   // RUNNING|OK|ERROR
    data class ToolResult(val id: String, val output: String, val isError: Boolean) : AgentEvent
    data class Diff(val unified: String) : AgentEvent
    data class Usage(val input: Int, val output: Int, val costUsd: Double?) : AgentEvent
    data class Completed(val stopReason: String) : AgentEvent
    data class Failed(val code: String, val detail: String, val retryable: Boolean) : AgentEvent
}

interface AgentEngine {
    val id: EngineId
    suspend fun boot(): Result<Unit>                 // spawn server, handshake, verify prefix/auth
    suspend fun listModels(): List<ModelRef>
    suspend fun newSession(projectDir: String): String
    suspend fun send(sessionId: String, text: String, model: ModelRef?,
                     effort: ReasoningEffort?, mode: AgentMode): Flow<AgentEvent>
    suspend fun abort(sessionId: String)
    suspend fun resume(sessionId: String): String     // engine-agnostic session handle
    suspend fun health(): Health                      // UP(version) | DOWN(reason)
    suspend fun shutdown()
}
```

**OpenCodeAdapter** — spawns `opencode serve --port P --hostname 127.0.0.1` with `OPENCODE_SERVER_PASSWORD`/`OPENCODE_SERVER_USERNAME` env; handshake = probe `GET /global/health` then `GET /api/global/health` (cache winning prefix — RESEARCH §5a discrepancy); auth = HTTP Basic (`opencode:<token>`). Models via `GET /provider` + `GET /config/providers` (+ `GET /model`), `FREE` badge by `cost.input == 0` (exact upstream rule). Send = `POST /session/:id/prompt_async` + SSE `GET /event` filtered by session id; abort = `POST /session/:id/abort`. Effort variants map to per-model config overrides; `BUILD|PLAN` map to `agent=build|plan` on the message body.

**ClaudeCodeAdapter** — spawns `claude -p --input-format stream-json --output-format stream-json --verbose --include-partial-messages --replay-user-messages --session-id <uuid> [--resume <id>] --settings <json>`; NDJSON on stdin/stdout parsed into `AgentEvent` (thinking deltas → `Thinking`, `content_block_delta` → `TextDelta`, `tool_use`/`tool_result` → `ToolCall`, final `result` → `Completed`). Abort = close stdin / SIGTERM the child. `ANTHROPIC_API_KEY` injected from the Keystore vault.

**Shared brain config mirror** (runs after every boot, before first prompt; AI may edit anything afterwards — we never lock):

- Canonical skills: `/root/.sandbox-shared/skills/` — seeded with `unslop-anything` (npm tarball, SHA-256 pinned) at bootstrap.
- Symlinks: `~/.agents/skills → /root/.sandbox-shared/skills`, `~/.claude/skills → /root/.sandbox-shared/skills`.
- MCP seed: OpenCode `~/.config/opencode/opencode.json` gets `mcp.kubedroid = { type:"remote", url:"http://127.0.0.1:8787/mcp", headers:{Authorization:"Bearer <token>"} }` (shape validated at runtime; unknown fields preserved); Claude `~/.claude/.mcp.json` gets the same server with `{"type":"http","url":…,"headers":…}`. Merge = read JSON → deep-put our key → write back, **never** clobber sibling entries.
- Engine switch inside one project = same `projectDir`, same files, same MCP + skills; sessions are per-engine but resumable (`--resume` / OpenCode session id persisted in DataStore).

---

## 6. Security boundaries

```
┌──────────────────── Android app UID (u0_aXX) ────────────────────┐
│  :app / features          (UI only, no direct engine access)     │
│  SandboxService (FGS)     (owns child processes, Stop AI)        │
│   ├─ container process tree  filesDir/sandbox/{rootfs,workspace} │
│   │    └── fake root 0:0 INSIDE; host UID outside; no /sdcard    │
│   ├─ Xvfb :1 + openbox    (headless display, no real framebuffer)│
│   ├─ opencode serve       loopback + Basic token                 │
│   ├─ claude -p child      stdin/stdout NDJSON                    │
│   ├─ MCP 127.0.0.1:8787   Bearer token, tools = only host bridge │
│   └─ Bcore :pN processes  guest APKs, ViewTree agent in-process  │
│  Keystore (AES-256-GCM)   API keys, MCP/OpenCode tokens           │
└───────────────────────────────────────────────────────────────────┘
```

- **Path jail:** every path crossing an MCP tool boundary is canonicalized (`File.canonicalPath`) and must start with `filesDir/sandbox/` (or be an absolute Xvfb/geometry value). Reject otherwise with a diagnostic.
- **No shared storage mounts:** `shroot bind`/PRoot `-b` arguments are generated only from sandbox-internal paths; a unit test asserts the mount table contains no `/sdcard`, `/storage`, `/data/media`.
- **Secrets:** API keys never appear in logs, notifications, or chat payloads; vault reads are `CharArray` with zeroization; the OpenCode/Claude env vars are set only in child `ProcessBuilder.environment()`.
- **Preview lockdown:** `LivePreview` uses `pointerInput { detectTapGestures { } }` consume-all + `enabled=false` semantics; badge `AI CONTROLLED • READ-ONLY` is rendered from the same state object that gates input (single source of truth). Emergency Stop → `AgentEngine.abort()` + `Bcore stopVirtualProcess` + Xvfb input grab release, all within 1 s.
- **GPL components** (shroot, proot): out-of-process only, never linked; `NOTICE` + pinned source tag; fetched/verified by SHA-256.

---

## 7. Failure & recovery state machines

### 7.1 Bootstrapper (`feature:onboarding` → `core-sandbox`)

```
IDLE → PROBING(kernel, shroot --probe)
     → SELECT_ENGINE(shroot|proot)
     → FETCHING(asset, url, sha256, bytesDone/total, resumable Range) ──pause──► PAUSED ─resume─► FETCHING
     → VERIFYING(sha256) --mismatch--> FETCHING(retry, attempt<5)
     → INSTALLING(rootfs extract, agents, skill seed, config mirror)
     → SELF_TEST(mcp /mcp initialize+tools/list, opencode /global/health, claude --version)
     → READY
any state --fatal--> ERROR(technicalCause, retryAction) --retry--> resumes at failed step
```

- Downloads are **resumable**: `.part` files + HTTP `Range`; progress drives `LinearWavyProgressIndicator` with real byte counts; each step checkpoints to DataStore (`bootstrap_step`, `bytes_done`) so process death continues cleanly.
- **M4.5 progress model** (real-device hotfix): the progress block stays alive for *every* running stage — determinate `XX.X MB / YY.Y MB · Z.Z MB/s` for Android-side host downloads (rootfs, Node, opencode, claude — the existing resumable Range/SHA-256 downloader), a determinate package-count bar for apt (denominator from `apt-get -s`, phases parsed from `Get:`/`Unpacking:`/`Setting up`), and an indeterminate bar + live `MM:SS` timer + 3-line rolling output preview for everything else. Failures render `OutputTail` (last 15 non-empty lines of merged stdout+stderr) in the stage row, with a **Copy error** action next to Retry. Retry resumes at the failed stage; completed stages and partial downloads are never wiped.
- **M4.5 agent install**: apt ships no `nodejs`/`npm`/`imagemagick` — Node **22.24.0** arrives as the pinned official `linux-arm64` tarball extracted into `/usr/local`, OpenCode **2.5.1** and Claude Code **2.1.345** arrive as pinned standalone native binaries piped into `/usr/local/bin` (SHA-256 verified host-side); `linux_gui_screenshot` captures with `scrot` and downscales in Kotlin.
- `SELF_TEST` failure is never swallowed: shows the exact probe response (e.g. `MCP initialize: connection refused`), Retry re-runs only the failed probe.

### 7.2 Agent session

```
STOPPED → STARTING(boot engine) → STREAMING(events) → IDLE(completed)
   ▲          │                      │                   │
   │          └─Failed(retryable)─► ERROR ─retry─► STARTING
   └───────────── abort(ABORTING) ──► STOPPED
```

- Token stream buffers per session in memory (chat feed) with `derivedStateOf` auto-scroll; a `Failed` event always renders an error card with technical code + Retry (re-sends last user turn, same session).
- Engine switch while IDLE: persist transcript, boot other engine, `resume()`; while STREAMING: abort first, then switch.

### 7.3 MCP server & tools

```
STOPPED → STARTING(port bind 127.0.0.1:8787) → UP(token) → STOPPED (service detach / app stop)
              └bind-fail─► ERROR (surfaces in KubeDroidApp log; retry on next service attach)
```

Start/stop is idempotent; the app observes `SandboxRuntime.serviceAttached` and starts the host after the pipeline publishes `KUBEDROID_MCP_URL` + `KUBEDROID_MCP_TOKEN` (both also exported into every agent serve/claude spawn via `McpEndpoint.launchEnv()`). Tools registered through `ToolRegistry` of `McpToolSpec` — M5 appends `apk_*` specs without touching the host.

Tool dispatch failures return `CallToolResult(isError=true, "<tool>: <cause>")` — the agent sees the failure and the chat UI renders it as a Tool Execution Card with Retry; nothing is dropped.

### 7.4 APK sandbox (Bcore)

`INSTALLING → INSTALLED → LAUNCHING → FOREGROUND → STOPPED` per package; guest crash in `:pN` → `apk_logcat` auto-captures the trace, tool returns it, UI offers **Relaunch**. Engine dead (process killed by OEM) → Foreground Service restart loop with backoff (1s, 2s, 5s, cap 30s) and a notification action **Restart Sandbox**.

---

## 8. UI architecture notes (120 FPS discipline)

- Single-activity Compose, navigation via `NavHost`; screens = `feature-*` routes.
- Feed items are `@Immutable` domain models in a `SnapshotStateList`; `LazyColumn` keys = stable message/tool ids; tool/thinking cards fold via `derivedStateOf`.
- Markdown = `multiplatform-markdown-renderer-m3` (no WebView); code blocks = `JetBrainsMono` + copy affordance.
- Insets: every scrollable end and the composer apply `imePadding()` + `navigationBarsPadding()`; top bars `statusBarsPadding()` via `Scaffold`.
- Motion: `MotionScheme.expressive()` springs; shape morphing limited to send/stop morph button + `LoadingIndicator`; wavy indicators only for byte-progress (bootstrap) and determinate indeterminate sync states.
- JSON/IO never on main thread: `kotlinx.serialization` on `Dispatchers.Default`, file IO on `Dispatchers.IO`.
