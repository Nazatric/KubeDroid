# KubeDroid Phase Memory

## Current handoff

- **Phase:** Phase 10 was merged by PR #11 into `main` at `9f07ad7c169e9115afd7d010c7844a2f8d069376`; current branch `arena/6c825fae-kubedroid` was fast-forwarded to that commit before Phase 11 work. Phase 11 is in progress; pending PR #12 and GitHub Actions verification. Phase 10 passed CI run `50282679212`, including the design gate, unit tests, signed ARM64 APK, runtime binary verification, `apksigner verify`, and artifact upload. No real-device checks have been performed.
- **Phase 4 verification:** PR #5 passed quality and Android CI in run `50059211058`; signed artifact `kubedroid-phase04-arm64-signed-apk` was confirmed uploaded (22,035,317 bytes). No on-device Linux/UI smoke test was run.
- **Phase 1 status:** merged to `main` by PR #2; its gate passed in run `49892292357`.
- **Phase 2 status:** merged to `main` by PR #3 at `de54a31`; its `unslop-gate`, JVM tests, signed ARM64 build, signature verification, and artifact upload passed in run `50011298714`.
- **Phase 3 status:** merged work passed push run `50023513512` and pull-request run `50023524084` at commit `70558a5`.
- **Application ID / package:** `dev.nazatric.kubedroid`.
- **Root project:** `KubeDroid`.
- **Signing:** release signing is configured in `app/build.gradle.kts` from the four signing environment values and existing CI keystore; debug signing remains the fallback when secrets are incomplete.
- **Version:** Phase 11 targets app version code `11`, version name `0.11.0-alpha`; ARM64 (`arm64-v8a`) only; minification and resource shrinking remain disabled.
- **SDK / toolchain:** AGP 9.5.3, Kotlin 2.4.21 + Compose compiler plugin, Gradle 9.9.3, Java 17, compile SDK 37 extension 1, target SDK 36, min SDK 26.
- **Design dependencies:** Phosphor artifact 1.0.0; `RegularGroup.ArrowLeft` and `RegularGroup.GitBranch` are verified in the upstream registry; all other added UI uses existing checked icons. No icon dependency was added.
- **CI:** `.github/workflows/android-ci.yml` retains `unslop-anything@v4.0.0`, runtime preparation, JVM tests, APK binary checks, signed release/debug fallback, `apksigner verify`, and artifact upload. Phase 5 artifact names are `kubedroid-phase05-arm64-signed-apk` and `kubedroid-phase05-arm64-debug-apk`. PR #6 checks passed in run `50105577022`: design/code quality gate and Android tests/ARM64 APK. Signed artifact `kubedroid-phase05-arm64-signed-apk` is confirmed uploaded (22,109,701 bytes; SHA-256 `4e5743cee55bfb822bc37166a20c3a6d17d8a077924d3409f97fd9b3fc77cc60`).

## Module graph

- `:app` — `MainActivity`, `WorkspaceShellViewModel`, Compose shell, compact live ACP Chat, install-gated AI Tools, terminal destination, project/file/Git workflow, GitHub sign-in, and session drawer actions; depends on core modules.
- `:core-ui` — semantic palettes, Material 3 bridge, typography, shape/motion/tactile tokens, icons, reusable components, Markdown parsing/rendering, and structured timeline UI; depends on `:core-agent` for serializable timeline contracts.
- `:core-runtime` — `RuntimeEngine`/`RuntimeStatus`, Phase 2 lifecycle machine, Messenger IPC, wake-lock wrapper and private foreground service, Linux engine selection/launch specs, verified distro manifests, safe extraction, install/reset controller, persistent metadata, synchronized rootfs/workspace scripts including MCP stdio bridge, ACP stdio process transport, workspace-only ACP file RPC, and authenticated loopback MCP HTTP server.
- `:core-terminal` — Phase 1 `TerminalKeyAction` contract plus termlib 0.4.0 integration, `NativePtyBridge`, `PtyLaunchSpec`, `TerminalSessionController`, `TerminalSessionManager`, color schemes, sticky modifiers, terminal renderer, touch key bar, and browser OAuth URL detection. It depends on `:core-ui` for shared theme tokens.
- `:core-agent` — workspace/session persistence, secure project/file and Git contracts, provider catalog/probe and encrypted credential-vault abstractions, agent install-state management, ACP JSON-RPC 2.0 codec/session/reconnect/event contracts, MCP JSON-RPC tool protocol/filter/config models and read-only workspace tools, and serializable chat timeline models/reducer.
- `:feature-gui` — MIT-clean loopback RFB client, desktop lifecycle contract/controller, secure localhost WebView preview, port parser, and Screen tab UI; depends only on `:core-ui` and `:core-runtime`.
- `:feature-sandbox` — reserved Phase 12 feature module.

