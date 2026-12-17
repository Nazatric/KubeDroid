# KubeDroid

KubeDroid is an open-source, mobile-first Android AI coding workspace and Linux terminal app. This repository is the foundation for its staged 15-phase build.

## Phase 1

Phase 1 establishes the Android multi-module skeleton, a quiet Compose workspace shell, the shared `:core-ui` design system, module contracts, unit tests, and GitHub Actions verification. The current shell has local-only session and message state; no AI service or Linux runtime is connected yet.

See [AGENTS.md](AGENTS.md) for engineering rules and [CONTEXT.md](CONTEXT.md) for architecture, versions, component usage, and phase status.

## Build

The CI workflow uses Gradle 8.13 and JDK 17. From an Android/Gradle environment, run:

```sh
gradle testDebugUnitTest
gradle assembleDebug
```

The ARM64 debug APK is published by GitHub Actions as `kubedroid-phase01-arm64-apk`.
