# Phase 2 Execution Status (session handoff)

_Last updated: 2026-12-13, branch `arena/06f18990-kubedroid`, HEAD `91e1578`,
CI run `49092294362` BOTH jobs green, `v1.0.0` untagged (held by mandate)._

## DONE — PART A (4 fixes from video_1.mp4) — CI GREEN @ `1f65a9f` (run `49087593806`)

- **A1 P0 data envelope:** `OpenCodeProtocol.unwrapData(JsonElement)` (loops
  `{"data":X}`→X, passthrough) applied at every REST parse site in
  `OpenCodeAdapter` (listModels `/provider` + `/config/providers`, newSession id,
  health version). prompt/agent/model POSTs are status-only per
  openapi@v2.5.1. Tests: `OpenCodeDataEnvelopeTest` — EXACT verbatim device
  payload (`ses_49191e136ffceUeUqEDighy9K`), wrapped provider →
  `gemini-3.5-flash`, e2e v2 SSE stream via `EnvelopeTransport`.
- **A2 live catalogs:** `core/agent-bridge/.../LiveModelCatalog.kt` — per-key
  live fetch (Google `v1beta/models?key=`, OpenAI/DeepSeek/OpenRouter/Custom
  Bearer `<base>/models`, Anthropic `x-api-key` + `anthropic-version`), pure
  parsers (`parseGoogleModels` filters `generateContent`, strips `models/`;
  `parseOpenAiStyleModels` strips embedding/whisper/tts, reasoning =
  reasoner|reasoning|thinking; `parseAnthropicModels` display_name/context_window),
  per-provider last-success cache retained on failure (stale-but-real, never
  fake), status line `Could not refresh <group> models: HTTP <n>` + Retry
  (WorkspaceViewModel `modelCatalogStatus`/`retryModelCatalog` → ModelSheetContent
  `catalogStatus`/`onRetryCatalog`, string `sheet_models_retry`).
  Tests: `LiveModelCatalogTest` (6).
- **A3 dynamic logos:** `feature/workspace/.../ProviderIcons.kt` —
  `providerIconFor(provider)` (real `brand_*` drawables; null when no honest
  icon) + `heroIconFor(engineLabel)` (Claude→`brand_claude`, else null→wordmark).
  Empty-state hero switches per engine; Model sheet section headers + (then)
  header pill carried icons. Test: `DynamicLogoSelectionTest`.
- **A4 badge dismiss:** cancel NEVER touches the badge
  (`onDone = { saved -> if (saved) scope.launch { badges.refresh() }; editing = null }`
  in SettingsScreen dialog block); `ProviderBadgeState.refresh()` hardens each
  read with `runCatching{...}.getOrDefault(previous)` so transient keychain
  failures can't flip true→false. Tests added to `ProviderBadgeStateTest`
  (open→dismiss keeps gemini Configured; throwing read keeps previous).

## DONE — PART B (subset) — CI GREEN

- **B1 header + Terminal sheet** @ `7e20cdf` (run `49090681264`):
  `WorkspaceTopBar` = floating translucent scrim (Brush verticalGradient,
  statusBarsPadding, NO divider): circular drawer button | center
  Chat/Runtime pill (title + green/amber/red dot + `This phone · /workspace`,
  tap opens drawer) | circular Live Preview (tinted active) + New Chat.
  Model pill REMOVED from header (lives in composer now).
  `RawShellDrawer.kt` DELETED → `TerminalSheet.kt` (ModalBottomSheet: live
  `SandboxRuntime.shellLines` tail, auto-scroll, input → `runShell`),
  opened via menu sheet `onOpenTerminal`.