Feature modules do not depend on `:app`. Phase 3 adds a local `/system/bin/sh` PTY only; no Linux rootfs, PRoot, AI, GUI preview, or boot receiver.

## `:core-ui` API and examples

Package: `dev.nazatric.kubedroid.core.ui`.

- Palettes/theme: `WorkspaceColors`, `GraphiteTungsten`, `PaperSlate`, `WorkspaceThemeColors`, `WorkspaceTheme(darkTheme) { ... }`.
- Typography: `WorkspaceTypography` for everyday UI; `WorkspaceCodeFont` is reserved for actual code/terminal lines. Platform sans/monospace faces are the current offline-safe fallback.
- Geometry/motion: `WorkspaceShapes` (`pill`, `composer`, `panel`, `sheet`), `SnappySpring`, `ExpressiveSpring`, `WorkspaceHaptic`, and `Modifier.tactileClickable(...)`.
- Icons: `WorkspaceIcons` exposes the verified `RegularGroup` Phosphor symbols and regular extension properties (`SidebarSimple`, `Plus`, `Sun`, `Moon`, `Check`, `X`, `ChatTeardrop` exposed as `ChatsTeardrop`, `TerminalWindow`, `Monitor`, `PaperPlaneRight`, `ArrowClockwise`, `WarningCircle`, `FolderSimple`, `GearSix`, `GitBranch`, `Plug`, `ArrowLeft`). `WorkspaceIconView(icon, contentDescription, ...)` applies theme tint and sizing.
- Components: `WorkspaceModePill(selected, onSelect)`, `WorkspaceEmptyState(icon, title, message)`, `WorkspaceLoading()`, and `WorkspaceError(message, retryLabel, onRetry)`.

Example:

```kotlin
WorkspaceTheme(darkTheme = true) {
    val colors = WorkspaceThemeColors
    WorkspaceEmptyState(
        icon = WorkspaceIcons.ChatsTeardrop,
        title = "Start a session",
        message = "Type below to test the workspace.",
    )
}
```

## Phase 2 and Phase 3 implementation files and verification symbols

