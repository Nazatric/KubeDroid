# KubeDroid Phase Memory

## Current handoff

- **Phase:** 1 of 15 — repository constitution, module skeleton, design system, shell, unit tests, and CI.
- **Implementation status:** verified green by GitHub Actions on `arena/6c825fae-kubedroid` at commit `14f42f0` (run `49891566449`). `unslop-gate`, all unit tests, ARM64 `assembleDebug`, and APK upload passed. Local Java/Gradle are unavailable, so GitHub Actions remains the verification gate.
- **Application ID / package:** `dev.nazatric.kubedroid`.
- **Root project:** `KubeDroid`.
- **Signing:** no existing signing workflow or secrets were present; debug APK is used. No release signing configuration was added.
- **SDK / toolchain:** AGP 8.9.2, Kotlin 2.1.20 + Compose compiler Gradle plugin, Gradle 8.13, Java 17, compile/target SDK 36, min SDK 26.
- **Compose:** Compose BOM 2026.03.01, Material 3, Activity Compose 1.10.1, Core KTX 1.16.0, Lifecycle Runtime Compose 2.9.0, Coroutines 1.10.2.
- **Design dependencies:** Phosphor icon artifact 1.0.0, Haze 1.7.1 (`haze` + `haze-materials`, the Kotlin/Compose compatibility fallback), Squircle Shape 4.0.0, JUnit 4.13.2. Dependency resolution and compatibility were verified by the green CI run above.
- **APK ABI:** `arm64-v8a` only, debug signing. Artifact name: `kubedroid-phase01-arm64-apk`.

## Module graph

- `:app` — MainActivity, edge-to-edge Compose shell, local session/message state, drawer, mode selector, and theme switch.
- `:core-ui` — semantic palettes, Material 3 bridge, typography fallback, shape/motion/tactile tokens, icon registry, and reusable empty/loading/error/mode components.
- `:core-runtime` — `RuntimeEngine` and `RuntimeStatus` contract.
- `:core-terminal` — `TerminalSessionState` and `TerminalKeyAction` contracts.
- `:core-agent` — `WorkspaceMode` and `WorkspaceSession` model.
- `:feature-gui` — reserved Phase 11 feature module.
- `:feature-sandbox` — reserved Phase 12 feature module.

Feature modules do not depend on `:app`. The app currently composes the required core contracts and UI; no Linux runtime, AI API, service, or preview is implemented.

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

## Phase 1 files and verification symbols

- Governance/docs: `AGENTS.md`, `CONTEXT.md`, `.unslop-anything/chart.md`, `README.md`, `LICENSE`.
- Build/CI: `settings.gradle.kts`, root and module `build.gradle.kts`, `gradle/libs.versions.toml`, `gradle/wrapper/gradle-wrapper.properties`, `.github/workflows/android-ci.yml`.
- UI: `core-ui/src/main/java/dev/nazatric/kubedroid/core/ui/WorkspaceColors.kt`, `WorkspaceTypography.kt`, `WorkspaceShapes.kt`, `WorkspaceMotion.kt`, `WorkspaceIcons.kt`, `WorkspaceComponents.kt`.
- Shell: `app/src/main/java/dev/nazatric/kubedroid/MainActivity.kt`, `WorkspaceShellViewModel.kt`, manifest and vector/adaptive launcher resources.
- Contracts: `core-runtime/.../RuntimeContracts.kt`, `core-terminal/.../TerminalContracts.kt`, `core-agent/.../WorkspaceSession.kt`, and minimal feature module placeholders.
- Tests: `WorkspaceColorsContrastTest`, `WorkspaceShellViewModelTest`, `WorkspaceSessionModelTest`.
- CI job names: `unslop-gate`, `build-and-test`; both passed in [run 49891566449](https://github.com/Nazatric/KubeDroid/actions/runs/49891566449). Unit tests and the ARM64 debug APK assembly/upload are green.

## Phase checklist

- [x] Phase 1 — Constitution, multi-module skeleton, shared UI foundation, shell, unit tests, and green CI (run 49891566449).
- [ ] Phase 2 — Foreground service and process lifecycle.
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
