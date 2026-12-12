# RESEARCH — Live Upstream Inspection (Phase 0)

Date: 2026-12-10 · Branch: `arena/06f18990-kubedroid` · Researched against live GitHub/Maven/npm metadata, official docs, and installed CLI binaries. Every version below was verified **today**, not from memory.

---

## 1. `erkamyaman/unslop-anything` — v3.5.0 (skill + detector + CI gate)

| Fact | Value |
|---|---|
| Latest release | `v3.5.0`, published 2026-12-06 (repo `main`, MIT, 3.5k stars) |
| npm package | `unslop-anything@3.5.0` (`bin: unslop-anything → cli/install.js`, `files: [skills, cli]`, Node >= 18, zero runtime deps) |
| Skill layout | `skills/unslop-anything/` = `SKILL.md` + `reference/` (android.md, chart.md, report.md, styles/*, tells.md, treatment.md, …) + `scripts/` (`detect.js`, `record.js`, `hook.js`, `dom-probe.js`) + `agents/openai.yaml` |
| SKILL.md frontmatter | `name`, `description`, `argument-hint` — commands: `review`, `treat`, `style <name>`, `scan`, `chart`, `follow-up` |

**Detector CLI (verified against README + `docs/detector.md`):**

```bash
npx unslop-anything detect <paths...>            # human report
npx unslop-anything detect --json <paths>        # machine output
npx unslop-anything detect --sarif out.sarif <paths>
npx unslop-anything detect --list-rules          # all 45 rules + fixes
npx unslop-anything detect --fail-on critical|noticeable|minor   # default: minor
npx unslop-anything detect --platform mobile|web|universal       # else inferred from nearest package.json
```

- Exit codes: `2` = findings at/above `--fail-on`, `1` = error/no scannable files, `0` = clean. **No rule is currently rated `critical`** — gate CI at `--fail-on noticeable` so minor findings report without failing the job (per upstream docs' own CI advice).
- Silence: `// unslop-anything-ignore <rule-id>` (XML/CSS/JSX variants exist) or `.unslop-anything/config.json` → `{ "ignoreRules": [...], "ignorePaths": [...] }` (`*`, `?`, `**` globs allowed).
- Auto-skipped: dependency/build folders (`node_modules`, `build`, `dist`, `generated`, any dot-folder…), test folders/files (`*Test.kt`, `androidTest`, …), files > 1,000,000 chars.
- Compose/Android XML rules are read directly (no model, no network).

**GitHub Action:** `erkamyaman/unslop-anything@v3.5.0` (composite). Inputs: `path` (space-separated, default `.`), `fail-on` (default `minor`), `platform`, `sarif`. Writes the report to `$GITHUB_STEP_SUMMARY`, outputs `exit-code`, fails the job with the detector's own exit code. Pinned tag ⇒ rules only change when we move the pin.

**Agent install targets (needed for in-sandbox agents):**

| Agent | Path |
|---|---|
| Claude Code | `~/.claude/skills/unslop-anything` |
| OpenCode / Codex / Cursor | `~/.agents/skills/unslop-anything` |
| Per-project | `npx unslop-anything --project` (commits `.unslop-anything/`) |
| Any SKILL.md reader | `npx unslop-anything --dir <skills-dir>` |

→ In-sandbox plan: extract the npm tarball (registry.npmjs.org) into `/root/.sandbox-shared/skills/unslop-anything`, then symlink `~/.agents/skills/unslop-anything` and `~/.claude/skills/unslop-anything` → shared. Node 18+ required inside rootfs (already in toolset).

**`.unslop-anything/chart.md` format** (from `reference/chart.md` — verbatim structure):

```markdown
# Chart
Stack: <framework and version>
Platforms: <...>
Visits: on/off

## Top tasks
1. <task, and the screen it starts on>

## Users and context
<one or two lines>

## Brand
- Color: <hex and where it comes from>
- Type: <faces and where they are used>
- Keep: <brand decisions that win over a tell>
- Style: <style name per platform and the date, or none>

## Accepted
- <tell or rule id>: <why it stays, who decided, date>

## Off limits
- <screen or control>: <why>
```

---

## 2. Linux container engines

### 2a. `mekhontsev/shroot` — **v1.2.0** (primary engine)

| Fact | Value |
|---|---|
| License | **GPL-3.0** (repo) — see compliance note below |
| Latest release | `v1.2.0` 2026-12-09; assets: `shroot-1.2.0-android-aarch64.tar.gz` (+ `.sha256`), `shroot-1.2.0-linux-aarch64.tar.gz`, `shroot-termux-aarch64.deb` |
| Kernel floor | **Linux 5.15** minimum — design support floor, *no post-5.15 kernel interface is required* (`kernel-compatibility.md`) |
| On Android | Runs under the **app's own UID** (incl. Termux) or Android shell; guest root `0:0` is emulated inside the VFS, host UID/SELinux/app-sandbox protections still apply |
| Probe | `shroot --probe` = "checks runtime capabilities under the current host identity, without installing an environment"; `shroot --version` identifies the binary (`library.md`) |
| Build | CMake + Ninja; Android cross-build: NDK CMake toolchain with `ANDROID_ABI=arm64-v8a`, `ANDROID_PLATFORM=android-34`; `SHROOT_BUILD_RUNTIME=OFF` = client library + CLI only; `SHROOT_STATIC_RUNTIME=ON` = self-contained executable bundle; `SHROOT_SQLITE=bundled|system` (bundled is pinned + hash-verified) |
| Bundle audit | Release bundles are audited by `tests/audit_bundle.py artifacts/shroot-$version-android-aarch64.tar.gz` |

**CLI contract (verified `README.md` + `library.md`):**

```sh
shroot --probe
shroot install debian:stable --name debian            # OCI image
shroot install alpine-rootfs.tar.gz --rootfs --name alpine
shroot install "$url" --rootfs --sha256 "$sha256" --name x
shroot exec <name> -- /bin/sh -c 'id; uname -a'
shroot login <name>
shroot backup <name> out.tar.zst && shroot restore out.tar.zst --name restored
shroot list | resolve NAME | path NAME   # JSON output for scripting
shroot remove <name> && shroot prune
```

`libshroot` C API (embedding.md): install/import/launch/cancel/backup/cleanup; guest execution runs **out of process** (library installs no signal handlers in the host); client-only builds need a compatible runtime bundle.

**License constraint (actionable):** GPL-3.0 binary inside an Apache-2.0 APK = distribution of a combined work → we must provide Corresponding Source for shroot (pointer + offer in `README`/`NOTICE`, source tag pinned to the shipped version) and keep it as a **separate process** (aggregate, no linking into our code). `libshroot.so` is only ever `dlopen`/`exec`'d as an opaque tool, never linked. Alternative for later milestones: fetch+verify the bundle at first boot instead of shipping it (the bootstrapper already does SHA-256 downloads) — decided in `docs/ARCHITECTURE.md`.

### 2b. `termux/proot` — fallback for kernels < 5.15

| Fact | Value |
|---|---|
| License | GPL-2.0 (Termux packaging) — same separate-process rule as above |
| Termux package version | `5.1.107.105` (`termux-packages/packages/proot/build.sh`), depends `libandroid-shmem`, `libtalloc`, `PROOT_UNBUNDLE_LOADER=$PREFIX/libexec/proot` |
| Build | `make -C src PROOT_WITH_LIBANDROID_SHMEM=true` + `-DARG_MAX=131072` |

**Android 10+ W^X packaging (verified against `xtekky/gpt4free` `projects/android/prepare_proot.py` + `docs/android-container.md`, which ships this exact pattern):**

> "Android blocks `execve()` of binaries in app-writable storage. PRoot and its static ELF loader therefore have to live in the APK's native library directory, which is installed read-only."

- Ship `bin/proot` → `jniLibs/<abi>/libproot.so`, `libexec/proot/loader` → `jniLibs/<abi>/libproot_loader.so`.
- `android { packaging { jniLibs { useLegacyPackaging = true } } }` forces install-time extraction into read-only `nativeLibraryDir`.
- `PROOT_LOADER` + `PROOT_TMP_DIR` env vars point proot at that loader and a writable scratch dir; support libs (`libtalloc.so.2`, `libandroid-shmem.so`) stay in app-writable storage — **dlopen-class loading of writable files is allowed; they are data, not executed entry points**.
- Fallback decision: `shroot --probe` exit status selects Shroot (kernel ≥ 5.15); otherwise PRoot.

---

## 3. `ALEX5402/NewBlackbox` — `Bcore` APK virtualization (Apache-2.0)

| Fact | Value |
|---|---|
| License | Apache-2.0 (repo + LICENSE) |
| Module | `Bcore/` (own `build.gradle`, `consumer-rules.pro`, AOSP-style AIDL: `IActivityManager`, `IPackageInstaller`, …) — included as a Gradle module, **not** an AAR fileTree (README's AAR snippet is for binary integration) |
| Build prereqs (README) | JDK 17, Android SDK 34+, **NDK 29.0.13846066**, Android Studio Arctic Fork+ |
| Compat | Android 5.0 (API 21) – 16+; ARM64/ARMv7/x86; "No Root Required — runs entirely in userspace" |
| Worker processes | `Bcore` manifest declares `android:process=":p0"` … `":p8"`+ for virtual app containers and `android:process="@string/black_box_service_name"` for core services (verified in `Bcore/src/main/AndroidManifest.xml`) — **the in-process ViewTree agent hooks `ActivityLifecycleCallbacks` inside these `:pN` child processes, not the host UI process** |
| Core API (`Docs.md`) | `BlackBoxCore.get().installPackageAsUser(File\|String\|Uri, userId) → InstallResult`, `uninstallPackage(pkg, userId[, keepData])`, `clearAppData(pkg, userId[, "cache"\|"data"])`, `getInstalledApps(userId) → List<AppInfo>`, `getAppInfo`, `isAppInstalled`, `setAppEnabled/…Permission/…Setting`, `startVirtualProcess/stopVirtualProcess(pkg, userId)`, `getProcessInfo`, `BlackBoxCore.getPackageManager()` |
| Credits | Derived from VirtualApp/VirtualAPK; native hooks Dobby/xDL; reflection BlackReflection/FreeReflection |

**Integration constraints:** (a) manifest merge — Bcore's large `<uses-permission>` set must be filtered (manifest-merger `tools:node`/remove) because our zero-privilege contract forbids storage/SMS/GMS-style permissions the virtual engine requests for *guest* apps; (b) `debuggable`/`extractNativeLibs` interplay; (c) child `:pN` processes must be excluded from our Foreground-Service kill path.

**Verified against the vendored source (`third_party/bcore/`, M5 as-built — ground truth over `Docs.md`):**

- **Process model (corrects the table above):** guest activities run **in the main host process** — `LauncherActivity`, the FileProvider and `ProxyVpnService` are main-process components; `:black` hosts `SystemCallProvider`, `ProxyBroadcastReceiver` and the daemon `DaemonService`; `:p0…:p49` are **only** `ProxyJobService` workers + `ProxyPendingActivity$Pn` trampolines. Therefore the clean-room `SandboxUiAgent` registers `Application.ActivityLifecycleCallbacks` in the **main** process (plus `BlackBoxCore.addAppLifecycleCallback` for guest-application hooks), and `apk_logcat --pid=` = the host pid.
- **Init sequence (must run in this order):** `attachBaseContext` → `closeCodeInit()` → `onBeforeMainApplicationAttach(app, base)` → `doAttachBaseContext(base, ClientConfiguration)` → `onAfterMainApplicationAttach(app, base)`; `onCreate` → `doCreate()` (installs system hooks, brings up `:black` on demand) → `addAppLifecycleCallback(agent)`. `ClientConfiguration` (abstract, `top.niunaijun.blackbox.app.configuration`) requires only `getHostPackageName()`; daemon off, launcher trampoline on.
- **Real `BlackBoxCore` API ( Docs.md is wrong about several names):** `installPackageAsUser(File, userId) → InstallResult{success, packageName, msg}`, `uninstallPackage(pkg)` (**one arg**), `clearPackage(pkg, userId)`, `stopPackage(pkg, userId)`, `launchApk(pkg, userId) → boolean`, `getInstalledPackages(flags, userId)`, `getPackageManager()` returns the **host** `PackageManager`, `addAppLifecycleCallback(AppLifecycleCallback)`. `AppLifecycleCallback extends ActivityLifecycleCallbacks` and adds `before/afterApplicationOnCreate`, `beforeCreateApplication`, `before/afterMainActivityOnCreate`, `onStoragePermissionNeeded` — the extension point our agent subclasses.
- **AGP 9.5.3 port (`third_party/bcore/build.gradle`):** plugins alias, compileSdk/minSdk/targetSdk inherited from the `com.android.settings` settings plugin (no per-module SDK), no `aidlPackagedList`, `ndkVersion 29.0.13846066` at `android{}` scope with `externalNativeBuild.ndkBuild → src/main/cpp/Android.mk` (prebuilt static Dobby + xdl, `c++17`, `max-page-size 16384`), ABI `arm64-v8a` only, Java 21, modern lint/packaging DSLs. `black-reflection`/`compiler` are plain `java-library` (Java 17, zero Kotlin — no metadata risk). FreeReflection 3.2.2 resolves from **JitPack** (added to `dependencyResolutionManagement`). Upstream has **no NOTICE** — we author `third_party/NOTICE` (Apache-2.0 + Dobby/xDL MIT + credits).
- **MCP surface:** twelve `apk_*` tools registered through the existing `McpToolSpec` registry (`apk_install/uninstall/list/launch/stop/snapshot/tap/swipe/type/key/screenshot/logcat`); input tools return **only** the activity header + `+/-/~` ref diff (fresh `@eN` re-read via `apk_snapshot` when refs shift); `sandbox_status` appends running sandboxed APK packages.

---

## 4. `hridaya423/phonedriver` — **AGPL-3.0 → clean-room only** (protocol study)

Facts worth encoding (from README + docs links; **no code may be copied**):

- **Snapshot format:** compact numbered tree — `@e1 button "Search Settings"`, indented children, type + visible text + state on one line (`@e24 switch "Dark theme" off`). ~2.7x fewer tokens than mobile-mcp (their measurement, 2026-12-05).
- **Diff protocol:** after an action the reply contains only `+ <line>` (appeared), `- <line>` (left), `~ <old> → <new>` (changed).
- **Frame quiescence:** "phonedriver waits until the screen stops changing before it replies" — settle before responding; no polling by the model; screenshot only when pixels are needed.
- **Stable refs:** a daemon remembers which `@e` number is which element, so a tap still lands after a list scrolls.
- **Android implementation (theirs, ADB-based):** small Java helper over adb, reads accessibility tree via `UiAutomation`, streams screen H.264 for settle detection.
- **Approval guard:** destructive actions (pay, install) ask first; secrets never typed as plain text.
- **Our clean-room version (required by spec):** walk the sandboxed `Activity.window.decorView` hierarchy **in-RAM inside the `Bcore :pN` process**, assign `@e` ids, inject `MotionEvent`/`EditText` input directly on the UI thread, capture frames via `PixelCopy`/offscreen `VirtualDisplay`, compute `+/-/~` diffs, auto-settle on `Choreographer` frame idleness. Zero ADB, zero Shizuku, zero AccessibilityService, zero phonedriver code.

---

## 5. AI agent backends

### 5a. `anomalyco/opencode` — **v2.5.1** (MIT)

| Fact | Value |
|---|---|
| Latest release | `v2.5.1` (2026-12-09); npm `@opencode/cli@2.5.1` (dist-tags: `latest` 2.5.1) |
| Repo layout note | CLI is now dual implementation (Rust `packages/cli-rs` delegates `serve` to the TypeScript binary) — npm package is the supported distribution for Android rootfs |
| Built-in agents | `build` (default, full access), `plan` (read-only, denies edits, asks before bash), `general` subagent (`@general`) |

**`opencode serve` (docs `server.mdx`, current):**

```bash
opencode serve [--port <n=4096>] [--hostname <127.0.0.1>] [--cors <origin>]... [--mdns] [--mdns-domain]
```

- **Auth:** `OPENCODE_SERVER_PASSWORD` enables HTTP Basic auth; username defaults `opencode`, override with `OPENCODE_SERVER_USERNAME`. Source `packages/cli/src/env.ts` still reads legacy `OPENCODE_PASSWORD` first, then falls back to `OPENCODE_SERVER_PASSWORD` — set **both** in the sandbox env to be safe.
- **Streaming:** `GET /event` = SSE bus (first event `server.connected`); `GET /global/event` global SSE. Fallback: `opencode run --format json` (raw JSON events) — flag verified in `cli.mdx` (`--format default|json`).
- **Key endpoints — VERIFIED against the shipped `@opencode/cli` 2.5.1 binary + its `openapi.json` (2026-12-11):**
  - `POST /session/:id/prompt` — **`prompt_async` no longer exists in 2.5.1** (0 hits in the binary); `/prompt` returns as soon as the message is queued (the old async semantics). Body is strict `{text}` (`PromptInput`, `additionalProperties:false`) — legacy `parts`/`agent`/`model`/`effort` keys → **HTTP 400**.
  - `POST /session/:id/agent` → `{"agent":"build"|"plan"}` · `POST /session/:id/model` → `{"model":{providerID, id, variant?}}` (strict `Model.Ref`; **`providerID`/`id`, not `modelID`**; reasoning effort rides on `variant` — effort levels are model variants upstream).
  - Also live: `GET /global/health` · `GET /provider` · `GET /config/providers` · `POST /session` · `POST /session/:id/compact` · `POST /session/:id/abort` · `GET /session/:id/message` · `GET /event` SSE · `GET /mcp` · `GET /doc` (OpenAPI 3.1). Wait semantics: `POST /experimental/session/:id/wait` or `session.execution.*` SSE events.
- **⚠ Discrepancy to resolve at runtime:** repo's `packages/protocol/openapi.json` (171 paths) lists everything under **`/api/...`** (e.g. `POST /api/session/{sessionID}/prompt_async`, `GET /api/provider`), while `server.mdx` documents unprefixed paths. The adapter's handshake **probes `GET /global/health` and `GET /api/global/health` once per boot and caches the working prefix** (documented in ARCHITECTURE §AgentEngine).
- **Free / no-login models (verified source):** TUI `DialogFreeModels` = "Model picker for users without a connected provider"; predicate `isFreeModel(m) = m.cost.length > 0 && m.cost.every(c => c.input === 0)` (`packages/tui/src/component/model-options.tsx`). → Our Model sheet marks a model `FREE` with the identical rule against `GET /model`/`GET /config/providers` payloads; no login required for those.
- **Config:** `~/.config/opencode/opencode.json` (XDG), auth store `~/.local/share/opencode/auth.json`. Env: `OPENCODE_CONFIG`, `OPENCODE_CONFIG_CONTENT`, `OPENCODE_PERMISSION`.
- **MCP:** `GET /mcp` returns `{[name]: MCPStatus}`; config file `~/.config/opencode/opencode.json` `mcp` block.

### 5b. Claude Code headless — **v2.1.341** (verified by installing from npm and running `claude --help`)

All required flags exist in the current release:

```text
-p, --print
--input-format text|stream-json            (only with --print)
--output-format text|json|stream-json      (only with --print)
--verbose                                  ("Override the verbose setting")
--include-partial-messages                 (only --print + stream-json out)
--replay-user-messages                     (only stream-json in + stream-json out)
-r, --resume [value]                       (session id or name, or picker)
--session-id <uuid>
--mcp-config <json-file-or-string>         (+ --strict-mcp-config)
--settings <file-or-json>                  (+ --setting-sources user,project,local)
--permission-mode acceptEdits|auto|bypassPermissions|manual|dontAsk|plan
--dangerously-skip-permissions / --allow-dangerously-skip-permissions
--model <alias|full-name>   --effort low|medium|high|xhigh|max   --fallback-model ...
--add-dir <dirs>  --system-prompt / --append-system-prompt  --no-session-persistence
```

- Session files under `~/.claude/`; MCP config `~/.claude/.mcp.json`; skills `~/.claude/skills/` (matches unslop-anything install table).
- Event stream = NDJSON on stdout: `assistant`/`user`/`result` messages with `content_block_delta` partials when `--include-partial-messages`; tool_use / tool_result / thinking blocks parse per `stream-json` schema. `--replay-user-messages` acks stdin writes (flow control).
- Auth: `ANTHROPIC_API_KEY` env or `~/.claude` OAuth keychain — our Keystore vault writes the key to env at spawn.

### 5c. M4.5 standalone-binary install channels (verified live 2026-12-10)

Real-device M4 showed `npm install -g` takes ~25 min and apt's `npm`+`imagemagick` drag in hundreds of recommends debs (18 min). Replacements, all SHA-256 pinned:

| Tool | Channel | Pin |
|---|---|---|
| Node.js 22 LTS | `nodejs.org/dist/v22.24.0/node-v22.24.0-linux-arm64.tar.gz` — checksum from `dist/latest-v22.x/SHASUMS256.txt` | `c43161714546e5d65752727747aa2cec49248b03429bc26d406a8c1b097cee85` |
| OpenCode 2.5.1 | official GitHub release asset `anomalyco/opencode/releases/download/v2.5.1/opencode-linux-arm64.tar.gz` (layout `package/bin/opencode`, same as `opencode.ai/v2/install`); SHA from the release asset digest | `6afc1b953127381518082622e338aec53d4f11f4840d99c3123e3b8845f23372` |
| Claude Code 2.1.345 | scheme read from live `https://claude.ai/install.sh` (= `downloads.claude.ai/claude-code-releases/bootstrap.sh`): `…/{version}/linux-arm64/claude`, checksum in `…/{version}/manifest.json` → `platforms["linux-arm64"].checksum` | `15c947b38f057fae24a172a02f236e5d08dab8377f2c7b152c41905f59975ac1` (325 969 664 bytes) |

Install mechanism: Android-side download (byte progress + resume + SHA) → bytes piped into the container over stdin (`ContainerRunner.feedFile`) → `tar -x`/`cat >` into `/usr/local{,/bin}` — no host-path bind, works identically under Shroot and PRoot.

---

### 5d. M6 live artifact verification (2026-12-11, this session)

| Artifact | How verified live | Result / consequence |
|---|---|---|
| `unslop-anything@3.5.0` npm tarball | `curl registry.npmjs.org` + `tar -tzf` (28 entries) | Skill is nested at `package/skills/unslop-anything/SKILL.md`, **not** the tarball root — the old `--strip-components=1` + root `test -f` would have failed the Skill stage on the next device run. Script now locates `SKILL.md` with `find -print -quit`, copies the subtree, and links **three** targets: `~/.agents/skills`, `~/.config/opencode/skills`, `~/.claude/skills`. |
| `@opencode/cli@2.5.1` npm tarball | `curl registry.npmjs.org` + `tar -tzf` | `package/bin/opencode.exe` + `postinstall.mjs` — the npm-style `package/bin` layout the M4.5 hardcode assumed (that assumption came from opencode.ai's installer layout, not the GitHub asset). |
| `opencode-linux-arm64.tar.gz` (pinned, GitHub release v2.5.1) | `gh release view` metadata: 132,082,464 B (matches pin); asset body not downloadable from this sandbox (egress allowlist stops at `objects.githubusercontent.com`) | Ground truth from the M4.5 device failure: extracts `./opencode` at the **archive root** (`cp: cannot stat '.../package/bin/*'`). Install is now two-phase: `find` candidates → host-side resolver (preference: `package/bin` → `bin` → root → any exact-name match) → `install -m 0755` + `--version` verify; unrecognizable layouts fail with `ls -laR` of the temp dir. |
| Claude Code `2.1.345` linux-arm64 | Anthropic `bootstrap.sh` fetched live from `downloads.claude.ai` | The channel serves a **raw file** at `/{ver}/linux-arm64/claude` (installer downloads it, sha256-checks, `chmod +x` — no tar step; a `claude.zst` fast path exists upstream). Install stays a single raw write + `chmod 755` + `claude --version`, with a host-side gzip-magic sniff (`BootstrapScripts.looksGzip`) switching to extract+find if the channel ever ships a tarball. |
| `opencode serve` flags | `packages/cli-rs/.../help/serve.txt` fixture fetched live from the repo | `opencode serve --hostname <string> --port <integer>` (plus `--cors/--service/--stdio`). The Self-test probe starts it on a per-run port (`4200 + $$ % 700`), polls with bounded `curl --max-time`, always kills it — no flag guessing, no hang. |
| Host MCP probe | `SandboxRuntime.serviceAttached` set at service bind, before the pipeline runs; Shroot/PRoot share the app's network namespace | Self-test POSTs an MCP `initialize` to `http://127.0.0.1:8787/mcp` with `--max-time 5`; any HTTP status counts as listening (`000`/empty = refused → fail). |

#### Round 2 (device bugs from the M6 verification build)

| Question | How verified live | Result / consequence |
|---|---|---|
| Shroot lease/locking model | `mekhontsev/shroot` docs fetched this session (`images.md`, `inode-store.md`, `namespace-execution.md`, `shroot.h`) | Each open store keeps a **shared lifetime lock**; "exclusive offline maintenance fails with EBUSY while an owner retains the store", and the integration suite exercises *independent concurrent operations*. On device, concurrent `shroot exec` processes still collided (`shroot: library … Device or resource busy`, errno=16 — Xvfb vs Inspector probes). Fix per the M6 directive: **exactly ONE engine exec** — `SessionDaemon` (embedded Python multiplexer: `exec`/`spawn`/`kill`/`write`/`close_stdin`/`shutdown` over tab+base64 line framing) runs inside the single session; host-side `GuestLease.mutex` serializes the handshake against pre-session direct execs. The daemon passed a 15-case live smoke suite this session (ping, env exec, ms-bounded timeout `-9`, spawn/status/kill, child stdin write+close, exit/line events, **4 concurrent execs**, clean shutdown). |

#### Round 3 — mobile UI references (M8 design study)

Studied before touching any Compose UI, per the device report's mandate.

| Source | What was read | Layout/architecture takeaways for KubeDroid |
|---|---|---|
| `mistqkw/cl0udly-mobile` (Compose OpenCode client) | `ui/screens/ChatScreen.kt`, `ui/components/Composer.kt`, `ui/screens/SettingsScreen.kt`, `ui/components/Wordmark.kt` | (1) **One screen, floating chrome**: a full-bleed `LazyColumn` runs *under* a measured top bar and bottom composer (`onSizeChanged` → `topPad`/`bottomPad`), with a gradient shade instead of a hard edge. (2) **Top bar = one slim row**: left = menu + model pill, right = round usage/more buttons — no title, no second row. (3) **Composer = one rounded card** (28–30dp, 1dp border) pinned `BottomCenter` with `imePadding() + navigationBarsPadding()`; placeholder `maxLines=1`; plus button left, send circle right that recolors when ready. (4) **Stick-to-bottom engine**: `nearEnd()` 160dp threshold, drag cancels stick, smooth `scrollBy` follow — no jumps. (5) **Settings = hub + sub-pages**: `SectionLabel` groups of `SettingsRow(title, subtitle, icon, chevron, onClick = nav.push(...))`, each sub-page a `TopAppBar` + Back. (6) Empty states are skeleton conversations, never blank voids. |
| `Eslamasabry/opencode-mobile-next` (Kotlin/Compose OpenCode & Claude Code client) | `native/feature/chat-composer/.../ComposerScreen.kt`, `chat/.../ChatHeaderBar.kt`, `chat/start/ChatStartArea.kt`, `settings/.../CrashSettings.kt` | (1) **Composer column**: `navigationBarsPadding + imePadding` on the root column; a **status strip of chips sits ABOVE the text box** (Stop, model, approvals); chips dismiss the keyboard before opening sheets. (2) **Field**: borderless (`framed = false`), 1–3 lines auto-expand, trailing send/mic slot; long text opens a full-screen editor sheet. (3) **Header**: `KitTopBar` + menu groups/sheets + inline notices (`KitErrorNotice`) — errors render as notices, never crashes. (4) **Empty state**: facts line + starter suggestion chips (`ChatStartArea`). (5) **Settings**: entries-based hub (`SettingsEntries`/`LibraryEntries`) with `KitSectionLabel` + `KitRow` groups and dedicated sub-screens. (6) **Crash reports are a first-class setting** (`CrashSettings`: "offer a report after it closed unexpectedly") — validates the Last Crash Log page. |
| Actual OpenCode TUI (user-supplied screenshot) | centered `opencode` wordmark on empty state; bottom composer card with left accent stripe; `Ask anything…` input; inline `Build · Model · Provider · Effort` controls inside the composer bottom; `tab switch agent` / `ctrl+p commands` hints | Adopted directly: KubeDroid's empty state gets a centered monospace `KUBEDROID` wordmark; the composer card gets a **3dp left accent stripe** (primary for Build, secondary for Plan) with `Ask anything…` and the `Build/Model/Effort` chips + slash/attach/send living **inside the card bottom row** — all prompt controls thumb-first, never in the top bar. |
| `erkamyaman/unslop-anything` (design guide, not just linter) | `/unslop-anything` visual/UX principles | Applied per screen: real hierarchy (one primary action per row), thumb-reachable controls, no truncated labels (single-line pills sized to content, never ellipsised buttons), grouped settings instead of a wall of text, empty states that teach the next action, consistent 48dp touch targets, Lucide-only icons. |
| Claude Code root guard (v2.1.345) | Bundle-source check quoted in `anthropics/claude-code#58150` (`getuid() === 0 && IS_SANDBOX !== "1" && CLAUDE_CODE_BUBBLEWRAP !== "1"` → refusal), corroborated by independent tests on 2.1.282/2.1.322/2.1.329; the pinned `@anthropic-ai/claude-code-linux-x64@2.1.345` binary was downloaded from the npm registry this session and `strings`-verified to contain both `IS_SANDBOX` and the exact refusal text | `--permission-mode bypassPermissions` (our adapter's BUILD mode) hits the same root refusal as `--dangerously-skip-permissions`. `SandboxCommand.claudePrint` now always injects `IS_SANDBOX=1` (exact value — `yes`/`true` are rejected upstream); pinned by `SandboxCommandTest`. The alternative (non-root `agent` user) would move HOME/credentials/ownership and was not needed once the env switch was verified against the real binary. |

---

## 6. Embedded MCP server + Compose stack

| Artifact | Verified version / API |
|---|---|
| MCP Kotlin SDK | **`io.modelcontextprotocol:kotlin-sdk-server:0.14.0`** — pinned below latest 0.16.0: 0.15+/0.16 ship Kotlin 2.4 metadata that AGP 9.5.3's built-in Kotlin 2.2.10 cannot read (and KGP 2.4.x crashes on AGP 9.5's removed `BaseVariant` APIs); 0.14.0 (Kotlin 2.3.21) is the newest buildable release with the identical `mcpStreamableHttp`/`addTool` API under `io.modelcontextprotocol.kotlin.sdk.*` packages (0.16 renamed them) |
| SDK server API | `Application.mcp { }` **exists** (`KtorServer.kt:184`) alongside `Application.mcpStreamableHttp { }` (`:289`); old SSE route is `@Deprecated("Use mcpStreamableHttp instead")`. README quick-start: `embeddedServer(CIO, host="127.0.0.1", port) { mcpStreamableHttp { mcpServer } }`, tool registration `mcpServer.addTool(name, description, ToolSchema(properties=…)) { req -> CallToolResult(listOf(TextContent(…))) }`. Endpoint path `/mcp` (MCP Inspector default). |
| Ktor | **Not transitive** — must add engine explicitly; we use `io.ktor:ktor-server-cio` (Netty is not Android-safe). |
| Material 3 | **`androidx.compose.material3:material3:1.5.0` STABLE** (2026-11-18). Requires **Compose BOM 2026.11.01 / Compose 1.13, Kotlin ≥ 2.2, compileSdk 37.1**. Latest alpha `1.6.0-alpha02` (2026-12-02). |
| M3 Expressive status | **Stable in 1.5.0:** ButtonGroup, ToggleButton (`TonalToggleButton`→`FilledTonalToggleButton`), SplitButton (`SplitButtonLayout` **deprecated**), FloatingToolbar, FAB menu, wavy progress indicators, shape-morphing, `MotionScheme`, state-based `TextFieldState` fields (value-based overloads deprecated). **Still experimental:** `LoadingIndicator` (shape-morphing), material shapes, carousel parallax. Breaking 1.4→1.5: Slider/RangeSlider stateful (`onValueChange` required), `rememberBottomSheetState` replaces `rememberModalBottomSheetState`, `isAtTop`→`isAtStart`, `SecureTextField` default obfuscation `TextObfuscationMode.System`. |
| Markdown | **`com.mikepenz:multiplatform-markdown-renderer-m3:0.46.0`** stable (2026-10-13); `0.47.0-rc01` exists (2026-12-05) — pin stable. Zero-WebView rendering. |
| Icons | Material Symbols Rounded as VectorDrawables (androidx `material-icons` subset is insufficient → ship generated VDs). JetBrains Mono TTFs from `github.com/JetBrains/JetBrainsMono`. |

---

## 7. Environment constraints of this build sandbox (drives CI strategy)

- Local sandbox: **no JDK, no Gradle, no Android SDK**; outbound network restricted to github.com / api.github.com / codeload / registry.npmjs.org / pypi.org.
- Therefore: **all Gradle/Android builds + APK signing run in GitHub Actions**; local verification = `npx unslop-anything detect …` (works — npm) + JSON/Kotlin lint review. GitHub secrets already configured: `ANDROID_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` (= `release`), `KEY_PASSWORD`.
- Release-asset downloads (shroot tarball) work in CI (full network) but **not** from this sandbox (redirect to `release-assets.githubusercontent.com` blocked) → native-binary fetching is a scripted, SHA-256-pinned CI step, never a manual paste.

---

## 8. Decisions recorded from this research

1. Gate CI with `erkamyaman/unslop-anything@v3.5.0`, `fail-on: noticeable` (upstream-recommended; `critical` currently never fails).
2. Shroot 1.2.0 primary (≥ 5.15), termux-proot 5.1.107.105 W^X fallback; both as opaque out-of-process tools with pinned SHA-256.
3. OpenCode adapter speaks REST+SSE with runtime `/api` prefix probe; free-model badge = `cost.input == 0` rule.
4. Claude Code adapter uses verified headless flags on 2.1.341, NDJSON parsing, `--resume` across engine switches.
5. MCP server = kotlin-sdk-server 0.14.0 (see §6 pin rationale) + Ktor CIO, `mcpStreamableHttp` (not deprecated SSE), Bearer token per boot.
6. UI stack = material3 1.5.0 + BOM 2026.11.01 + Kotlin 2.2 + compileSdk 37.1 + markdown-renderer-m3 0.46.0.
7. phonedriver protocol adopted **clean-room** (format/settle/diff semantics only); AGPL code never vendored.