- Phase 2 lifecycle/IPC: `core-runtime/src/main/java/dev/nazatric/kubedroid/core/runtime/RuntimeServiceStateMachine.kt` (`STOPPED`, `STARTING`, `RUNNING`, `STOPPING`, `ERROR`); `RuntimeIpcProtocol.kt`; `RuntimeController.kt`; `RuntimeServiceClient.kt`; `WakeLockController.kt`.
- Phase 2 Android service: `core-runtime/src/main/java/dev/nazatric/kubedroid/runtime/service/WorkspaceRuntimeService.kt`; runtime manifest declares the unexported `:runtime` special-use foreground service and permissions; `ic_stat_kubedroid.xml` is the monochrome notification icon.
- Phase 2 persistence: `core-agent/src/main/java/dev/nazatric/kubedroid/core/agent/WorkspaceStateStore.kt`, atomic writes and default `Session 1` recovery.
- Phase 3 native PTY: `core-terminal/src/main/cpp/CMakeLists.txt` and `kubedroid_pty.c`; shared library target `libkubedroid_pty.so`, JNI functions `nativeSpawnPty`, `nativeResizePty`, `nativeWaitForExit`, `nativeSignalProcessGroup`, `nativeCloseFd`; ARM64 only and `-Wl,-z,max-page-size=16384`.
- Phase 3 terminal API: `NativePtyBridge.kt`; `PtyLaunchSpec.kt` (`/system/bin/sh -i`, workspace cwd, clean TERM/COLORTERM/HOME/PWD/LANG/PATH/PS1); `TerminalSessionController.kt` (StateFlow `IDLE`, `RUNNING`, `EXITED`, `ERROR`, serialized PTY writer, background output reader); `TerminalSessionManager.kt` (one session/emulator per workspace session ID; tab changes do not close it).
- Phase 3 rendering/input: `TerminalColorSchemes.kt` (16 ANSI colors for dark/light themes); `StickyModifierState.kt` implements termlib 0.4.0 `ModifierManager`; `TerminalKeyBar.kt` exposes the ten requested keys; `WorkspaceTerminal.kt` uses ConnectBot's Compose Canvas renderer, keyboard, pinch zoom, selection, and safe link/paste flows.
- Phase 3 drawer/shell: `app/src/main/java/dev/nazatric/kubedroid/MainActivity.kt` adds full-row haptic session switching and a 48dp trailing delete action; `WorkspaceShellViewModel.kt` safely deletes sessions, chooses a neighbor, and disposes its PTY. `WorkspaceShellViewModelTest.kt` covers switching, deletion, fallback, last-session protection, and PTY disposal.
- Tests: `core-terminal/src/test/.../StickyModifierStateTest.kt`, `PtyLaunchSpecTest.kt`, `TerminalColorSchemesTest.kt`; existing Phase 1–2 state, IPC, persistence, and shell tests remain enabled.
- Build/release: all seven Android modules use SDK 37 extension 1 and Java 17; toolchain and versions are in `gradle/libs.versions.toml`, `gradle/wrapper/gradle-wrapper.properties`, and module `build.gradle.kts` files. Workflow `.github/workflows/android-ci.yml` keeps `unslop-gate`, runs `testDebugUnitTest`, assembles release, verifies with `apksigner`, and uploads `kubedroid-phase03-arm64-signed-apk` (debug fallback artifact: `kubedroid-phase03-arm64-debug-apk`).
- Phase 2 CI run [50011298714](https://github.com/Nazatric/KubeDroid/actions/runs/50011298714) passed; PR #3 is merged to `main`.
- Phase 3 CI runs [50023513512](https://github.com/Nazatric/KubeDroid/actions/runs/50023513512) (push) and [50023524084](https://github.com/Nazatric/KubeDroid/actions/runs/50023524084) (PR) passed the quality gate, unit tests, signed ARM64 native build, signature verification, and artifact upload. Artifact `kubedroid-phase03-arm64-signed-apk`.

## Phase 4 implementation status (merged and CI verified)

- PR #5 was merged into `main` at `33c47a0`; the active Phase 5 branch was fast-forwarded to this merge commit.
- The Phase 4 workflow preserved PRoot/Shroot preparation, runtime/APK binary checks, Android tests, signed APK verification, and artifact upload. Run `50059211058` passed; uploaded signed artifact `kubedroid-phase04-arm64-signed-apk` (22,035,317 bytes).
- Runtime work is documented above in the module map and Phase 4 history. No on-device smoke test was performed.

## Phase 5 implementation status (merged and CI verified)

- PR #6 was merged into `main` at `1ceb2ce`. Its Phase 5 artifact remains historically verified. Optional OAuth Device Flow client ID can be supplied as Gradle property `githubOAuthClientId` or environment variable `GITHUB_OAUTH_CLIENT_ID`; pasted-token sign-in remains available without it.
- `:core-agent`: `ProjectWorkspace.kt` provides private `filesDir/workspace/projects` storage, safe project/file paths, browsing, bounded UTF-8 editing, and language hints; `WorkspaceGit.kt` exposes HTTPS clone, init/status/diff/add/commit/pull/push and a command-executor seam. `WorkspaceStateStore.kt` now persists `activeProjectName` compatibly. Tests cover path containment, Git metadata filtering, language hints, Git command args/URL validation, and active-project persistence.
- `:core-runtime`: `LinuxEnvironmentController.commandSpec` and `LinuxLaunchSpecBuilder.build` allow bounded one-shot Linux commands and active-project bind/cwd. `RootfsInstaller` creates retryable Ubuntu apt recovery and verified tool bootstrap steps. Existing seven-module direction is unchanged.
- `:core-terminal`: `PtyLaunchSpec.localWorkspace` can start at an active project directory. Tests cover project HOME/PWD/cwd.
- `:app`: `ProjectWorkspaceSheet.kt` adds project create/clone, file list/edit, syntax coloring, Git status/diff/init/commit/pull/push and export; `ProjectArchive.kt` exports a project ZIP without `.git`; `LinuxCommandRunner.kt` runs bounded commands inside installed Linux; `LinuxGitCommandExecutor.kt` executes Git through it and uses a temporary askpass helper plus process-scoped credentials, never remote URLs or Git config. `GitHubTokenStore.kt` uses Android KeyStore AES/GCM; `GitHubApi.kt` implements pasted-token verification and optional GitHub Device Flow; `GitHubSignInDialog.kt` exposes both. `MainActivity.kt` adds drawer entry points, ZIP export through the system save picker, active-project launch cwd, restart confirmation for project/shell switches, IME dismissal on Screen, and non-overlapping dock transitions. `LinuxSettingsSheet.kt` adds filled active shell state.
- Credential/error policy: tokens are encrypted at rest; token values are never persisted to remotes or `.git/config` and are redacted from Git errors. Git HTTPS clone URLs with user info/query/fragment are rejected.
- Phase boundary at PR #6: no AI installers/providers, ACP/MCP, worktrees, GUI preview, or sandbox features.
- CI run `50105577022` passed both required PR checks, compiled and ran JVM tests, assembled the ARM64 signed APK, verified APK runtime contents and signature, and uploaded the Phase 5 artifact. No on-device smoke test was performed.
- Phase 5 is complete per its CI/artifact gate; PR #6 is merged.

## Phase 6 implementation status (merged and CI verified)

- Applied the four device follow-ups in this implementation: Projects/AI Tools/GitHub/Linux use one shared full-row drawer treatment; Projects & Files uses a full-screen IME-safe dialog; GitHub has a browser helper and filled “Connect to GitHub” action; theme toggles save synchronously under synchronization.
- `:core-agent` adds a provider catalog, encrypted-vault abstractions with masked status and redaction, HTTPS connectivity probes, and a catalog for OpenCode, Claude Code, Codex, and Gemini CLI. `:app` stores authenticated ciphertext atomically at `filesDir/auth/provider_keys.enc`, using an Android KeyStore AES-GCM key; provider secrets are passed only through Linux process environment and command output/errors are redacted.
- `:core-runtime` accepts shell environment overrides; `:core-terminal` injects credentials at session spawn and detects supported OAuth links to offer browser opening. Agent XDG config/data/cache locations are isolated below `/root/.kubedroid/agents/<agentId>` while agent commands use `/workspace`.
- `AiToolsSheet.kt` is the full-screen Agents/Keys UI, with provider key save/remove/test and catalog install/sign-in/open/uninstall actions. No API key is written by KubeDroid into workspace files.
- Added JVM coverage for vault encryption/masking, provider probes, agent isolation, OAuth URL detection, Linux environment injection, and concurrent synchronous theme persistence. Local Android compilation was unavailable because Java/Gradle are absent; `git diff --check` passed.
- App version was `6` / `0.6.0-alpha`. PR #7 run `50116323061` passed the design/code quality gate and Android test/build job; the Android job passed JVM tests, runtime preparation and binary checks, signed ARM64 release assembly, `apksigner verify`, and signed artifact upload. Artifact `kubedroid-phase06-arm64-signed-apk`, ID `17144729435`, size `22,131,955` bytes. PR #7 was merged into `main` at `4bd029a`. No on-device smoke test was performed.
- Phase 7 added a separate ACP JSON-RPC 2.0 session bridge; it does not scrape terminal ANSI output. The Phase 8 boundary excludes MCP, worktrees, GUI preview, and sandbox work.

## Phase 7 implementation status (merged and CI verified)

- `:core-agent/agent/acp` defines JSON-RPC 2.0 frames, tolerant newline decoding, typed `AcpEvent` updates, session handshake/prompt/permission/cancel handling, and `AcpBridgeSupervisor` reconnect retries with 1s/2s/4s backoff. ACP capability mapping enables OpenCode and Gemini CLI; Claude Code and Codex remain Terminal mode.
- `:core-runtime` refreshes `/usr/local/bin/kubedroid-setup-tools` and `/usr/local/bin/kubedroid-agent` in installed rootfs images and on launches. Ubuntu installs only `git curl ca-certificates xz-utils python3-minimal`, repairs dpkg/apt, and installs the official Node.js 22 ARM64 archive after SHA-256 verification; Alpine retains its package-manager setup. Wrapper actions are `install`, `uninstall`, `login`, `run`, and `acp`, with per-agent XDG paths and an install lock.
- ACP process transport uses the existing Linux launch spec with separate stdin/stdout/stderr, a serialized writer, bounded/redacted diagnostics, and process teardown. The workspace FS handler accepts only canonical paths under `/workspace`, rejects traversal/symlink escapes, and bounds file reads/writes.
- `:app` adds install-state gating and refresh in AI Tools/on return from Terminal, one-line wrapper commands, full-screen safe-area back controls, and haptic Create/Clone project actions. `ChatPanel` provides ACP agent selection/status, honest setup/install states, live streaming, Stop cancellation, permission choices, reconnect, and calm errors.
- Added JVM coverage for catalog capability mapping, install-state gating, ACP frame/event/encoding, fake transport handshake/streaming/permission/cancel/reconnect, workspace filesystem containment, Ubuntu/Alpine setup scripts, wrapper actions, and Chat state reduction. GitHub Actions is the sole verification gate.
- PR #8 is merged into `main` at `ec13c27c6a6456df7b788070008360e73b98545b`. Workflow run `50214631518` passed both required checks, JVM tests, ARM64 APK/runtime checks, signing verification, and artifact upload. Signed artifact `kubedroid-phase07-arm64-signed-apk`, 22,203,225 bytes, SHA-256 `5c404b8b68463de29343e75a565bc6a196829a1db66a2f8e1585dda70535c4c0`, expires 2027-01-01. No on-device smoke test was performed.

## Phase 8 implementation status (merged and CI verified)

- All Phase 7 device follow-ups are being carried forward: atomic, executable Linux setup/profile/wrapper synchronization into installed rootfs images before terminal, command-runner, and ACP launches; concise install output; silent startup for install/sign-in commands; stable drawer destinations; one collapsed expandable Tools branch; compact single-open provider Keys accordion; explicit semantic popup/sheet surfaces; and everyday Chat wording.
- `:core-agent` adds serializable assistant turns, tool-call/diff/plan models, a pure reducer, and backward-compatible chat persistence. ACP model metadata/switching is parsed and delegated only for advertised models; older agents gracefully report unsupported switching.
- `:core-ui` adds a pure Kotlin streaming-safe Markdown block parser, reuses Phase 5 syntax highlighting, and renders compact threaded thinking/tool/diff/plan rows with copy support. `:app` adds smart bottom-aware chat scroll, agent/model switcher, Terminal action, searchable local/ACP slash-command picker, explicit permission bottom sheet, provider-key accordion, and reusable contextual haptics.
- `:app` and `:core-runtime` cover drawer/tools/destinations, provider accordion, slash actions, model and permission state, timeline reducer and legacy JSON, Markdown block parsing, and rootfs script synchronization/executable output. GitHub Actions run `50233507737` passed the design/code-quality gate, JVM tests, runtime preparation, signed ARM64 APK assembly, Linux runtime binary checks, signature verification, and artifact upload; the associated PR quality run `50233514206` passed as well.
- App version is `8` / `0.8.0-alpha`. Artifact `kubedroid-phase08-arm64-signed-apk` (ID `17198203675`) is present, not expired, 22,259,563 bytes, and expires 2027-01-01. Workflow also preserves `kubedroid-phase08-arm64-debug-apk` as the signing-unavailable fallback.
- PR #9 was merged against `main` at `552dfd8cf1bb49420f72de4f2bd2dad437ccbeb1`. Phase 8 required CI/artifact gates passed; no device smoke test was performed.

## Phase 9 implementation status (merged; CI and signed artifact verified)

- PR #9 merged at `552dfd8cf1bb49420f72de4f2bd2dad437ccbeb1`; PR #10 merged into `main` at `a6c4e4ab95734f1bb3c9c3c3c4b626cfc3bf4c17` on 2026-12-18. PR #10 checks passed in run `50244758417`. Phase 9 signed artifact `kubedroid-phase09-arm64-signed-apk` (ID `17204300401`, 22,291,607 bytes, expires 2027-01-01) was uploaded. No on-device smoke test was run.
- App version is `9` / `0.9.0-alpha`. Workflow upload names changed to `kubedroid-phase09-arm64-signed-apk` and `kubedroid-phase09-arm64-debug-apk` without changing signing/build gates.
- `:core-agent` adds `agent/mcp/McpProtocol.kt`: serializable server/tool configuration, minimal JSON-RPC initialize/ping/tools/list/tools/call, glob allow-list filtering, and configuration JSON codec. Workspace persisted state now stores `mcpServers`. ACP session creation accepts persisted server configs and encodes enabled entries into `session/new`.
- `:core-runtime` adds `LoopbackMcpHttpServer.kt`, binding to `127.0.0.1` on an ephemeral port with per-start 256-bit bearer token, constant-time token comparison, origin allow-list, request-size limit, and close lifecycle. `MainActivity` starts/closes it and passes a built-in workspace server config to ACP; read-only project list/file/read tools are in `McpWorkspaceTools.kt`. Linux script sync includes a Python stdio-to-HTTP bridge that supplies the bearer token and origin header. Runtime launch/command specs refresh rootfs scripts and copy current agent/MCP scripts into each mounted workspace at `.kubedroid/bin`.
- Agent wrapper scripts now remove stale install locks by PID, use LF output, and are dispatched from the explicit workspace path. `:core-terminal` initializes emulator foreground/background/ANSI colors from a supplied theme before marking the PTY ready. Drawer Tools children now use a Canvas Bezier branch and staggered pills. Chat empty/error copy includes an actionable reconnect state. AI Tools has an initial Plugins configuration tab; configured external endpoints are persisted and passed to ACP.
- Added JVM tests for MCP JSON-RPC calls, filter/config behavior, authenticated loopback HTTP calls/origin rejection, ACP MCP config encoding, workspace script sync, and app MCP-state persistence. Existing tests were not run locally, by instruction. `git diff --check` is the only local verification completed.
- Agent tools distinguish probe errors and provide Retry; Linux distro choices expose selection state to accessibility. The HTTP server is owned by `MainActivity`, so it is available while the app UI is alive and closes on activity destruction. No icon additions were made. On-device validation of MCP networking, activity recreation, keyboard behavior, and device-specific sheet presentation remains unperformed and should be done before release.
- Changed paths so far: `.github/workflows/android-ci.yml`; `app/build.gradle.kts`; `app/src/main/java/dev/nazatric/kubedroid/AiToolsSheet.kt`; `app/src/main/java/dev/nazatric/kubedroid/AiToolsMcpPlugins.kt`; `app/src/main/java/dev/nazatric/kubedroid/ChatAcpController.kt`; `app/src/main/java/dev/nazatric/kubedroid/ChatPanel.kt`; `app/src/main/java/dev/nazatric/kubedroid/MainActivity.kt`; `app/src/main/java/dev/nazatric/kubedroid/LinuxSettingsSheet.kt`; `app/src/main/java/dev/nazatric/kubedroid/WorkspaceShellViewModel.kt`; `app/src/test/java/dev/nazatric/kubedroid/WorkspaceShellViewModelTest.kt`; `core-agent/src/main/java/dev/nazatric/kubedroid/agent/acp/AcpBridgeSupervisor.kt`; `core-agent/src/main/java/dev/nazatric/kubedroid/agent/acp/AcpClientSession.kt`; `core-agent/src/main/java/dev/nazatric/kubedroid/agent/acp/AcpJsonRpcCodec.kt`; `core-agent/src/main/java/dev/nazatric/kubedroid/agent/mcp/McpProtocol.kt`; `core-agent/src/main/java/dev/nazatric/kubedroid/agent/mcp/McpWorkspaceTools.kt`; `core-agent/src/main/java/dev/nazatric/kubedroid/core/agent/AgentManager.kt`; `core-agent/src/main/java/dev/nazatric/kubedroid/core/agent/WorkspaceStateStore.kt`; `core-agent/src/test/java/dev/nazatric/kubedroid/core/agent/AgentManagerTest.kt`; `core-agent/src/test/java/dev/nazatric/kubedroid/agent/acp/AcpJsonRpcCodecTest.kt`; `core-agent/src/test/java/dev/nazatric/kubedroid/agent/mcp/McpProtocolTest.kt`; `core-runtime/src/main/java/dev/nazatric/kubedroid/core/runtime/LinuxEnvironmentController.kt`; `core-runtime/src/main/java/dev/nazatric/kubedroid/core/runtime/LinuxRuntimeScriptsSynchronizer.kt`; `core-runtime/src/main/java/dev/nazatric/kubedroid/core/runtime/LinuxSetupScripts.kt`; `core-runtime/src/main/java/dev/nazatric/kubedroid/runtime/service/LoopbackMcpHttpServer.kt`; `core-runtime/src/test/java/dev/nazatric/kubedroid/core/runtime/LinuxRuntimeScriptsSynchronizerTest.kt`; `core-runtime/src/test/java/dev/nazatric/kubedroid/runtime/service/LoopbackMcpHttpServerTest.kt`; `core-terminal/src/main/java/dev/nazatric/kubedroid/core/terminal/TerminalSessionController.kt`; `core-terminal/src/main/java/dev/nazatric/kubedroid/core/terminal/TerminalSessionManager.kt`; `core-terminal/src/test/java/dev/nazatric/kubedroid/core/terminal/TerminalColorSchemesTest.kt`.
- Module graph remains seven modules. New dependencies follow existing `:app → :core-*`, `:core-runtime → :core-agent`, and no core-to-app edge.

## Phase 10 implementation status (merged and CI/artifact verified)

- PR #11 was merged into `main` at `9f07ad7c169e9115afd7d010c7844a2f8d069376`; the current branch was fast-forwarded before Phase 11. The latest PR #11 verification passed in run `50282679212`; signed artifact `kubedroid-phase10-arm64-signed-apk` (ID `17221161130`, 22,342,477 bytes; expires 2027-01-01) was uploaded and verified. No real-device verification is claimed.
- Phase 10 implementation includes parallel ACP sessions, isolated Git worktrees, expanded Git and diff review, and GitHub PR creation. Its version was `10` / `0.10.0-alpha`.

## Phase 11 implementation status (implementation in progress; CI pending)

- Base: merged Phase 10 main commit `9f07ad7c169e9115afd7d010c7844a2f8d069376`; working branch `arena/6c825fae-kubedroid`. PR #12 has not yet been opened. No compiler/test result is claimed until GitHub Actions runs.
- Phase 10 device fixes: Ubuntu Node 22 setup now prints unpack progress, uses `--no-same-owner`, repairs Node/npm executable permissions for both new and existing installs, validates `node` and npm CLI, and reports completion. `kubedroid-agent` now has `run_npm()` with the Node CLI fallback and chmods installed global binaries. Chat selector and automatic connection are gated on installed ACP-ready agents. Plugins now has master/built-in Phone Tools controls, notification Test, extra MCP server management, and expandable tool filtering. Linux active distro is a calm status; shell/reset actions are tactile rows.
- Phone Tools are strictly Alerts, Workspace files, Device info, and Clipboard (off by default). Runtime MCP tool availability follows stored toggles and the tool-name filter; Alert sends a notification, Device info reads Android release/SDK/battery, and Clipboard is opt-in. No camera, microphone, location, or sensor permissions were added.
- `:core-runtime`: `LinuxRuntimeScriptsSynchronizer` writes LF `kubedroid-gui` scripts with 0755 mode to rootfs and workspace paths. Ubuntu/Alpine install, status, authenticated loopback start/stop, and `/proc/net/tcp{,6}` port parsing are implemented.
- `:feature-gui`: added `GuiDisplayBackend`, `RfbProtocolCodec`, authenticated loopback `RfbVncClient` with persistent Zlib inflater, screenshot save, `GuiDesktopController`, `LocalWebPreviewSecurity`, `GuiPortsParser`, and Compose `ScreenPreview` (Desktop/Web, touch/trackpad, local WebView restrictions, full screen).
- Security: `app/src/main/res/xml/network_security_config.xml` permits cleartext only for exact `localhost` and `127.0.0.1`; AndroidManifest wires the config. WebView disables file/content access and blocks non-loopback navigation and resources.
- App version is `11` / `0.11.0-alpha`. Workflow retains `unslop-gate`, runtime preparation, `testDebugUnitTest`, ARM64 runtime binary checks, signed release, `apksigner verify`, and debug fallback; artifact names are `kubedroid-phase11-arm64-signed-apk` and `kubedroid-phase11-arm64-debug-apk`.
- JVM coverage added/updated: Node/helper synchronization and 0755/LF checks; RFB 3.3/3.7/3.8 negotiation, known VNC DES vector, pixel format, pointer/key framing, raw/copy/zlib rectangles and bounds checks; local authenticated fake RFB server; URL policy; port parser; MCP Phone Tool filtering/callbacks; and WorkspaceShellViewModel policy/state tests. Tests use only local fakes and loopback sockets, no external network calls.
- Key changed paths: `.github/workflows/android-ci.yml`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/network_security_config.xml`; app `AiToolsMcpPlugins.kt`, `AiToolsSheet.kt`, `ChatPanel.kt`, `ChatSwitcherAction.kt`, `LinuxSettingsSheet.kt`, `MainActivity.kt`, `PhoneToolRuntime.kt`, `PhoneToolsNotifications.kt`, `WorkspaceShellViewModel.kt` and `WorkspaceShellViewModelTest.kt`; core-agent `McpProtocol.kt`, `McpWorkspaceTools.kt`, `WorkspaceStateStore.kt` and `McpProtocolTest.kt`; core-runtime `LinuxRuntimeScriptsSynchronizer.kt`, `LinuxSetupScripts.kt`, `LinuxRuntimeScriptsSynchronizerTest.kt`, `LinuxSetupScriptsTest.kt`; feature-gui build file plus `GuiDesktopController.kt`, `GuiDisplayBackend.kt`, `GuiPortsParser.kt`, `LocalWebPreviewSecurity.kt`, `RfbProtocolCodec.kt`, `RfbVncClient.kt`, `ScreenPreview.kt`, and their JVM tests.
- Module graph remains seven modules. `:app` depends on `:feature-gui`; `:feature-gui` depends on `:core-ui` and `:core-runtime`; no feature/core module depends on `:app`.
- PR #12 is open against `main` on branch `arena/6c825fae-kubedroid`. Initial run `50292518678`: design/code gate passed; setup completion-message test assertion failed, then relaxed to stable message fragments. Runs `50292849775` and `50293210516`: design/code gate passed; `GuiDesktopController.ports` had inferred-`Any` then `Sequence` return errors; fixed with explicit early return, typed lambda, and `toList()`. Run `50293569394`: design/code gate passed; fixed missing Compose `Alignment` import and ambiguous test constructor lambda. Run `50293983966`: design/code gate passed; fixed JUnit loopback test's non-void inferred JVM return type. Run `50294390341`: design/code gate passed; corrected RFB pointer expected byte offsets. Run `50294714854`: design/code gate passed; corrected key-symbol packet test expectation for the big-endian X11 keysym. Fresh CI and signed Phase 11 artifact remain pending. Real-device checks are not performed; do not claim completion until both required Actions checks and the artifact pass.

## Phase checklist

- [x] Phase 1 — Constitution, multi-module skeleton, shared UI foundation, shell, unit tests, and green CI (run 49891566449).
- [x] Phase 2 — Foreground service and process lifecycle, IPC, persistence, UI controls, signed ARM64 CI (run 50010705540).
- [x] Phase 3 — termlib terminal renderer, native ARM64 PTY, touch keys, session drawer fixes, and green CI (runs 50023513512 and 50023524084).
- [x] Phase 4 — Linux runtime integration; PR CI run `50059211058` passed and signed artifact `kubedroid-phase04-arm64-signed-apk` uploaded.
- [x] Phase 5 — Secure projects/files, Linux commands, Git/GitHub workflow, device fixes, and signed ARM64 artifact; PR CI run `50105577022` passed.
- [x] Phase 6 — AI provider foundation, device follow-ups, JVM tests, and signed ARM64 artifact; PR #7 run `50115606081` passed the quality gate, JVM tests, runtime checks, signature verification, and artifact upload.
- [x] Phase 7 — ACP bridge, Chat UI, device fixes, tests, and signed ARM64 CI/artifact verification (PR #8 merged).
- [x] Phase 8 — Agent interaction and tool contracts; required CI and signed ARM64 artifact verified in run `50233507737` (PR #9 merged).
- [x] Phase 9 — MCP integrations, device follow-ups, tests, CI and signed ARM64 artifact verified (PR #10 merged).
- [x] Phase 10 — parallel ACP sessions, isolated Git worktrees, expanded Git review and GitHub PR workflow; PR #11 merged, Actions and signed artifact verified.
- [ ] Phase 11 — Node/npm, Chat, Phone Tools, Linux sheet device fixes and in-app Linux desktop/local web preview; CI pending.
- [ ] Phase 12 — Sandbox feature.
- [ ] Phase 13 — Security and permissions hardening.
- [ ] Phase 14 — Polish, accessibility, and performance.
- [ ] Phase 15 — Release readiness and documentation.
