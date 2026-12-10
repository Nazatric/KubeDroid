# MILESTONES — KubeDroid (Phase 1)

One milestone at a time. **Exit criteria are identical for every milestone** unless noted:

1. `./gradlew testDebugUnitTest` green (locally or in CI).
2. `npx unslop-anything detect app/ feature/ core/` — zero `critical`, zero `noticeable` findings (fix or justified `.unslop-anything/config.json` waiver).
3. Conventional commit pushed to `arena/06f18990-kubedroid`.
4. GitHub Actions `android-build.yml` run **green**, ARM64 APK artifacts uploaded. CI red → read logs, fix root cause, push again — no advancing on red.
5. No `TODO`/`FIXME`/stub handlers/fake lists in production modules; no emojis in UI; every error path has a diagnostic + Retry.

---

## M1 — Foundation & CI/CD

- Multi-module Gradle skeleton: `:app`, `:core:core-common`, `:core:core-design`, `:feature:onboarding` (+ empty-but-wired `feature:workspace`, `feature:preview`, `feature:settings`, `core:*` placeholders that compile with real, non-stub implementations of what they claim this milestone).
- Version catalog `gradle/libs.versions.toml` (BOM 2026.11.01, material3 1.5.0, Kotlin 2.2, compileSdk 37.1).
- Material 3 Expressive OLED theme: `MaterialExpressiveTheme` + `MotionScheme.expressive()`, `#000000` default dark, Signal Mint/amber/error tokens, type scale (Roboto Flex + JetBrains Mono), real vector icon set (Material Symbols Rounded VDs, zero emojis).
- Guided permission onboarding: one-by-one cards for `POST_NOTIFICATIONS`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, optional `SYSTEM_ALERT_WINDOW` — live Granted/Pending state, why-explanations, denial → retry/settings deep-link. Real permission launchers, no fake toggles.
- `.github/workflows/android-build.yml`: JDK 17 setup, Gradle cache, `erkamyaman/unslop-anything@v3.5.0` gate (`fail-on: noticeable`, `platform: mobile`), `assembleDebug` + `assembleRelease` **signed** with `ANDROID_KEYSTORE_BASE64`/`KEYSTORE_PASSWORD`/`KEY_ALIAS`/`KEY_PASSWORD` (decode → `apksigner`/Gradle `signingConfigs`), ARM64-only outputs, artifact upload, GitHub Release asset attach on tags `v*`.
- Unit tests for what exists: theme token assertions, permission state machine, module wiring (navigation graph), keystore-less settings defaults.

## M2 — Linux sandbox & bootstrapper

- Native packaging: pinned fetch scripts for `shroot-1.2.0-android-aarch64.tar.gz` + termux-proot W^X pair (`libproot.so`, `libproot_loader.so`, `useLegacyPackaging = true`), SHA-256 verified in CI; `shroot --probe` kernel gate with PRoot fallback.
- `SandboxService` Foreground Service (persistent notification, **Stop AI** action, restart backoff).
- Resumable bootstrap pipeline: rootfs → toolset (`nodejs python3 git ripgrep curl jq xvfb openbox xdotool scrot` [+ optional `openjdk-17-jdk`]) → OpenCode + Claude Code → `unslop-anything` skill seed + symlinks → config mirror; byte-accurate `LinearWavyProgressIndicator`, pause/resume, checkpointed, per-step Retry.
- `Xvfb :1` + openbox supervisor; raw shell drawer (read-only ring buffer of sandbox stdout/stderr).
- Boot self-test: MCP health placeholder → OpenCode handshake → `claude --version`.

### M2 implementation record (as built)

