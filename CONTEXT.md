# KubeDroid Phase Memory

## Current handoff

- **Phase:** 6 of 15 — Phase 5 PR #6 is merged into `main` at `1ceb2ce`; Phase 6 is implemented on `arena/6c825fae-kubedroid`. PR #7 is open against `main`; its quality gate, JVM tests, signed ARM64 APK runtime checks, signature verification, and artifact upload passed. No on-device smoke test was performed.
- **Phase 4 verification:** PR #5 passed quality and Android CI in run `50059211058`; signed artifact `kubedroid-phase04-arm64-signed-apk` was confirmed uploaded (22,035,317 bytes). No on-device Linux/UI smoke test was run.
- **Phase 1 status:** merged to `main` by PR #2; its gate passed in run `49892292357`.
- **Phase 2 status:** merged to `main` by PR #3 at `de54a31`; its `unslop-gate`, JVM tests, signed ARM64 build, signature verification, and artifact upload passed in run `50011298714`.
- **Phase 3 status:** merged work passed push run `50023513512` and pull-request run `50023524084` at commit `70558a5`.
- **Application ID / package:** `dev.nazatric.kubedroid`.
- **Root project:** `KubeDroid`.
- **Signing:** release signing is configured in `app/build.gradle.kts` from the four signing environment values and existing CI keystore; debug signing remains the fallback when secrets are incomplete.
- **Version:** Phase 6 targets app version code `6`, version name `0.6.0-alpha`; ARM64 (`arm64-v8a`) only; minification and resource shrinking remain disabled.
- **SDK / toolchain:** AGP 9.5.3, Kotlin 2.4.21 + Compose compiler plugin, Gradle 9.9.3, Java 17, compile SDK 37 extension 1, target SDK 36, min SDK 26.
- **Design dependencies:** Phosphor artifact 1.0.0; Phosphor `RegularGroup.ArrowLeft` and `RegularGroup.GitBranch` were checked in upstream source for the planned vocabulary; this implementation reuses existing `WorkspaceIcons` and adds no icon dependency.
- **CI:** `.github/workflows/android-ci.yml` retains `unslop-anything@v4.0.0`, runtime preparation, JVM tests, APK binary checks, signed release/debug fallback, `apksigner verify`, and artifact upload. Phase 5 artifact names are `kubedroid-phase05-arm64-signed-apk` and `kubedroid-phase05-arm64-debug-apk`. PR #6 checks passed in run `50105577022`: design/code quality gate and Android tests/ARM64 APK. Signed artifact `kubedroid-phase05-arm64-signed-apk` is confirmed uploaded (22,109,701 bytes; SHA-256 `4e5743cee55bfb822bc37166a20c3a6d17d8a077924d3409f97fd9b3fc77cc60`).

## Module graph

- `:app` — `MainActivity`, `WorkspaceShellViewModel`, Compose shell, terminal destination, project/file/Git workflow, GitHub sign-in, and session drawer actions; depends on core modules.
- `:core-ui` — semantic palettes, Material 3 bridge, typography, shape/motion/tactile tokens, icons, and reusable components.
- `:core-runtime` — `RuntimeEngine`/`RuntimeStatus`, Phase 2 lifecycle machine, Messenger IPC, wake-lock wrapper and private foreground service, plus Phase 4 Linux engine selection, launch specs (including vault environment injection), verified distro manifests, safe extraction, install/reset controller, and persistent metadata.
- `:core-terminal` — Phase 1 `TerminalKeyAction` contract plus termlib 0.4.0 integration, `NativePtyBridge`, `PtyLaunchSpec`, `TerminalSessionController`, `TerminalSessionManager`, color schemes, sticky modifiers, terminal renderer, touch key bar, and browser OAuth URL detection. It depends on `:core-ui` for shared theme tokens.
- `:core-agent` — `WorkspaceMode`, `WorkspaceSession`, `WorkspaceStateStore`, serialized workspace state, secure project/file path operations, Git command contracts, provider catalog/probe and encrypted credential-vault abstractions, and the coding-agent catalog.
- `:feature-gui` — reserved Phase 11 feature module.
- `:feature-sandbox` — reserved Phase 12 feature module.

Feature modules do not depend on `:app`. Phase 3 adds a local `/system/bin/sh` PTY only; no Linux rootfs, PRoot, AI, GUI preview, or boot receiver.

## `:core-ui` API and examples

Package: `dev.nazatric.kubedroid.core.ui`.

