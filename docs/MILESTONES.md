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

- `scripts/fetch_native_libs.py` runs in CI **before Gradle**: pins shroot v1.2.0 bundle (release-asset digest) + Termux proot/libtalloc/libandroid-shmem debs + Ubuntu `busybox-static` (final pins: proot `5.1.107.105` sha `da329490…`, busybox-static `1.36.1-6ubuntu3.1` sha `d96535e0…` — Termux's busybox is a ~4 KB trampoline over `libbusybox.so.1.38.0` and cannot ship standalone; shmem staged as `libandroid-shmem.so` because it is linked without `-soname`, so proot's DT_NEEDED is the plain filename); stages `bin/shroot` → `libshroot.so`, all `libexec/shroot/libshroot_guest_*.so` helpers, proot/loader/busybox into `core/sandbox/src/main/jniLibs/arm64-v8a/`, and libtalloc/libandroid-shmem into `app/src/main/assets/runtime/`; every staged file must be ELF `EM_AARCH64`. Termux pool pins are cross-checked against ≥2 live locks (pool prunes superseded versions — a stale version 404s on every mirror, and the fetch step prints the Packages index + pool directory on failure).
- Engine runtime dir = **nativeLibraryDir itself** (exec of app-writable files is the Android 10 W^X hazard; AOSP `untrusted_app_all.te` allows data-dir execute with audit, but spawned engine processes stay in the read-only APK lib dir). `shroot --probe --runtime <nativeLibraryDir>` runs in `engine_setup`; failure downgrades visibly to PRoot.
- Rootfs: pinned `ubuntu-base-24.04.5-base-arm64.tar.gz` → busybox tar for PRoot, `shroot install --rootfs --name kubedroid` (idempotent via `path` check) for Shroot; DNS via `--dns` (shroot) / app-owned resolv.conf bind (proot). Known device risk: dpkg hard-link backups on some kernels (gpt4free ships a link-fix shim; handle in M5 if observed).
- FGS: `specialUse` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`, `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_SPECIAL_USE)` on API 34+, ongoing low-importance notification with working **Stop sandbox** broadcast action.
- Stages checkpointed in DataStore (`kubedroid_bootstrap`): kernel_probe → engine_setup → rootfs → toolset → agents → skill → desktop → selftest; downloads resume with HTTP Range + seeded SHA-256; npm pins `opencode@2.5.1`, `@anthropic-ai/claude-code@2.1.341`, `unslop-anything@3.5.0`.

### M2 CI closure

- **Green run `48668489003` @ `94fd920`** (2026-12-10): unslop gate + build job both success — fetch staged shroot CLI + 5 helpers, proot/loader (5.1.107.105), static busybox, talloc, shmem with sha + ELF verification; all 12 modules configured and compiled; **29 M2 unit tests green**; debug+release assembled, apksigner verified against the release keystore; `KubeDroid-APKs` artifact (30.8 MB) + `unit-test-results` uploaded.
- Local detector after the final source edits: `detect app core feature --fail-on noticeable --platform mobile` → nothing in 76 files (exit 0).
- CI-debugging learnings baked into the workflow: fetch step runs with `rc=0; … || rc=$?` (GitHub's default `bash -e` aborts before any `rc=$?`), dumps its full log as one `::error` annotation (workflow commands are line-based) + fenced step summary; configuration check has the same grep-handler; annotations API is eventually consistent.

## M3 — Unified multi-agent bridge & 120 FPS chat UI

- `AgentEngine` API + OpenCodeAdapter (serve, Basic auth, prefix probe, SSE, `FREE` model badges, effort variants, build/plan) + ClaudeCodeAdapter (stream-json NDJSON, `--resume`, abort).
- Keystore AES-256-GCM provider vault; Free No-Login OpenCode mode toggle.
- Workspace feed: monospace code blocks w/ syntax highlight + copy, thinking accordions (elapsed + tokens), tool execution cards (bash/edit diff/apk tools with thumbnails), error cards with Retry.
- Top expressive bar: Engine pills, searchable model `ModalBottomSheet` (provider groups + FREE badges), wrapped effort chips (`off/low/medium/high/max`), Build/Plan mode. Slash-command sheet (`/models /compact /clear /init` + discovered skills), attachment copier (`ACTION_OPEN_DOCUMENT` → inbox), Send/Stop morph button, collapsible Raw Shell drawer.

**Closed green** — run `48734850882` @ `e828f36` (core layer earlier at run `48727957470` @ `6c3b614`):

- Bridge core: `AgentEngine` + `OpenCodeAdapter` (SSE events, `session/{id}/compact`, Basic auth, FREE badges) + `ClaudeCodeAdapter` (stream-json, `--resume`, abort) + `HttpTransport`/`SseParser`/`OpenCodeEventMapper`/`ClaudeStreamParser`/`ConfigMirror` — 5 new suites (41 tests) green alongside M1/M2 suites.
- Vault: `KeystoreVault` (AES-256-GCM, ciphertext-only SharedPreferences store) + Settings → Agents section: Free-mode toggle + Anthropic key entry (PasswordVisualTransformation, saved to vault).
- Workspace UI: `WorkspaceScreen` scaffold, expressive top bar (engine pills, model sheet with FREE badges, effort chips, plan/build), streaming feed (markdown renderer, thinking accordion, tool cards, error cards + retry), composer with Send/Stop morph + attachments (`ACTION_OPEN_DOCUMENT` → `sandbox/inbox`), slash sheet, Raw Shell drawer (tail of `SandboxRuntime.shellLines`), `ChatController` FSM (7 tests).
- Preflight → `Enter workspace` → `Route.WORKSPACE`; app depends on `:feature:workspace` + `:core:agent-bridge`.
- Local unslop detect clean (104 files); CI unslop gate + `testDebugUnitTest` + assemble/sign all green.

## M4 — Embedded host MCP server & Ecosystem Inspector

- `core-mcp-server`: kotlin-sdk-server 0.14.0 + Ktor CIO, `127.0.0.1:8787/mcp`, Bearer token per boot, seeded into both agent configs.
- Linux `Xvfb` tools (`linux_gui_screenshot`, `linux_gui_input` via xdotool), `sandbox_status`.
- Shared skills + MCP config sync (non-destructive deep-merge).
- Settings → Live AI Ecosystem Inspector: real JSON-RPC `initialize`+`tools/list` probes (green `N tools` / red exact stderr, latency), expandable schemas, Re-Test/Edit/Delete; `SKILL.md` scanner + Markdown reader; package inventory (`apt-mark showmanual`, `npm -g`, `pip list`); sandbox storage breakdown; snapshot backup/reset.

**Closed green** — first full build at run `48768104423` @ `fc01fe2`; Inspector UI closed at run `48776367294` @ `fff732a` (both jobs, unslop gate clean):

- **Host MCP server** (`:core:mcp-server`): `KubedroidMcpHost` binds loopback `127.0.0.1:8787/mcp` (Ktor CIO + `mcpStreamableHttp`), per-boot `SecureRandom` Bearer token, `intercept(ApplicationCallPipeline.Call)` gate → HTTP 401 before the SDK; started/stopped from `KubeDroidApp` on `SandboxRuntime.serviceAttached`. `McpEndpoint` (in `:core:sandbox`) publishes `KUBEDROID_MCP_URL`/`KUBEDROID_MCP_TOKEN`, injected into both agent spawns.
- **Real tools** (no stubs): `linux_gui_screenshot` (in-container ImageMagick `import`+`convert`, downscaled, Base64 image block, XVFB guard), `linux_gui_input` (`GuiInput` argv-only xdotool sequences — click/move/drag/type/key, `DISPLAY=:1`), `sandbox_status` (engine, uptime, disk, Xvfb, skills + MCP counts). Registry = `McpToolSpec` list; M5 appends `apk_*` without refactor.
- **Shared Brain Sync** (`SharedBrainSync`): canonical `/root/.sandbox-shared/skills` + no-clobber merge + 3 symlinks; `brainScript` jq-slurps both configs, deep-merges the `kubedroid` entry (env `KUBE_MCP_OC/CL`), mirrors opposite-side servers (shape-converted, absent-keys-only), corrupt files left untouched with a marker. Wired into OpenCode/Claude boot + `health()`.
- **Inspector** (`feature/settings/…/inspector`): MCP tab scans both configs (`McpConfigScan`) and probes each entry live — HTTP/SSE via in-container curl, stdio via in-container process (8 s budget), Working `N tools · X ms` / Broken exact error, expandable tool lists, Re-Test / View Config / Remove (`jq del()` + atomic rename). Skills tab parses `SKILL.md` frontmatter (`FrontMatterParser`, block scalars, malformed/broken-symlink flags) with a native `multiplatform-markdown-renderer-m3` viewer. Tools & Storage tab: live `apt-mark`/`npm -g`/`pip list` inventory, `filesDir/sandbox` size breakdown, `.tar.zst` snapshot (`tar --zstd` in-container) and Reset Sandbox (stop → wipe → `BootstrapStore.reset()` → re-hydrate → back to bootstrap) behind confirmations.
- **Toolchain note**: kotlin-sdk-server pinned **0.14.0** — 0.15+/0.16.0 ship Kotlin 2.4 metadata that AGP 9.5.3's built-in Kotlin 2.2.10 cannot read (and KGP 2.4.x crashes on AGP 9.5's removed `BaseVariant` APIs); 0.14.0 is the newest buildable release with the identical API (`.sdk.` packages). npm bootstrap fixed to `@opencode/cli@2.5.1` (the `opencode` package doesn't exist); OpenCode abort route corrected to `POST /api/session/{id}/interrupt` per openapi.json@v2.5.1.
- **Tests**: `SandboxToolsTest` (GuiInput argv, status parsing/render), `McpProbeTest` (rpc body, plain/SSE parse, fake-Exec HTTP, local fake stdio server, never-blocks deadline), `SharedBrainSyncTest` (script contracts + payloads), `FrontMatterTest` (9), `McpConfigScanTest` (6), `SkillsScanTest` (5) — all green with the pre-existing suites. R8 `-dontwarn java.lang.management.**` for ktor's debugger probe.

## M4.5 — Real-device bootstrap hotfix

Trigger: on-device report of the M4 APK `01a6835` (Android 15, ARM64) — kernel probe/engine/rootfs/raw shell all fine (~2 min), but Toolset took **~18 min** (apt pulled `npm` + `imagemagick` with hundreds of recommends), Agents' `npm install -g` ran **~25 min then failed with an empty message** (`exit1:` blank tail), and the progress indicator disappeared after Rootfs.

**Closed green** — first pass red at run `48811941676` @ `5fc3b05` (three miscomputed expectations in the new test suites only), fixed in `9d863bf`, **green run `48812993028`** (both jobs, unslop gate clean):

- **Toolset slimmed**: `CORE_PACKAGES` drops `nodejs`, `npm`, `imagemagick` (`--no-install-recommends` was already passed — the bloat was the explicit packages). Node **22.24.0** now ships as the pinned official `linux-arm64` tarball (checksum from `nodejs.org/dist/latest-v22.x/SHASUMS256.txt`) extracted into the container's `/usr/local` — node+npm+npx in one archive, so the skill stage's `npm pack` still works; `scrot` (already in the apt set) replaces ImageMagick for captures.
- **Agents as native binaries**: both `npm install -g` calls replaced — OpenCode **v2.5.1** official `opencode-linux-arm64.tar.gz` (SHA from the GitHub release asset digest) and Claude Code **2.1.345** official `linux-arm64` binary from `downloads.claude.ai/claude-code-releases/…` (URL scheme + `manifest.json` checksum verified live against `claude.ai/install.sh`). Downloads are Android-side (existing resumable Range + SHA-256 downloader, byte progress) and piped into the container over stdin via the new `ContainerRunner.feedFile` — no host-path bind, identical under Shroot and PRoot. Stage ends with `opencode --version && claude --version`.
- **Readable failures**: `ContainerRunner` now merges stderr (`redirectErrorStream(true)` — npm/apt diagnostics went only to stderr, and an unread stderr pipe was a latent deadlock) and keeps an exact `OutputTail.Ring` (last 15 non-empty lines) past the head-capped capture; every stage error renders `result.diagnostics()`; the failure screen gains a **Copy error** action beside Retry.
- **Progress on every stage**: the block stays alive for all running stages — determinate `XX.X MB / YY.Y MB · Z.Z MB/s` (windowed `DownloadRate` meter) for the four downloads, a determinate package-count bar for apt (denominator from `apt-get -s`, phases parsed from `Get:`/`Unpacking`/`Setting up` — `AptProgress`), indeterminate wavy bar + live `MM:SS` timer (`Format.clock`) + 3-line rolling output preview otherwise. Retry still resumes at the failed stage only; completed stages and partial downloads are never wiped.
- **Screenshot**: `linux_gui_screenshot` captures with `scrot -o` and downscales host-side in Kotlin (`BitmapFactory`/`createScaledBitmap` → PNG) — ImageMagick fully gone; selftest additionally checks `scrot` + `zstd`.
- **Pins** (all recorded in `SandboxAssets` + `docs/RESEARCH.md` §5c): node `c43161714546e5d65752727747aa2cec49248b03429bc26d406a8c1b097cee85`, opencode `6afc1b953127381518082622e338aec53d4f11f4840d99c3123e3b8845f23372`, claude `15c947b38f057fae24a172a02f236e5d08dab8377f2c7b152c41905f59975ac1`.
- **Tests**: new `OutputTailTest` (7), `AptProgressTest` (7), `DownloadRateTest` (4) + `FormatTest` rate/clock + extended `SandboxAssetsTest`/`BootstrapStageTest` — green in `48812993028`.

## M5 — Zero-root APK sandbox & read-only Live Spectator

- Bcore module integration with manifest trimming (§3.4 contract).
- In-process ViewTree agent: `@eN` numbered snapshots (<10 ms), stable ref re-anchoring, `+/-/~` diffs, frame-quiescence auto-settle, `MotionEvent`/`EditText` injection, `PixelCopy` capture, guest `apk_logcat` by PID.
- All `apk_*` tools wired into the host MCP server (schemas §4).
- Live Spectator: split-pane/bottom-sheet, APK view ↔ Xvfb toggle, input disabled + `AI CONTROLLED • READ-ONLY` badge, Emergency Stop (<1 s to full halt).

### M5 implementation record (as built)

- **Vendored engine:** `third_party/{bcore,black-reflection,compiler}` @ `89b59836` (Apache-2.0, `third_party/NOTICE` authored — upstream has none), included as `:third_party:*` Gradle modules. `third_party/bcore/build.gradle` is a full AGP 9.5.3 port (settings-plugin SDK inheritance, NDK 29 ndkBuild → vendored `Android.mk` with prebuilt Dobby, arm64-v8a only, Java 21, JitPack for FreeReflection). No Kotlin in the vendored modules → no Kotlin-metadata risk; stable toolchain untouched.
- **Init:** `KubeDroidApp.attachBaseContext/onCreate` → `ApkSandbox` (exact BlackBox call order, per-step guards — a failure degrades `apk_*` with the message surfaced instead of killing the host). `ClientConfiguration`: our package, daemon off, launcher trampoline on.
- **Agent (clean-room):** `SandboxUiAgent` — main-process `ActivityLifecycleCallbacks` + `BlackBoxCore.addAppLifecycleCallback` (guest activities run in the **main** process; `:pN` are job-service workers only). LocalServerSocket `kubedroid-apk-agent`, one JSON line per request (`AgentProtocol`). Snapshot = decorView walk → `@e1..@e600` (`SnapshotIndex`), input = UI-thread `MotionEvent`/`KeyEvent`/EditText + `FrameQuiescence` (Choreographer quiet frames, 800 ms cap), screenshot = `PixelCopy` → downscaled PNG base64, `apk_logcat` = `logcat -d --pid=<host>`.
- **MCP:** twelve `apk_*` tools in `ApkTools` (mcp-server) appended to the registry next to the M4 tools; input tools reply with activity header + `+/-/~` diff only; `sandbox_status` now lists running sandboxed APKs. Install paths jailed to `filesDir` (`ApkPackageManager.jailedFile`).
- **Live Spectator:** `feature/preview` `LivePreviewSheet` (ModalBottomSheet, poll-only-while-open at 250 ms) with APK ↔ Xvfb chips, `AI CONTROLLED · READ-ONLY` pill (Lucide `shield_check`), package/window + measured fps + timestamp, Emergency Stop (`x` icon) → `SpectatorState.emergencyStop()` kills the agent turn + stops the APK. Workspace top-bar `Live Preview` chip toggles the sheet; Settings → Inspector → Tools & Storage gains **Installed Sandbox APKs** (Preview / Clear Data / Uninstall) backed by `InspectorViewModel.refreshApks`.
- **State/tests:** `SpectatorState` is a pure JVM state machine; unit tests added for protocol round-trips, `@eN` index/serializer, diff engine, spectator transitions, and all twelve tool schemas/handlers (clean degradation without an engine).
- **Status:** GREEN — `KubeDroid-APKs` run `48832640406` @ `bee1395` (both jobs; unslop gate 0 findings). CI-only gates held: local Gradle/Android builds unavailable in this sandbox. Build-fix trail: SDK-37 `Context.FINGERPRINT_SERVICE` compat patch in vendored Bcore, NDK 29 license step in CI, `api`-exposed bcore for the agent supertype, flat `op` AgentProtocol (sealed polymorphism dropped), plus workspace module deps.
## M6 — End-to-end hardening & full unslop treatment

- Full `/unslop-anything` review + detector pass over every screen; fix all findings.
- 120 Hz verification (Jank stats on device), IME inset audit (keyboard never covers composer), scroll/key stability audit.
- Error-handling audit: zero dead buttons, zero silent failures, zero placeholder stubs — every health check, picker and tool executes real logic.
- Finalize `README.md` (build, sign, release, security model, credits), verify signed Release APK on GitHub Actions artifacts, hold the `v1.0.0` tag until the full on-device flow passes.

### M6 implementation record (as built)

**Part 1 — real-device bootstrap hotfix (M5 APK `7ca8095` report):**
- **Agents blocker fixed:** the pinned OpenCode GitHub tarball extracts `./opencode` at the archive root — the stage had hardcoded `package/bin/*` (an npm-installer assumption). `BootstrapScripts` + `BootstrapPipeline.installArchive` now run two-phase installs: unpack + `find -type f -name <bin>` → host-side `resolveExecutable` (preference `package/bin` → `bin` → root → exact-name fallback) → `install -m 0755` + `<bin> --version`; an unrecognized layout fails with `ls -laR` of the temp dir, never a guessed path. Claude stays a single raw-ELF write (format confirmed live against Anthropic's `bootstrap.sh`) behind a gzip-magic sniff that switches to extract+find if the channel ever ships a tarball.
- **Skill stage hardened (would have failed next):** the pinned npm tarball nests the skill at `package/skills/unslop-anything/` — script now locates `SKILL.md` dynamically, copies the subtree into `/root/.sandbox-shared/skills/unslop-anything`, and links **three** targets (`~/.agents/skills`, `~/.config/opencode/skills`, `~/.claude/skills`) with `test -f` on each; missing `SKILL.md` prints the tarball listing.
- **Desktop audited:** bounded socket/openbox waits (20 s/10 s), output-draining daemon threads, clear IOExceptions — no hang paths.
- **Self-test extended:** runtimes + agent CLIs + skill links + X socket, then two live probes — host MCP `initialize` POST to `127.0.0.1:8787/mcp` (`--max-time 5`, any HTTP status = listening) and a bounded `opencode serve --hostname 127.0.0.1 --port <per-run>` boot (20×1 s poll, guaranteed kill, log tail on failure) — all inside a 5-minute stage bound.
- **Tests:** `BootstrapScriptsTest` pins every archive layout (root, `bin/`, `package/bin`, preference, missing→diagnostic), gzip sniffing, and the Skill/Self-test script contracts (three symlinks, MCP URL, serve flags, bounded loops).

**Part 2 — hardening pass:**
- **unslop-anything:** `detect --fail-on noticeable` over `app/ core/ feature/` — 0 findings (gate green in CI).
- **Insets audit:** keyboard can never cover inputs — Workspace Composer + Bootstrap shell under `imePadding()`; Settings provider-key list now `imePadding()` too (added this pass); navigation bars already covered by Scaffold `contentWindowInsets`; all sheets use `ModalBottomSheet` default system-bar insets.
- **120 Hz stability:** every `LazyColumn`/`items` call has stable keys (stages, shell lines, permissions, feed items, provider models, preflight facts); no dead buttons, no `TODO`/`FIXME`, no empty `onClick` handlers anywhere in `app/ core/ feature/`.
- **Provider/engine switching verified (code level):** engine pills (OpenCode ↔ Claude Code) swap adapters with `engineError` surfacing; model sheet lists provider models with FREE badges over the persisted provider-key vault; Live Spectator toggles APK ↔ Xvfb with Emergency Stop killing the agent turn + stopping the APK; bootstrap retry resumes only non-DONE stages from durable checkpoints.
- **`README.md` created:** architecture, zero-root guarantees, build/CI instructions, screenshot placeholder instructions, license + `third_party/NOTICE` credits.
- **Status: GREEN on `7f10d7e` — run `48858317408` (both jobs) ✓** (`v1.0.0` tag intentionally held: the full on-device flow — bootstrap → Workspace → MCP → APK Sandbox — must be verified on hardware first).

### M6 round 2 — real-device bug batch (verification build `da7fe1f`, Android 16)

All 7 bootstrap stages passed on hardware; the screen recording surfaced seven defects, all fixed in this batch:

1. **WorkspaceTopBar overlap (P0 UI)** — the bar emitted a `TopAppBar` plus sibling rows into the Scaffold `topBar` slot, which stacked them on one origin (chips over the status bar, `Model` over `OpenCode`). Rebuilt as one `Surface` + `Column(statusBarsPadding())`: row 1 = engine pills + Live Preview + Settings, row 2 = scrollable `Model`/`Effort`/`Mode` pills (`maxLines=1`, reasoning cycles instead of five permanent chips), 1dp divider under the whole bar.
2. **Shroot lease `errno=16` (P0 runtime)** — implemented the single-session multiplexer: embedded `SessionDaemon` (Python, toolset) runs inside ONE `shroot exec`; `GuestSession`/`SessionProcess` route every guest op (Xvfb 1280x720x24 + openbox, opencode serve, claude turns, scrot/`shroot path` readback, MCP/inventory probes, raw shell) over that channel; `GuestLease.mutex` serializes pre-session direct execs; session+desktop start at the Desktop stage, are revived by `ensureRuntimeSession()` on Workspace entry/service restart, and die together on Stop. Daemon smoke-tested live (15/15).
3. **Claude root refusal** — `claudePrint` pins `IS_SANDBOX=1` (verified against the pinned 2.1.345 binary; the guard is `getuid()===0 && IS_SANDBOX!=="1"`), so `bypassPermissions` starts as root.
4. **105.66 GB breakdown + 519 MB cache** — `DiskUsage` sums `Os.lstat` `st_blocks*512` with `(dev, ino)` hardlink dedup and no symlink following (JVM tests inject stats); Tools & Storage gains **Clear download cache**, and the pipeline auto-prunes `downloads/` once all 7 stages pass.
5. **OLED × Dynamic color** — `resolveKdColorScheme` forces `background`/`surface`/`surfaceContainerLowest` to `Color.Black` *after* the dynamic scheme, so Material You only tints accents.
6. **`/models` typed in composer** — `LocalSlash.intercept` in `WorkspaceViewModel.submit()` runs `/models`, `/clear`, `/compact` locally (same dispatch as the sheet); `/init` and `/<skill>` still pass through to the agent.
7. **Installed Sandbox APKs** — `SandboxApkFilter` hides `top.niunaijun.blackbox.*` (boundary-safe) and the host package; every real APK keeps Preview/Clear Data/Uninstall; **Install APK** picker (`ACTION_OPEN_DOCUMENT`, `application/vnd.android.package-archive`) stages into the filesDir jail and hands off to BlackBox.

**Status:** pending `KubeDroid-APKs` green; **`v1.0.0` still held** for the user's device re-verification.