- `scripts/fetch_native_libs.py` runs in CI **before Gradle**: pins shroot v1.2.0 bundle (release-asset digest) + Termux proot/libtalloc/libandroid-shmem/busybox debs (gpt4free catalog + opencode-termux lock sha256s); stages `bin/shroot` → `libshroot.so`, all `libexec/shroot/libshroot_guest_*.so` helpers, proot/loader/busybox into `core/sandbox/src/main/jniLibs/arm64-v8a/`, and libtalloc/libandroid-shmem into `app/src/main/assets/runtime/`; every staged file must be ELF `EM_AARCH64`.
- Engine runtime dir = **nativeLibraryDir itself** (exec of app-writable files is the Android 10 W^X hazard; AOSP `untrusted_app_all.te` allows data-dir execute with audit, but spawned engine processes stay in the read-only APK lib dir). `shroot --probe --runtime <nativeLibraryDir>` runs in `engine_setup`; failure downgrades visibly to PRoot.
- Rootfs: pinned `ubuntu-base-24.04.5-base-arm64.tar.gz` → busybox tar for PRoot, `shroot install --rootfs --name kubedroid` (idempotent via `path` check) for Shroot; DNS via `--dns` (shroot) / app-owned resolv.conf bind (proot). Known device risk: dpkg hard-link backups on some kernels (gpt4free ships a link-fix shim; handle in M5 if observed).
- FGS: `specialUse` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`, `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_SPECIAL_USE)` on API 34+, ongoing low-importance notification with working **Stop sandbox** broadcast action.
- Stages checkpointed in DataStore (`kubedroid_bootstrap`): kernel_probe → engine_setup → rootfs → toolset → agents → skill → desktop → selftest; downloads resume with HTTP Range + seeded SHA-256; npm pins `opencode@2.5.1`, `@anthropic-ai/claude-code@2.1.341`, `unslop-anything@3.5.0`.

## M3 — Unified multi-agent bridge & 120 FPS chat UI

- `AgentEngine` API + OpenCodeAdapter (serve, Basic auth, prefix probe, SSE, `FREE` model badges, effort variants, build/plan) + ClaudeCodeAdapter (stream-json NDJSON, `--resume`, abort).
- Keystore AES-256-GCM provider vault; Free No-Login OpenCode mode toggle.
- Workspace feed: monospace code blocks w/ syntax highlight + copy, thinking accordions (elapsed + tokens), tool execution cards (bash/edit diff/apk tools with thumbnails), error cards with Retry.
- Top expressive bar: Engine pills, searchable model `ModalBottomSheet` (provider groups + FREE badges), `ButtonGroup` effort, Build/Plan mode. Slash-command sheet (`/models /compact /clear /init` + discovered skills), attachment copier (`ACTION_OPEN_DOCUMENT` → inbox), Send/Stop morph button, collapsible Raw Shell drawer.

## M4 — Embedded host MCP server & Ecosystem Inspector

- `core-mcp-server`: kotlin-sdk-server 0.16.0 + Ktor CIO, `127.0.0.1:8787/mcp`, Bearer token per boot, seeded into both agent configs.
- Linux `Xvfb` tools (`linux_gui_screenshot`, `linux_gui_input` via xdotool), `sandbox_status`.
- Shared skills + MCP config sync (non-destructive deep-merge).
- Settings → Live AI Ecosystem Inspector: real JSON-RPC `initialize`+`tools/list` probes (green `N tools` / red exact stderr, latency), expandable schemas, Re-Test/Edit/Delete; `SKILL.md` scanner + Markdown reader; package inventory (`apt-mark showmanual`, `npm -g`, `pip list`); sandbox storage breakdown; snapshot backup/reset.

## M5 — Zero-root APK sandbox & read-only Live Spectator

- Bcore module integration with manifest trimming (§3.4 contract).
- In-process ViewTree agent in `:pN`: `@e1` numbered snapshots (<10 ms), stable ref re-anchoring, `+/-/~` diffs, frame-quiescence auto-settle, `MotionEvent`/`EditText` injection, `PixelCopy` capture, guest `apk_logcat` by PID.
- All `apk_*` tools wired into the host MCP server (schemas §4).
- Live Spectator: split-pane/bottom-sheet, APK view ↔ Xvfb toggle, input disabled + `AI CONTROLLED • READ-ONLY` badge, Emergency Stop (<1 s to full halt).

## M6 — End-to-end hardening & full unslop treatment

- Full `/unslop-anything` review + detector pass over every screen; fix all findings.
- 120 Hz verification (Jank stats on device), IME inset audit (keyboard never covers composer), scroll/key stability audit.
- Error-handling audit: zero dead buttons, zero silent failures, zero placeholder stubs — every health check, picker and tool executes real logic.
- Finalize `README.md` (build, sign, release, security model, GPL notices), tag `v1.0.0`, verify signed Release APK on GitHub Actions artifacts **and** GitHub Release.