- **B2 composer** @ `7e20cdf`: `Composer.kt` reworked — ModelChip (real icon,
  opens unified picker), PlanMenuChip popover (Plan|Build + access scope
  `Full Access` / `Specific Folder · path` from `SandboxRuntime.workspaceBind`),
  Thinking pill unchanged (≥2 levels), floating scroll-to-bottom (hoisted
  `feedListState` → `ChatFeed(listState=...)`), ContextRing (Canvas arc,
  `state.contextUsedTokens` = last AssistantMessage.inputTokens →
  percent vs `selectedModel.contextWindow`, hidden until real usage; tap →
  breakdown + `/compact` → `viewModel.slashCompact()`), mid-reply queue
  (queue button while streaming → chip with `Send now` = abort+flush; auto-flush
  on `!streaming` via `LaunchedEffect`), `/`+attach+send/stop unchanged.
  **Multimodal:** `AgentEngine.send(..., files: List<String> = emptyList())`
  (both adapters: OpenCodeAdapter → `promptBody(text, files)` builds
  openapi@v2.5.1 `PromptInput.FileAttachment {uri: file://…, name}`;
  ClaudeCodeAdapter takes+ignores honestly). WorkspaceScreen no longer appends
  `[attachment: path]` text; `OutgoingTurn.attachments` flow into `startTurn`.
  Guard: `P0ComposerLayoutGuardTest` reworked (root Surface slice no
  weight/fillMaxHeight/fillMaxSize; ModelChip/queue/ring presence; Terminal
  sheet replaces RawShellDrawer; maxLines=5).
- **B4 preview** @ `91e1578` (run `49092294362`): portrait frames
  `ContentScale.FillBounds` (fill, no crop), landscape Fit; shared
  `TapBusOverlay(surface, ImageBitmap)` used by sheet + fullscreen; 1-tap
  fullscreen `Dialog(DialogProperties(usePlatformDefaultWidth=false))` with
  Exit pill + Emergency Stop; new `core/design/drawable/maximize.xml`.
  **xsetroot polish landed:** `SandboxSupervisor.startDesktop` best-effort
  `DISPLAY=:1 xsetroot -solid '#14161B'` after openbox is up.

## REMAINING — PART B (next session, in this order)

1. **B3 threaded execution timeline** (`feature/workspace/FeedItems.kt` +
   ChatController/ChatModels): collapsible `✓ Completed · N tool calls · M
   messages ⌃` groups (pulsing+timer while running), guide line,
   `Thinking · preview ⌄`, `Ran N commands · Read M files` with tappable
   24dp thumbnails → fullscreen pinch-zoom, `Run · command ⌄`; borderless
   full-bleed Markdown on OLED; dark code pills; `CodeBlockCard` + language +
   Copy; footer Copy/Share/Fork/Regenerate + `duration · N steps >`.
   Existing pieces: AssistantMessage.tools already tracks tool calls with
   output; UserMessage/AssistantMessage/FeedItem shapes in ChatModels.kt.
2. **B5 Room persistence + drawer** (biggest): new Room DB (entity per the
   mandate field list: id, title, engine, modelId, authSource, workDir,
   status RUNNING/PENDING/IDLE, unread, parentChatId, createdAt/updatedAt,
   inputTokens, outputTokens, costUsd, serialized turns/tool steps,
   remoteSessionId) + DAO + tests (multi-session, All|Running|Pending|Unread
   filters, nested subagent tree); drawer = `+ New chat` + search + filter
   chips + date groups (Today/Yesterday/Previous) + provider icons + nested
   subagents + per-chat `...` sheet (AGENTS.md editor, linked folder,
   memory inspect/export, rename, delete) + pinned dock (runtime pill +
   Terminal + Settings). Note: gradle needs `androidx.room` deps (ksp or
   no-codegen alternative) — check existing deps first; menu sheet
   `WorkspaceMenuSheet` is the current drawer stand-in.

## Verification gates (each push)

- `npx unslop-anything detect --fail-on noticeable` at 0 (CI job 1).
- Unit tests + signed ARM64 APKs (CI job 2) — both GREEN.
- Test forensics: `gh api .../check-runs/<jobId>/annotations` (logs are
  blob-blocked); annotations carry `e: file:` compile errors and FAILED names.
- Watch runs with `gh run watch <id> --exit-status` (never pipe away exit code).
- Hold `v1.0.0`. Do NOT regress: health probe, Live Preview shot.png
  @1280×720 1fps, no BindException, unwrapData everywhere.

## Durable API facts from this session

- `AgentEngine.send(sessionId, text, model, effort, mode, files = emptyList())`
  — test FakeEngines MUST override with the `files` param.
- `WorkspaceUiState.contextUsedTokens: Long?` (inputTokens is `Int?` → toLong).
- `Brush` = `androidx.compose.ui.graphics.Brush` (NOT foundation).
- `Dialog` fullscreen = `properties = DialogProperties(usePlatformDefaultWidth = false)`.
- Frame state is `ImageBitmap`, not `android.graphics.Bitmap`.
- Overridden interface methods inherit default parameter values — but every
  override must DECLARE the full parameter list.
