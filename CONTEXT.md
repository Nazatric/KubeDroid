# KubeDroid Phase Memory

## Current handoff

- **Phase:** 4 of 15 — implementation complete and CI-verified; PR #5 remains open for review. PR #4 was merged to `main` at `585cb00`; active branch `arena/6c825fae-kubedroid` is based on that commit. Phase 4 CI run `50058217976` passed the quality gate, tests, ARM64 packaging checks, signature verification, and artifact upload.
- **Phase 1 status:** merged to `main` by PR #2; its gate passed in run `49892292357`.
- **Phase 2 status:** merged to `main` by PR #3 at `de54a31`; its `unslop-gate`, JVM tests, signed ARM64 build, signature verification, and artifact upload passed in run `50011298714`.
- **Phase 3 status:** implementation verified green by GitHub Actions push run `50023513512` and pull-request run `50023524084` at commit `70558a5`. The quality gate, all JVM tests, native ARM64 build, signed APK, signature verification, and artifact upload passed. GitHub Actions is the compiler and verification gate.
- **Application ID / package:** `dev.nazatric.kubedroid`.
- **Root project:** `KubeDroid`.
- **Signing:** release signing is configured in `app/build.gradle.kts` from all four signing environment values and the existing CI keystore; CI found complete secrets, built the release APK, and verified its signature. Debug signing remains the fallback when secrets are incomplete.
- **Version:** app version code `4`, version name `0.4.0-alpha`; ARM64 (`arm64-v8a`) only; minification and resource shrinking are disabled.
- **Runtime and persistence dependencies:** `:app` depends on `:core-runtime`, `:core-terminal`, `:core-ui`, and `:core-agent`; `:core-agent` uses Kotlin serialization JSON for `filesDir/workspace_state.json`; `:core-runtime` uses Kotlin serialization for installed distro metadata and Apache Commons Compress 1.27.1 for safe tar.gz extraction.
- **SDK / toolchain:** AGP 9.5.3 with built-in Kotlin, Kotlin 2.4.21 + Compose compiler Gradle plugin, Gradle 9.9.3, Java 17, compile SDK 37 extension 1, target SDK 36, min SDK 26. SDK 37 extension 1 is required by termlib 0.4.0 AAR metadata.
- **Compose:** Compose BOM 2026.11.01, Material 3, Activity Compose 1.13.0, Core KTX 1.19.1, Lifecycle Runtime Compose 2.11.1, Coroutines 1.10.2.
- **Terminal dependency:** `org.connectbot:termlib:0.4.0` (Apache-2.0, verified against the `connectbot/termlib` 0.4.0 source tag); native renderer uses its libvterm implementation and Compose `Terminal` API. `ModifierManager` signatures verified: `isCtrlActive()`, `isAltActive()`, `isShiftActive()`, `clearTransients()`.
- **Design dependencies:** Phosphor icon artifact 1.0.0 (uses verified `RegularGroup.TerminalWindow` and `RegularGroup.X` symbols), Haze 1.7.1, Squircle Shape 4.0.0, JUnit 4.13.2.
- **APK ABI:** `arm64-v8a` only. Phase 3 CI artifact: `kubedroid-phase03-arm64-signed-apk` (signed release, 15,414,695 bytes). The debug artifact `kubedroid-phase03-arm64-debug-apk` is used only when signing secrets are incomplete.

## Module graph

- `:app` — `MainActivity`, `WorkspaceShellViewModel`, Compose shell, terminal destination, and session drawer actions; depends on core modules.
- `:core-ui` — semantic palettes, Material 3 bridge, typography, shape/motion/tactile tokens, icons, and reusable components.
- `:core-runtime` — `RuntimeEngine`/`RuntimeStatus`, Phase 2 lifecycle machine, Messenger IPC, wake-lock wrapper and private foreground service, plus Phase 4 Linux engine selection, launch specs, verified distro manifests, safe extraction, install/reset controller, and persistent metadata.
- `:core-terminal` — Phase 1 `TerminalKeyAction` contract plus termlib 0.4.0 integration, `NativePtyBridge`, `PtyLaunchSpec`, `TerminalSessionController`, `TerminalSessionManager`, color schemes, sticky modifiers, terminal renderer, and touch key bar. It depends on `:core-ui` for shared theme tokens.
- `:core-agent` — `WorkspaceMode`, `WorkspaceSession`, `WorkspaceStateStore`, and serialized workspace state.
- `:feature-gui` — reserved Phase 11 feature module.
- `:feature-sandbox` — reserved Phase 12 feature module.

Feature modules do not depend on `:app`. Phase 3 adds a local `/system/bin/sh` PTY only; no Linux rootfs, PRoot, AI, GUI preview, or boot receiver.

## `:core-ui` API and examples

Package: `dev.nazatric.kubedroid.core.ui`.

- Palettes/theme: `WorkspaceColors`, `GraphiteTungsten`, `PaperSlate`, `WorkspaceThemeColors`, `WorkspaceTheme(darkTheme) { ... }`.
- Typography: `WorkspaceTypography` for everyday UI; `WorkspaceCodeFont` is reserved for actual code/terminal lines. Platform sans/monospace faces are the current offline-safe fallback.
- Geometry/motion: `WorkspaceShapes` (`pill`, `composer`, `panel`, `sheet`), `SnappySpring`, `ExpressiveSpring`, `WorkspaceHaptic`, and `Modifier.tactileClickable(...)`.
- Icons: `WorkspaceIcons` exposes the verified `RegularGroup` Phosphor symbols and regular extension properties (`SidebarSimple`, `Plus`, `Sun`, `Moon`, `Check`, `X`, `ChatTeardrop` exposed as `ChatsTeardrop`, `TerminalWindow`, `Monitor`, `PaperPlaneRight`, `ArrowClockwise`, `WarningCircle`, `FolderSimple`, `GearSix`). `WorkspaceIconView(icon, contentDescription, ...)` applies theme tint and sizing.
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

