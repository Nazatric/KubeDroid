# KubeDroid Phase Memory

## Phase 1 — Repo Constitution and Shell

**Status:** Implementation is in place; GitHub Actions verification is pending. Mark Phase 1 complete only after `unslop-gate`, unit tests, and ARM64 `assembleDebug` are green.

- Application ID: `dev.nazatric.kubedroid`
- Root project: `KubeDroid`
- Android Gradle Plugin: `8.9.2`
- Kotlin and Compose compiler plugin: `2.1.20`
- Gradle: `8.13` (wrapper properties only; CI installs and invokes `gradle` because no wrapper JAR is committed)
- Java/JVM: `17`
- Android SDK: compile/target `36`, minimum `26`
- Compose BOM: `2026.03.01`

### Module graph

- `:app` depends on `:core-ui` and `:core-agent`.
- `:core-ui` contains the design tokens and components.
- `:core-runtime`, `:core-terminal`, `:core-agent` own the future runtime, terminal, and session contracts.
- `:feature-gui` and `:feature-sandbox` are isolated Android library placeholders.
- Feature modules do not depend on `:app`.

### `:core-ui` symbols and examples

- Palette and theme: `WorkspaceColors`, `WorkspacePalettes.Dark`, `WorkspacePalettes.Light`, `LocalWorkspaceColors`, `WorkspaceTheme(darkTheme)`, and `WorkspaceThemeColors`.
- Typography and shape tokens: `WorkspaceTypography`, `WorkspaceFontFamilies.Sans`, `WorkspaceFontFamilies.Code`, `WorkspaceShapes.pill`, `.composer`, `.panel`, and `.sheet`.
- Motion and tactile behavior: `WorkspaceMotion.SnappySpring`, `WorkspaceMotion.ExpressiveSpring`, `WorkspaceHaptics()`, and `Modifier.tactileClickable { ... }`.
- Icons: `WorkspaceIcons` (Phosphor-backed centralized registry).
- States: `WorkspaceEmptyState(title, message, icon)`, `WorkspaceLoadingState(label)`, and `WorkspaceErrorState(onRetry)`.
- Contrast helper: `contrastRatio(foreground, background)`.

Example:

```kotlin
WorkspaceTheme(darkTheme = true) {
    Text("Chat", color = WorkspaceThemeColors.textPrimary)
    WorkspaceEmptyState("Start a session", "Type below to test the workspace.", WorkspaceIcons.Chat)
}
```

The shell uses a local-only session model to exercise input, scrolling, mode selection, and theme switching; it makes no network calls and displays no fabricated terminal output or preview.

### Key Phase 1 files

- Governance: `AGENTS.md`, `CONTEXT.md`, `.unslop-anything/chart.md`, `LICENSE`, `README.md`, `.gitignore`.
- Gradle: `settings.gradle.kts`, root `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, and `gradle/wrapper/gradle-wrapper.properties`.
- CI: `.github/workflows/android-ci.yml`.
- App configuration/resources: `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/styles.xml`, `app/src/main/res/values/colors.xml`, `app/src/main/res/drawable/ic_launcher_foreground.xml`, and `app/src/main/res/mipmap-anydpi[-v26]/ic_launcher.xml`.
- App code/tests: `app/src/main/java/dev/nazatric/kubedroid/app/MainActivity.kt`, `app/src/main/java/dev/nazatric/kubedroid/app/WorkspaceShellViewModel.kt`, and `app/src/test/java/dev/nazatric/kubedroid/app/WorkspaceShellViewModelTest.kt`.
- UI module files: `core-ui/build.gradle.kts`, `core-ui/src/main/res/values/font_certs.xml`, `core-ui/src/main/java/dev/nazatric/kubedroid/core/ui/WorkspaceColors.kt`, `WorkspaceContrast.kt`, `WorkspaceIcons.kt`, `WorkspaceMotion.kt`, `WorkspaceShapes.kt`, `WorkspaceStates.kt`, `WorkspaceTypography.kt`, and `core-ui/src/test/java/dev/nazatric/kubedroid/core/ui/WorkspaceColorsContrastTest.kt`.
- Contracts and module configuration: `core-agent/build.gradle.kts`, `core-agent/src/main/java/dev/nazatric/kubedroid/core/agent/WorkspaceSession.kt`, `core-agent/src/test/java/dev/nazatric/kubedroid/core/agent/WorkspaceSessionModelTest.kt`, `core-runtime/build.gradle.kts`, `core-runtime/src/main/java/dev/nazatric/kubedroid/core/runtime/RuntimeEngine.kt`, `core-terminal/build.gradle.kts`, `core-terminal/src/main/java/dev/nazatric/kubedroid/core/terminal/TerminalSessionState.kt`, `feature-gui/build.gradle.kts`, and `feature-sandbox/build.gradle.kts`.

Verified icon symbols against the Phosphor Compose source registry: `SidebarSimple`, `Plus`, `Sun`, `Moon`, `Check`, `X`, `ChatTeardrop`, `TerminalWindow`, `Monitor`, `PaperPlaneRight`, `ArrowClockwise`, `WarningCircle`, `FolderSimple`, and `GearSix`. These are imported as extensions from `com.adamglin.phosphoricons.regular` and accessed on `RegularGroup`.

### Phase checklist

- [ ] Phase 1 — Constitution, modular skeleton, design system, shell, tests, CI (pending green GitHub Actions)
- [ ] Phase 2 — Foreground services and process management
- [ ] Phase 3 — Terminal session foundations
- [ ] Phase 4 — Linux runtime foundations
- [ ] Phase 5 — Workspace persistence and project management
- [ ] Phase 6 — AI provider and agent foundation
- [ ] Phase 7 — Coding agent workflows
- [ ] Phase 8 — Agent context and tools
- [ ] Phase 9 — MCP integration
- [ ] Phase 10 — ACP integration
- [ ] Phase 11 — GUI preview
- [ ] Phase 12 — Sandbox
- [ ] Phase 13 — Reliability and security
- [ ] Phase 14 — Accessibility and polish
- [ ] Phase 15 — Release readiness
