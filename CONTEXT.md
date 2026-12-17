# KubeDroid Phase Memory

## Current handoff

- **Phase:** 2 of 15 — separate-process runtime service, Messenger IPC, crash-safe workspace persistence, Phase 1 device polish, and signed release CI.
- **Phase 1 status:** merged to `main` by PR #2; its gate passed in run `49892292357`.
- **Phase 2 status:** verified green by GitHub Actions run `50010705540` at commit `deb6a90` on the session branch. The `unslop-gate`, all JVM unit tests, signed ARM64 release build, APK signature verification, and signed artifact upload passed. GitHub Actions is the compiler and verification gate.
- **Application ID / package:** `dev.nazatric.kubedroid`.
- **Root project:** `KubeDroid`.
- **Signing:** release signing is configured in `app/build.gradle.kts` from all four signing environment values and the existing CI keystore; CI found complete secrets, built the release APK, and verified its signature. Debug signing remains the fallback when secrets are incomplete.
- **Version:** app version code `2`, version name `0.2.0-alpha`; ARM64 (`arm64-v8a`) only; minification and resource shrinking are disabled.
- **Runtime and persistence dependencies:** `:app` depends on `:core-runtime`; `:core-agent` uses Kotlin serialization JSON for `filesDir/workspace_state.json`.
- **SDK / toolchain:** AGP 8.9.2, Kotlin 2.1.20 + Compose compiler Gradle plugin, Gradle 8.13, Java 17, compile/target SDK 36, min SDK 26.
- **Compose:** Compose BOM 2026.03.01, Material 3, Activity Compose 1.10.1, Core KTX 1.16.0, Lifecycle Runtime Compose 2.9.0, Coroutines 1.10.2.
- **Design dependencies:** Phosphor icon artifact 1.0.0, Haze 1.7.1 (`haze` + `haze-materials`, the Kotlin/Compose compatibility fallback), Squircle Shape 4.0.0, JUnit 4.13.2. Dependency resolution and compatibility were verified by the green CI run above.
- **APK ABI:** `arm64-v8a` only. Phase 2 CI artifact: `kubedroid-phase02-arm64-signed-apk` (signed release, 11,138,268 bytes). The debug fallback artifact is used only when signing secrets are incomplete.

## Module graph

- `:app` — `MainActivity`, `WorkspaceShellViewModel`, Compose shell and drawer controls; depends on `:core-runtime` and existing UI/contracts.
- `:core-ui` — semantic palettes, Material 3 bridge, typography, shape/motion/tactile tokens, icons, and reusable components.
- `:core-runtime` — existing `RuntimeEngine`/`RuntimeStatus` contracts plus Phase 2 `RuntimeServiceStateMachine`, `RuntimeIpcProtocol`, `RuntimeController`, `RuntimeServiceClient`, `WakeLockController`, and `runtime.service.WorkspaceRuntimeService`.
- `:core-terminal` — `TerminalSessionState` and `TerminalKeyAction` contracts, unchanged; no terminal implementation added.
- `:core-agent` — `WorkspaceMode` and `WorkspaceSession` plus `WorkspaceStateStore` and serialized workspace state models.
- `:feature-gui` — reserved Phase 11 feature module.
- `:feature-sandbox` — reserved Phase 12 feature module.

Feature modules do not depend on `:app`. Phase 2 adds a private separate-process service only; no PTY/JNI, Linux runtime, AI API, GUI preview, or boot receiver.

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

## Phase 2 implementation files and verification symbols

- Runtime lifecycle: `core-runtime/src/main/java/dev/nazatric/kubedroid/core/runtime/RuntimeServiceStateMachine.kt` (`STOPPED`, `STARTING`, `RUNNING`, `STOPPING`, `ERROR`); `RuntimeIpcProtocol.kt`; `RuntimeController.kt`; `RuntimeServiceClient.kt`; `WakeLockController.kt`.
- Android service: `core-runtime/src/main/java/dev/nazatric/kubedroid/runtime/service/WorkspaceRuntimeService.kt`; runtime manifest declares the unexported `:runtime` special-use foreground service and permissions; `ic_stat_kubedroid.xml` is the monochrome notification icon.
- Persistence: `core-agent/src/main/java/dev/nazatric/kubedroid/core/agent/WorkspaceStateStore.kt`, atomic writes and default `Session 1` recovery.
- Shell: `app/src/main/java/dev/nazatric/kubedroid/MainActivity.kt` and `WorkspaceShellViewModel.kt`; night/day themes and app manifest in `app/src/main`.
- Tests: `RuntimeServiceStateMachineTest`, `RuntimeIpcProtocolTest`, `WorkspaceStateStoreTest`, and `WorkspaceShellViewModelTest`.
- Build/release: version and signing in `app/build.gradle.kts`; serialization in `core-agent/build.gradle.kts`; workflow `.github/workflows/android-ci.yml`.
- CI run [50010705540](https://github.com/Nazatric/KubeDroid/actions/runs/50010705540): `unslop-gate`, unit tests, signed ARM64 release assembly, `apksigner verify`, and artifact upload succeeded; artifact `kubedroid-phase02-arm64-signed-apk`. The initial CI run had Kotlin compile errors and failed; fixes were applied in commit `deb6a90` and the succeeding run is green.

## Phase checklist

- [x] Phase 1 — Constitution, multi-module skeleton, shared UI foundation, shell, unit tests, and green CI (run 49891566449).
- [x] Phase 2 — Foreground service and process lifecycle, IPC, persistence, UI controls, signed ARM64 CI (run 50010705540).
- [ ] Phase 3 — Terminal session and terminal interaction.
- [ ] Phase 4 — Linux runtime integration.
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
