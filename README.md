# KubeDroid

KubeDroid is an open-source, mobile-first Android AI coding workspace and Linux terminal app. This repository currently contains the Phase 1 shell, modular foundations, and custom Compose design system.

## Build

Use JDK 17 and Gradle 8.13. From the repository root, run `gradle testDebugUnitTest assembleDebug`. The Android CI workflow also assembles an ARM64 debug APK and publishes it as a build artifact.

## Modules

`:app`, `:core-ui`, `:core-runtime`, `:core-terminal`, `:core-agent`, `:feature-gui`, and `:feature-sandbox`.

See [AGENTS.md](AGENTS.md) for the engineering constitution and [CONTEXT.md](CONTEXT.md) for phase handoff details.
