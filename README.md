# KubeDroid

KubeDroid is an open-source Android coding workspace with a local terminal. The project is built in 15 phases and keeps a strict seven-module architecture.

Phase 1–3 are merged and verified. Phase 4 adds zero-root Ubuntu or Alpine ARM64 Linux setup and passed the quality gate, tests, signed APK packaging, signature verification, and artifact upload in GitHub Actions run [50058217976](https://github.com/Nazatric/KubeDroid/actions/runs/50058217976). PR #5 is open for review. See [AGENTS.md](AGENTS.md) for engineering rules and [CONTEXT.md](CONTEXT.md) for architecture, versions, exact files, and CI status.

## Build and verify

The GitHub Actions workflow is the compile and verification gate. It uses Gradle 9.9.3, JDK 17, and the Android NDK. Before building locally, prepare the pinned ARM64 runtime binaries and license files:

```sh
bash scripts/prepare-runtime-binaries.sh
gradle testDebugUnitTest
gradle assembleDebug
```

The preparation script needs `curl`, `readelf`, `file`, `sha256sum`, `python3`, `tar`, and an Android NDK. Generated runtime executables are not committed. CI uploads `kubedroid-phase04-arm64-signed-apk` when release signing secrets are configured, or `kubedroid-phase04-arm64-debug-apk` otherwise.