## Phase 4 implementation status (CI verified)

- App version is `4` / `0.4.0-alpha`; `useLegacyPackaging = true`; app INTERNET permission is enabled; `.gitignore` excludes generated ARM64 ELF files and runtime license assets.
- Runtime contracts/files added: `LinuxEngineDetector.kt` (Shroot on kernel 5.15+ only when CLI, library, and all five helpers are executable; otherwise PRoot, then basic shell), `LinuxLaunchSpecBuilder.kt` (Shroot CLI launch or PRoot clean environment with loader, temp dir, no-seccomp, and workspace bind), `LinuxDistroCatalog.kt`, `RootfsManifestParser.kt`, `ChecksumVerifier.kt`, `SafeTarExtractor.kt`, `RootfsInstaller.kt`, and `LinuxEnvironmentController.kt`.
- Shroot v1.2.0 staging now keeps the CLI (`libshroot_cli.so`) separate from its management shared library (`libshroot.so`), stages helper processes, checks pinned release metadata/checksums, and invokes the documented `install --rootfs`, `exec`, and `login` command forms. Rootfs setup stages and configures Ubuntu/Alpine separately, persists metadata, and reset removes Linux-only state while preserving the workspace. Android compilation, runtime packaging, and source-level launch/install command checks passed CI; no on-device Linux smoke test was run.
- Terminal/app changes: `PtyLaunchSpec.kt`, `TerminalSessionController.kt`, `TerminalSessionManager.kt`, and `WorkspaceTerminal.kt` receive dynamic Linux launch specs; `MainActivity.kt`, `WorkspaceShellViewModel.kt`, `LinuxSetupView.kt`, and `LinuxSettingsSheet.kt` add distro setup, progress/cancel/retry, basic shell, optional tool bootstrap, and Linux reset/settings. The four requested terminal/drawer/prompt fixes are included; no device UI smoke test was run.
- Binary preparation: `scripts/prepare-runtime-binaries.sh` pins PRoot v5.3.0 source/release and Shroot v1.2.0 Android ARM64 release; it checks SHA-256, release/runtime metadata, ELF architecture/dependencies, and 16 KB segment alignment, then stages generated files (not committed) and source license notices. `THIRD_PARTY_NOTICES.md` documents upstream/license sources.
- Tests added/updated: runtime engine detection, launch specs, distro manifest/checksum parsing, safe extraction; app shell Linux setup/reset state; terminal launch spec. CI has compiled and run them; fix the currently failing PRoot launch-spec assertion and rerun before considering verification complete.
- `.github/workflows/android-ci.yml` runs the quality gate/tests, prepares runtime files, checks APK contents and signing, and uploads `kubedroid-phase04-arm64-signed-apk` or `kubedroid-phase04-arm64-debug-apk`. PR run `50057336777` passed the quality gate and runtime preparation and exposed the Ubuntu version-ordering failure; that comparison was corrected. The next push run `50057759743` passed those stages and failed `LinuxLaunchSpecBuilderTest.prootUsesFakeRootSafeBindingsAndCleanLoginEnvironment`: PRoot launch specs were missing `LD_LIBRARY_PATH`. The builder now sets it for both engines; rerun pending. Earlier runs `50055839631` and `50056498960` had the original task failure before details were surfaced. CI now reports JUnit failure details as GitHub annotations. APK contents/signature and unit tests remain unverified. Only shell syntax, diff whitespace, TOML parsing, and Android XML parsing have passed locally; Java/Gradle/Kotlin toolchains are absent.
- Phase 4 commit `6b3d76a` is pushed on `arena/6c825fae-kubedroid`; PR #5 is open against `main`. CI is the outstanding verification gate: review the binary-preparation and Kotlin compiler/test results, fix any findings, then update this status with the exact green run and artifact. Phase 4 remains unchecked until every required CI job is green.

## Phase checklist

- [x] Phase 1 — Constitution, multi-module skeleton, shared UI foundation, shell, unit tests, and green CI (run 49891566449).
- [x] Phase 2 — Foreground service and process lifecycle, IPC, persistence, UI controls, signed ARM64 CI (run 50010705540).
- [x] Phase 3 — termlib terminal renderer, native ARM64 PTY, touch keys, session drawer fixes, and green CI (runs 50023513512 and 50023524084).
- [x] Phase 4 — Linux runtime integration; CI run `50058217976` passed and signed artifact `kubedroid-phase04-arm64-signed-apk` uploaded.
- [ ] Phase 5 — Workspace persistence and lifecycle hardening.
- [ ] Phase 6 — AI provider foundation.
- [ ] Phase 7 — Agent/session orchestration.
- [ ] Phase 8 — Agent interaction and tool contracts.
- [ ] Phase 9 — MCP integrations.
- [ ] Phase 10 — X11/GUI foundations.
- [ ] Phase 11 — App GUI preview.
- [ ] Phase 12 — Sandbox feature.
- [ ] Phase 13 — Security and permissions hardening.
- [ ] Phase 14 — Polish, accessibility, and performance.
- [ ] Phase 15 — Release readiness and documentation.