- Palettes/theme: `WorkspaceColors`, `GraphiteTungsten`, `PaperSlate`, `WorkspaceThemeColors`, `WorkspaceTheme(darkTheme) { ... }`.
- Typography: `WorkspaceTypography` for everyday UI; `WorkspaceCodeFont` is reserved for actual code/terminal lines. Platform sans/monospace faces are the current offline-safe fallback.
- Geometry/motion: `WorkspaceShapes` (`pill`, `composer`, `panel`, `sheet`), `SnappySpring`, `ExpressiveSpring`, `WorkspaceHaptic`, and `Modifier.tactileClickable(...)`.
- Icons: `WorkspaceIcons` exposes the verified `RegularGroup` Phosphor symbols and regular extension properties (`SidebarSimple`, `Plus`, `Sun`, `Moon`, `Check`, `X`, `ChatTeardrop` exposed as `ChatsTeardrop`, `TerminalWindow`, `Monitor`, `PaperPlaneRight`, `ArrowClockwise`, `WarningCircle`, `FolderSimple`, `GearSix`, `GitBranch`, `Plug`). `WorkspaceIconView(icon, contentDescription, ...)` applies theme tint and sizing.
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

## Phase 6 implementation status (CI verified; PR open)

- Applied the four device follow-ups in this implementation: Projects/AI Tools/GitHub/Linux use one shared full-row drawer treatment; Projects & Files uses a full-screen IME-safe dialog; GitHub has a browser helper and filled “Connect to GitHub” action; theme toggles save synchronously under synchronization.
- `:core-agent` adds a provider catalog, encrypted-vault abstractions with masked status and redaction, HTTPS connectivity probes, and a catalog for OpenCode, Claude Code, Codex, and Gemini CLI. `:app` stores authenticated ciphertext atomically at `filesDir/auth/provider_keys.enc`, using an Android KeyStore AES-GCM key; provider secrets are passed only through Linux process environment and command output/errors are redacted.
- `:core-runtime` accepts shell environment overrides; `:core-terminal` injects credentials at session spawn and detects supported OAuth links to offer browser opening. Agent XDG config/data/cache locations are isolated below `/root/.kubedroid/agents/<agentId>` while agent commands use `/workspace`.
- `AiToolsSheet.kt` is the full-screen Agents/Keys UI, with provider key save/remove/test and catalog install/sign-in/open/uninstall actions. No API key is written by KubeDroid into workspace files.
- Added JVM coverage for vault encryption/masking, provider probes, agent isolation, OAuth URL detection, Linux environment injection, and concurrent synchronous theme persistence. Local Android compilation was unavailable because Java/Gradle are absent; `git diff --check` passed.
- App version is `6` / `0.6.0-alpha`. PR #7 run `50115606081` passed the design/code quality gate and Android test/build job; the Android job passed JVM tests, runtime preparation and binary checks, signed ARM64 release assembly, `apksigner verify`, and signed artifact upload. Artifact `kubedroid-phase06-arm64-signed-apk`, ID `17144933040`, size `22,131,967` bytes. Push run `50115589146` also passed for the same head commit.
- PR #7 is open against `main`: https://github.com/Nazatric/KubeDroid/pull/7. No on-device smoke test was performed.
- Strict scope boundary: no ACP/SSE bridge or agent timeline/diffs/tool approval, no MCP, worktrees, GUI preview, or sandbox work.

## Phase checklist

- [x] Phase 1 — Constitution, multi-module skeleton, shared UI foundation, shell, unit tests, and green CI (run 49891566449).
- [x] Phase 2 — Foreground service and process lifecycle, IPC, persistence, UI controls, signed ARM64 CI (run 50010705540).
- [x] Phase 3 — termlib terminal renderer, native ARM64 PTY, touch keys, session drawer fixes, and green CI (runs 50023513512 and 50023524084).
- [x] Phase 4 — Linux runtime integration; PR CI run `50059211058` passed and signed artifact `kubedroid-phase04-arm64-signed-apk` uploaded.
- [x] Phase 5 — Secure projects/files, Linux commands, Git/GitHub workflow, device fixes, and signed ARM64 artifact; PR CI run `50105577022` passed.
- [x] Phase 6 — AI provider foundation, device follow-ups, JVM tests, and signed ARM64 artifact; PR #7 run `50115606081` passed the quality gate, JVM tests, runtime checks, signature verification, and artifact upload.
- [ ] Phase 7 — Agent/session orchestration.
- [ ] Phase 8 — Agent interaction and tool contracts.
- [ ] Phase 9 — MCP integrations.
- [ ] Phase 10 — X11/GUI foundations.
- [ ] Phase 11 — App GUI preview.
- [ ] Phase 12 — Sandbox feature.
- [ ] Phase 13 — Security and permissions hardening.
- [ ] Phase 14 — Polish, accessibility, and performance.
- [ ] Phase 15 — Release readiness and documentation.
