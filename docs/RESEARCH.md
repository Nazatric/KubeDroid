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

#### Round 4 — Phase 0 live research (2026-12-10): UI craft + auth flows

Read directly from the extracted reference trees in `/tmp/refs/` and live
docs/searches today. Split into (A) UI craft for Phase B and (B) auth/thinking
metadata for Phase C.

##### A. UI craft — exact numbers from the reference apps

**`mistqkw/cl0udly-mobile` (`app/src/main/java/app/ocmobile/ui/`)**

| Area | Exact pattern (file) |
|---|---|
| Screen frame | Full-bleed `Box(fillMaxSize).imePadding()`; `TopBar` at `TopCenter` and composer at `BottomCenter` each report `onSizeChanged` → `topPad`/`bottomPad`; transcript `LazyColumn` fills the screen and the content column pads `top = topPad`, `horizontal = 20.dp, vertical = 16.dp`, `Arrangement.spacedBy(28.dp)` (ChatScreen.kt:280–296). Chrome floats over the list; no double padding. |
| User bubble | Right-aligned `Column(fillMaxWidth, horizontalAlignment=End, padding h=16)`; bubble `widthIn(max = 85% screen)` (`widthIn85()`), shapes: `22dp` round bubble (default), `18dp` card w/ `1dp` border, `10dp` line w/ border only; bubble padding `h=18, v=12`, text `15sp/22sp` line-height (Messages.kt:110–176). |
| Assistant reply | Default frame = **no box**: `fillMaxWidth + horizontal 20.dp`, children `spacedBy(10.dp)`; optional `bubble`/`card` looks. Footnote "OpenCode can make mistakes…" `13sp` `textDim` (Messages.kt:202–253). |
| Tool timeline | `ToolCard`: single `Row(fillMaxWidth, clickable, padding h=14 v=12)` = collapsed one-liner; expanded body `Column(padding start/end/bottom 14, spacedBy 10)`; icon 20dp + title `15sp` + `+N/-M` counts. `ReasoningBlock`: `Row clip(round 10dp) clickable padding(vertical = 4.dp)`. |
| Composer card | Card = `clip(round 18dp)` (cloud) / `28–34dp` other looks, `padding(h 12–16, v 8)`; field `Box heightIn(min 40, max 160)` (cloud) or `min 26, max 200`; control strip `Row(padding 8)` with chips `padding(h 16)`; send `40dp` circle (cloud) / `44dp` (compact), icon `ArrowUp 20dp`, morphs to `Stop` while busy. Comment at Composer.kt:743: *"One line, 62dp: +, text, mic, send, 11dp in from every edge."* — i.e. the collapsed composer is exactly one 62dp row. |
| Chips row inside card | Model chip `weight(1, fill=false)` + `padding(h 16)` so a long model name truncates but never squeezes mic/send (Composer.kt:354–379). |
| Effort sheet | `EffortMenu`: heading `14sp textDim padding(h 24, v 10)`; each `LevelRow padding(h 24, v 12)` = strength bars + title `18sp Medium` + one-line sub `14sp`; levels ordered `Auto → … → max` from `Levels.ordered(model)` — **levels are per-model metadata, not a fixed list** (EffortMenu.kt:34–80). |
| Working indicator | `ThinkingIndicator`: 22dp per-work glyph + 10dp spacer + `AnimatedContent` label (220ms slide+fade) — smooth, no blink (Thinking.kt:37–55). |
| Empty state wordmark | `PixelWordmark`: 4×8 pixel-grid glyphs per letter, `open` dimmer / `code` brighter, easter-egg taps (Wordmark.kt). |

**`Eslamasabry/opencode-mobile-next` (`native/`)**

| Area | Exact pattern |
|---|---|
| Spacing scale | `Space.S1..S6 = 4/8/12/16/20/24 dp` (FlutterKit.kt:51–56) — screens use ONLY these steps. |
| Empty state | `ChatStartArea`: `fillMaxSize + kitScreenChromePadding()`, column `padding(vertical = S4)`, `spacedBy(S3)`; name/facts/tip each `padding(horizontal = S4)`; starter chips `Row(spacedBy(S2))` of `KitChip`. |
| Composer slab | KitComposerBox (Glass style): one slab — *under the words one row holds plus, approval mode, model, Stop while a reply runs, and mic or Send; nothing rides above the box, so the transcript scrolls sharp up to the glass* (KitComposerBox.kt doc). Short field shares ONE row with controls; **growing text keeps its field slot and moves the controls below** — never clipped. |
| Field row | `KitComposerFieldRow`: `Row(heightIn(min = minTarget), Alignment.Bottom)`, field `weight(1)` + tail slot — control keeps its 48dp target, text takes the rest (no overlap at any font size). |
| Model sheet | `KitModelSheet`: sections for favorites/recent/current; **thinking levels = `KitSectionLabel` + `KitChipWrap` of `KitChip(kind=Action, selected)`** with labels `None/Low/Medium/High/Extra High/Max` (modelEffort* strings); loading shows `KitNotice` over kept list, retry is a user tap (ModelSheet.kt:78–110). |
| Header | `ChatHeaderBar`: facts sheet = `KitRowGroup` rows (`server / project / model / agent / context / tokens / cost`), trailing `Value(text, chevron=false)` — read-only facts, no truncation. |

→ **Adoption rules for Phase B:** feed gets `weight(1f)`, composer wraps its own
height above `imePadding()+navigationBarsPadding()`; one 56dp header row below
`statusBarsPadding()`; chips inside the composer are content-sized with
`weight(1, fill=false)` on the longest one; tool calls render as single-line
collapsible rows (`▸ bash · ls -la · 0.4s`); effort/thinking levels come from
per-model metadata and the pill hides when the model has none; settings pages
pad with `S`-steps (12/16/20/24).

##### B. Account OAuth vs API-key auth flows (verified live, 2026-12-10)

| Provider | Account/subscription login | API-key path | Credential location | Notes for KubeDroid |
|---|---|---|---|---|
| **OpenCode (v1/v2)** | `opencode auth login` → provider list → browser/`/connect` (e.g. DigitalOcean OAuth opens browser, redirects back) | same command, paste key (`opencode auth login <provider>` in v2) | **v1:** `~/.local/share/opencode/auth.json`; **v2:** own DB `~/.local/share/opencode/opencode.db` (path from `opencode debug paths db`), reads `auth.json` once to migrate | `opencode auth list` lists saved creds. **Free no-login catalog is live**: 8 models (GLM-5.3-Flash Free, DeepSeek V4.1 Flash Free, Big Pickle, MiMo-V2.6-Flash Free, Nemotron 3.5 Lightning Free, Nemotron 3.5 Super VL Free, Flint 40B Free, +1), fetched keyless from `https://opencode.ai/inference/v1/models` filtering `cost.text.input.price == 0`; `OPENCODE_DISABLE_FREE_MODELS=1` hides them. |
| **Claude Code** | `claude auth login` / `/login` → claude.ai OAuth (Pro/Max/Ultra/Team/Enterprise), browser flow; headless prints a code to paste back into the terminal (normal in containers/SSH). `claude auth status [--text]` → JSON `authMethod ∈ {none, claude.ai, oauth_token, api_key, api_key_helper, third_party}`, exit 0 when signed in. Auto-refreshing login; `claude setup-token` mints a 1-year token → `CLAUDE_CODE_OAUTH_TOKEN` for CI. | `ANTHROPIC_API_KEY` (Console key; interactive approve-once, always used in `-p`), `ANTHROPIC_AUTH_TOKEN` (gateway bearer), `apiKeyHelper` script | `~/.claude/` (+ `ANTHROPIC_CONFIG_DIR` for `ant` profiles) | **Precedence:** `ANTHROPIC_AUTH_TOKEN` > `ANTHROPIC_API_KEY` > `apiKeyHelper` > `CLAUDE_CODE_OAUTH_TOKEN` > subscription `/login`. An approved env key silently wins over the subscription — unset it to fall back. `/status` marks the credential in use and warns `Login expires in 3 days`. |
| **Google / Gemini (`agy` Antigravity CLI)** | First launch: Google OAuth (personal) or Google Cloud project (Gemini Enterprise/ADC) → browser opens, **paste the authorization code back** into the terminal; over SSH it prints an auth URL to open elsewhere. v1.5.28+ (2026-12-10): `agy login`, `agy login --status` (exit 0/1), `agy login --no-browser` (prints URL, takes pasted code), `agy logout`. Credentials in OS keyring. | Gemini API key: **requires** `"modelProvider": "gemini"` in `~/.gemini/antigravity-cli/settings.json` **plus** `GEMINI_API_KEY` env (key alone has no effect). ADC: `AGY_ADC_AUTH=true`. | system keyring (no keyring in container → falls back to file/prompt) | Headless is **supported and ToS-clean**: `agy -p "prompt" --output-format json` (or stdin without `-p`, NDJSON via `--input-format stream-json`), sessions reused with `-c/--conversation <id>` to conserve quota; ACP server `agy acp` (JSON-RPC stdio) + `agy acp --login` (terminal paste-code). **ToS clause 6 permits the unmodified harness through supported interfaces (headless, ACP) but forbids extracting/forwarding its OAuth tokens into other software** — so we drive `agy` as a subprocess only, never touch its keyring tokens. No token-scraping. |
| **OpenAI Codex CLI** | `codex login` → browser OAuth (ChatGPT Plus/Pro/Go/Business…), callback on `localhost:1455`; headless: `codex login --device-auth` (enable device-code in ChatGPT security settings first) prints a one-time code → open link, enter code. `codex login status` reports the active method. | `printenv OPENAI_API_KEY \| codex login --with-api-key` (stdin, never argv); `CODEX_API_KEY` honored only by `codex exec` | `~/.codex/auth.json` (plaintext) or OS credential store; auto-refreshing | `forced_login_method` in `config.toml` can pin chatgpt/api. Exporting `OPENAI_API_KEY` alone does NOT override a stored ChatGPT login. |
| **GitHub Copilot CLI** | `copilot login` / `/login`: **web flow** (loopback callback) on desktop; **device code flow** (8-char code at `https://github.com/login/device`) auto-selected on SSH/Codespaces/CI; force with `--web-flow` / `--device-code`. Displays code + copy/open-browser prompt. | `COPILOT_GITHUB_TOKEN` > `GH_TOKEN` > `GITHUB_TOKEN` env; fine-grained PAT (`github_pat_…` with *Copilot Requests* permission) or GitHub App token (`ghu_`) — **classic `ghp_` NOT supported** | OS keychain (service `copilot-cli`); headless without daemon writes `~/.copilot/config.json` | Resolution order: env tokens → stored OAuth → `gh auth token` fallback. Multi-account: `/user list`, `/user switch`. Env var silently overrides the stored login. |

**Per-model thinking/reasoning metadata (source of truth: models.dev):**

- OpenCode model config: `capabilities.reasoning = { supported: bool, effort: [none|low|medium|high|xhigh|max], toggle: bool (adds a "none" variant), budget: {min,max} thinking tokens (ignored when effort set) }`; explicit `variants[]` (`settings.reasoningEffort`, optional `headers`/`body`) layer on top. Variants are selected as `model#variant` per run/session. A model with neither variants nor capabilities gets the generic `low/medium/high` ladder (openai-compatible only).
- models.dev v2 `reasoning_options`: `[{type:'effort', values:[…]}]` or `[{type:'toggle'}]`; binary instant/thinking sets map to toggle; mandatory-reasoning models map to `['high']`.
- Claude side: thinking = Anthropic `thinking.budget_tokens` (a budget, not an effort ladder) — `off` ⇔ budget 0/omitted.
- Gemini side: `thinkingBudget` integer (0 = off, -1 = dynamic).
- **Rule for Phase C:** the Thinking pill must be built from the selected model's metadata (`effort` list, else `budget`-style, else hide the pill entirely) — never a hardcoded ladder.


---

### Round 5 — Phase A/B/C implementation research (2026-12-10)

| Area | Finding (source) | Action |
|---|---|---|
| shroot bind mounts | `shroot exec` supports `--bind HOST GUEST`, `--bind-ro`, `--bind-create HOST GUEST` (and variants) — `attachment_option.h` + `launch_usage.h` in `mekhontsev/shroot@main`, read this session; the CLI parses them as option pairs before `--` (`src/cli.c` `cli_launch`) | Phase C2 uses `--bind-create` for the single user-picked folder (creates the guest path); PRoot uses `-b host:guest`. `assertNoHostStorage` gained an explicit allow-list for exactly that path — every other host path still throws `SandboxJailViolation` (unit tested). |
| OpenCode free catalog | `GET https://opencode.ai/inference/v1/models` — no login; free = `cost.text.input.price == 0`; entries carry `limit.context`, `capabilities.reasoning.{supported,effort}` / `reasoning_options[].values` | `FreeModelCatalog` fetches+filters live at every model refresh (Round-4 table); Thinking pill cycles only declared levels. |
| Engine account logins | `claude auth login` headless prints URL/code then polls; `claude auth status` exit 0 = logged in; `opencode auth login` equivalent. Codex (`codex login --device-auth`), Antigravity (`agy login --no-browser`), Copilot (device code) CLIs are **not installed in this sandbox build** | Login framework streams `URL=`/`CODE=`/`LOGIN_OK` from a host script (6-min status poll); `loginScript()` returns null for un-shipped CLIs — API-key path shown instead of a dead button. |
| Quota fallback | 429/quota/rate-limit text arrives in `AgentEvent.Failed(code, detail)` | `isQuotaFailure` regex → inline "Switch & Continue" bar; `FallbackStore` auto-order switches model + `retry()` on the SAME engine session (full history). |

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

---

## Round 6 — Phase 0 live research for the second device report (`a17e621`, 2026-12-12)

Fetched live from GitHub (api.github.com / gh api) during the P0 fix arc.

### R6.1 `Eslamasabry/opencode-mobile-next` (MIT, `native/` Kotlin/Compose)

- **Server ownership — one start path.** `engine/runtime/server/PhoneServerStarter.kt`
  is the ONLY way the builtin `opencode serve` starts (app-open, manual,
  recovery, post-update all route through it): write the password file
  (`umask 077`, `server.password.tmp` → `mv` to `/root/.oc-builtin/server.password`,
  60 s), launch, then poll-probe loopback with the password every 2 s up to
  90 s — `ProbeAnswer{Answered,NeedsPassword,NoAnswer}`; a pid is never
  evidence. Starts carry `expectedGeneration` tokens so a Stop between steps
  cancels the start as `StartProblem.Interrupted` instead of racing it.
  **Takeaway for us:** one boot path + password-probe + generation/lock
  discipline = exactly what our `bootMutex`/`pickPort` work needs; failures
  map to a typed `StartProblem` + step, never a swallowed `runCatching`.
- **Sign-in output parsing — strict, honest.** `engine/agents/signin/SignInOutputReader.kt`
  reads terminal rows for a page + device code: the code comes from the
  URL's `user_code` query param when valid, otherwise from a `CODE` regex
  that only counts when it sits on a line that *mentions* code (or the two
  lines after); terminal CSI/OSC sequences are stripped first; `toString()`
  redacts both values. **This is the fix pattern for our `Code: Paste` bug**
  — a bare English word can never be a code.
- **Sign-in honesty.** `AgentSignIn` runs the CLI login as an allow-listed
  terminal command (`SignInCommandPolicy`), shows only "Open sign-in page" /
  "Copy code", and when the terminal ends it **re-probes auth** — signed-in
  is a verified projection, never an optimistic flag. `SignInWords` keeps
  copy in one place.
- **Port/process discovery.** `engine/runtime/procs/ListeningPorts.kt`:
  Android 10+ hides `/proc/net/tcp` (SELinux), so a port is proven by
  *connecting* to it; command lines are parsed for `--port=`, `-p`,
  `PORT=`, `host:port`; `COMMON_DEV_PORTS` are always probed.
- **Module map to crib from (Phase 2):** `engine/usage/UsageCalendar.kt`
  (token/cost calendar), `engine/git/` (`GitHubDeviceFlow`, `GitParsers`,
  `GitPage`, `GitShell` — diff/status), `engine/files/` (`ProjectFiles`,
  `FilePreview`, `TranscriptFile`), `core/domain/` (`AgentHandoffGateway`,
  `SessionTransferGateway` = "Continue with…" handoff,
  `ProviderUsageGateway`), `engine/runtime/ownership/BuiltinServerOwner.kt`
  + `switching/InAppServerForgetting.kt` (server lifecycle/teardown).

### R6.2 `ccch1mneyyy/dsh-Go` (AGPL-3.0 — clean-room UX study ONLY, no code copied)

- README feature set confirms the UX targets: "Chime in, interrupt, stay
  tidy" — a queued message during a reply, the folded process after it
  (mid-reply steering + 1-line collapsed tool steps); share cards + chats
  as replayable links; export/conversation logs; appearance theming.
  **Takeaway:** steering = queue input while streaming and splice it as the
  next turn; tool steps fold to `▸ tool · summary · duration` rows.

### R6.3 Official brand SVGs — `lobehub/lobe-icons` (MIT)

Exact paths verified live (`packages/static-svg/icons/`):
`opencode.svg`, `opencode-text.svg`, `claude.svg`, `claude-color.svg`,
`claudecode.svg`, `anthropic.svg`, `gemini.svg`, `gemini-color.svg`,
`deepseek.svg`, `deepseek-color.svg`, `openai.svg`, `openrouter.svg`,
`openrouter-color.svg`, `github.svg`, `antigravity.svg`, `antigravity-color.svg`
(plus `-text` wordmark variants for every one). These become Android
VectorDrawables via `scripts/svg2vd.py` — no hand-drawn placeholders.
`anomalyco/opencode` also ships `.github/assets/logo-ornate-{dark,light}.svg`
and `packages/app/public/favicon.svg` (the authentic geometric mark).

### R6.4 OpenCode serve / free models / provider env (device facts + code)

- **Port collision is real (device `video_1 02:34`):** our adapter hardcodes
  `OpenCodeProtocol.DEFAULT_PORT = 4096`; a leftover `opencode serve`
  (guest-session children outlive the app process) holds it → spawn dies
  with `Is port 4096 in use?` while `probePrefix()` happily talks to the
  STALE server — which then answers `POST /session HTTP 405`. Self-test
  already uses a per-run port `4200 + ($$ % 700)` but only `kill`+`wait`
  (no KILL fallback, unbounded wait) — interrupted bootstraps leak it.
  **Fix contract:** kill tracked/stale serves first (`pkill -f
  'opencode[ ]serve'` — bracketed so the wrapper never matches itself),
  bind-probe 4096 else `ServerSocket(0)` (unbound ctor + ONE bind — the
  exact bug `KubedroidMcpHost.pickPort` had), pass `--hostname 127.0.0.1
  --port <chosen>` (already in `SandboxCommand.opencodeServe`), and talk
  ONLY to `http://127.0.0.1:<chosen>`; self-test gets TERM → bounded reap →
  `kill -9` → `wait`.
- **Engine routing (device `video_1 01:57`):** `onModelPicked` commits the
  model BEFORE the async `switchEngine`; `ensureAdapter` returns `null`
  **silently** for `paths == null` / `engine == null`, and a failed
  OpenCode boot (port bug) also lands in `?: return@launch` — model pill
  flips, engine stays Claude, prompt routes to `claude` → `Not logged in`.
  **Fix contract:** `ModelRef.engine: EngineId` non-null + `authSource`
  (`FREE|ACCOUNT|API_KEY`); pick = switch-then-commit with banner on any
  failure (never silent); `ChatController.send` refuses an engine/model
  mismatch (`engine_mismatch`) instead of dispatching to the wrong engine.
- **API keys (device `video_2 00:00`):** `vault.set` + `providerEnv` only
  run INSIDE `OpenCodeAdapter.boot()` — a key saved while serve is running
  never reaches the process, and nothing restarts serve or refreshes the
  list. Env names (verified in `ProviderConfigSync`): `GEMINI_API_KEY` +
  `GOOGLE_GENERATIVE_AI_API_KEY` (both for Google), `DEEPSEEK_API_KEY`,
  `OPENAI_API_KEY`, `OPENROUTER_API_KEY`, `ANTHROPIC_API_KEY`,
  `GITHUB_TOKEN`+`GITHUB_API_KEY`. Provider ids for `modelBody.providerID`:
  `google`, `deepseek`, `openai`, `openrouter`, `anthropic`.
  **Fix contract:** key save/remove emits an event → Workspace restarts the
  OpenCode serve (shutdown → boot → attach) + refreshes models; configured
  providers get a curated fallback group (`Gemini (API)` etc.) when live
  endpoints are down; `authSource = API_KEY`.
- **Login honesty (device `video_1 00:22`):** `opencode auth list` exits 0
  with ZERO accounts → our script echoed `LOGIN_OK` in 3 s (fake
  Connected); `grep -i 'code[ :]'` matched claude's own copy line
  "Paste code here if prompted" → `Code: Paste`. **Fix contract:**
  Connected only after `jq -e 'keys|length>0'` on
  `~/.local/share/opencode/auth.json` / `~/.claude/.credentials.json`;
  strict device-code validation (`[A-Z0-9]{4,}(-[A-Z0-9]{4,})+` or bare
  ≥6 with a digit — `Paste` fails both); code also read from the URL's
  `code`/`user_code` query (SignInOutputReader pattern); login scripts run
  the CLI with a FIFO on stdin so the card's **Paste authorization code +
  Submit** writes `CODE\n` to the live child; GitHub device flow persists
  `TOKEN=<access_token>` → vault (`GITHUB_API_KEY` → `GITHUB_TOKEN` env);
  **Sign Out** deletes the credential file + vault key + profile.
- **Start Desktop (device `video_2 01:07`):** `LivePreviewSheet` discards
  `runCatching { ensureDesktop() }` — no indicator, no error, and
  `SandboxRuntime.ensureDesktop`/`ensureRuntimeSession` have FOUR silent
  `return`s (not initialized / engine null / pipeline running / rootfs not
  done). `SandboxSupervisor.startDesktop` already does the real work
  (Xvfb :1 → wait `test -S /tmp/.X11-unix/X1` → openbox, precise
  IOExceptions). **Fix contract:** `ensureDesktop(): Result<Unit>` with a
  message per guard; sheet shows `CircularWavyProgressIndicator` while
  starting and the exact failure text in the frame area on error.

### R6.5 Decisions recorded (Round 6)

1. Single serve-boot path in `OpenCodeAdapter` (kill stale → pick port →
   spawn → password-probe prefix), port preference 4096 with OS fallback;
   never talk to a server we did not spawn.
2. Model pick is switch-then-commit; `ModelRef.engine` non-null +
   `authSource`; dispatch refuses mismatches.
3. Key events (`ProviderKeyEvents`) restart serve + refresh the picker;
   curated API fallback groups labeled `<Name> (API)`.
4. Login truth = credential-file verification; strict code grammar; FIFO
   stdin paste-back; token lines persisted to the vault; Sign Out removes
   everything.
5. Desktop start returns `Result` and the sheet renders progress + errors.
6. Phase 2 ports (each its own commit): sidebar multi-session (Room),
   brand logos via `svg2vd.py`, engine-authentic empty state, Raw shell →
   terminal sheet, steering + folded tool rows, usage ring + Usage page,
   file browser/MD editor/git diff, APK import trio.

## Round 7 — Phase 1.5 on-device bug root causes (build `711aba4`, 2026-12-12)

All six bugs from the Android 16 POCO X7 Pro recordings were root-caused
from source before any edit (ZERO GUESSING), then fixed with tests.

### R7.1 ktor 3.5.2 bind-crash mechanism (Bug #4, `BindException` on `DefaultDispatcher-worker-4`)

- ktor tag `01c469a85f913aeb5aff36e5c4445ed04b896e84` sources studied in
  `/tmp` (`EmbeddedServer.kt`, `EmbeddedServerJvm.kt`, `CIOApplicationEngine.kt`,
  `HttpServer.kt`, `ApplicationEngine.kt`).
- CIO `startSuspend` = `runBlockingBridge { serverJob.start(); startupJob.await() }`
  → the bind failure DOES throw synchronously from `engine.start()` — but the
  startup coroutine's `catch` does `startupJob.completeExceptionally(cause);
  throw cause`, and its scope is `CoroutineScope(application.coroutineContext + engineDispatcher)`
  where `application.coroutineContext` derives from `GlobalScope`
  (SupervisorJob, **no CoroutineExceptionHandler**) → the SAME exception is
  rethrown async on a default worker → process kill, even when the caller
  caught the sync one. `HttpServer.serverSocket` is a `Deferred` that
  "could be completed with error if it failed to bind".
- **Fix:** build every engine via `scope.embeddedServer(...)` with
  `SupervisorJob + CoroutineExceptionHandler`; bind 8787 first (NO
  `pickPort` close-then-rebind — that window was the TOCTOU), on failure
  `stop()` that engine and retry `port = 0` (atomic OS assignment); publish
  the real port from the suspend `ApplicationEngine.resolvedConnectors()`
  (ktor 3.5.2 API: "Available after a server is started", resolves port 0).

### R7.2 OpenCode v2.5.1 SPA prefix trick (Bug #1, `POST /session 405`)

- The Web-UI SPA answers `200 OK text/html` to ANY unknown unprefixed GET —
  `pickPrefix`'s `status in 200..299` check cached `prefix = ""`, so
  `POST /session` hit the GET-only SPA router → 405.
- **Fix:** `/api` probed FIRST; a candidate counts only with `2xx` AND JSON
  (`Content-Type` must not contradict + body starts with `{`/`[`); `204`
  counts as answered; HTML-on-both → null (retry, then honest boot error).
  `HttpResult` gained `contentType` (captured from `HttpURLConnection`).
  New `OpenCodePrefixRoutingTest` drives boot → newSession → send → abort →
  listModels against a fake that serves SPA-HTML on the unprefixed health
  probe and asserts EVERY endpoint rides `/api/…`.

### R7.3 Gemini `Not set` — two stacked root causes (Bug #3)

1. `SettingsScreen` saves profiles with `provider = option.key` (the VAULT
   key, e.g. `gemini_api_key`), but `AuthProfileStore.canonicalKey` was an
   exact `when` over provider ids → fell to `CUSTOM_OPENAI_API_KEY`;
   `GEMINI_API_KEY` never written. (Same bug hit `github` → now mapped.)
2. `AuthProfileStore` never emitted `ProviderKeyEvents.keysChanged`, so the
   P1.3 restart never ran on profile saves — serve kept its old env, picker
   got no Gemini models; the row badge map was computed ONCE per composition.
- **Fix:** `canonicalKey` normalizes `*_api_key` + `google` alias +
  `github`; `activate`/`saveAccount`/`remove` emit `keysChanged`; Settings
  recomputes `configured` on the event flow; `ProviderConfigRules` extracted
  as the single badge truth (JVM-testable); free-mode `visibleModels()`
  keeps `authSource == API_KEY` models (free mode hides ACCOUNT-only).
- Gate test: `GeminiProfilePropagationTest` (profile → canonical slot →
  badge rules → `Gemini (API)` in `mergeModelLists` → `keysChanged`).

### R7.4 Engine-mismatch loop (Bug #2)

- `attachEngine` set `currentEngineId` BEFORE `newSession`/`chat.attach` —
  a failure left a stale id, and `onModelPicked`'s `target == currentEngineId`
  fast path then skipped attach forever; `send()` stacked `engine_mismatch`
  cards (Failed handler appended without dedupe).
- **Fix:** attach-then-commit ordering; fast path requires
  `chat.attachedEngineId == target`; `ChatController.onEngineMismatch`
  handler (wired in the VM with `resumeAfterSwitch`) switches engines and
  auto-records the turn for `chat.retry()` — zero cards; Failed handler
  replaces a trailing same-code `ErrorCard` instead of appending.

### R7.5 Login dead taps + missing CLI (Bug #5)

- `startProviderLogin` silently returned while `loginJob?.isActive`
  (up to 6 min), and `engine == null` wrote only `actionError`, which
  Settings never renders → invisible dead tap. Null `loginScript` was a
  silent no-op at the call site.
- agy is genuinely not shipped (RESEARCH §5); official installer discovered
  via GitHub: `curl -fsSL https://antigravity.google/cli/install.sh | bash`
  (the antigravity.google/cli page; npm `antigravity-cli` is a placeholder
  — NOT used). Codex install = the existing npm `@openai/codex@0.177.3`.
- **Fix:** cancel-and-replace + `loginGeneration` guards (a superseded job
  can no longer overwrite the panel); pre-flight failures land ON the
  `LoginFlowPanel`; `cliInstallScript()` streams `DETAIL=` progress, then
  hands off to `loginScript` OAuth; panel shows an **Install CLI** pill
  when the failure detail says the CLI is missing; account rows are now
  two-line (title/subtitle own line) + end-aligned 48dp action pills —
  the `P0ProvidersSectionGuardTest` source contract (both pills in
  `AccountLoginRow`) still holds.

### R7.6 Start Desktop "zero change" tap (Bug #6)

- `SandboxSupervisor.startDesktop` already waits on the REAL
  `test -S /tmp/.X11-unix/X1` socket and `ensureDesktop()` returned
  `Result` (Phase 1) — the remaining defect was UX truth: success rendered
  identically to idle.
- **Fix:** explicit `desktopStatus` line — `Starting…` →
  `Desktop ready · /tmp/.X11-unix/X1 verified` (after `desktopAlive()`
  confirms both processes), or the exact error text; the frame poll loop
  fetches within its next 800 ms tick once the desktop is up.

---

## Round 8 — Phase 1.6: four on-device bugs from `video_1.mp4` (build `81ed0d0`)

### R8.1 P0 silent no-reply after "hi" — v2.5.1 wire envelope (01:17–01:35)

- **Root cause (NO GUESSING — openapi.json@v2.5.1 fetched via gh
  `git/blobs/ac9bd7d8…`, 1,095,744 B):** `GET /api/event` frames are
  `event:` + `data:` where data is a **V2Event**
  `{id, created, type, location, data}` — the payload lives under
  `data`, NOT `properties`. `OpenCodeEventMapper` only understood the
  legacy `{type, properties}` shape, so `root["delta"]` was null for
  every `session.text.delta` → **zero TextDelta events → the assistant
  message stayed EMPTY** (looks exactly like "no reply"), and no error
  ever fired. Second defect: `send()` connected SSE **after** the prompt
  POST — the openapi contract states "events during disconnection are
  missed".
- **Event catalog (v2.5.1):** `server.connected` (first frame),
  `session.text.started/delta/ended`, `session.reasoning.*`,
  `session.tool.called` (data: id/input/executed — **no name**; the name
  only ships in `session.message.content.updated` →
  `content[].name`), `tool.input.delta`, `tool.progress`,
  `tool.success` (content: Tool.Content[]), `tool.failed`
  (error.message), `session.message.content.updated`,
  `session.execution.started/succeeded/failed/interrupted`,
  `session.step.*`, `session.idle`.
- **Fix:** mapper reads `data ?: properties ?: root`; explicit branches
  for every catalog event; `session.execution.failed`/`step.failed` →
  one visible `AgentEvent.Failed` + `turnFailed` suppresses the trailing
  `session.idle` (a failed turn can never render as silent success);
  failed TOOLS are non-fatal (ToolCall ERROR + ToolResult). `send()`
  rebuilt on `channelFlow`: launch SSE FIRST, await the first frame
  (documented `server.connected`) with a 1.5 s grace, THEN POST the
  strict `{"text": ...}` prompt; terminal event (idle/failed) closes the
  flow — never an open-socket hang; a stream that dies emits
  `sse_closed` AFTER `Started` (ordering-safe via `prompted`).
- **Proof (mandatory):** `OpenCodeV2WireTest` (feature/workspace) —
  real adapter + V2Event frames → `ChatController` shows
  `Hello from opencode!` exactly once (`.ended` snapshot reconciled),
  prompt body is `{"text":"hi"}`; second case: `execution.failed` →
  visible ErrorCard with the exact server text, `session.idle` after it
  adds nothing. Plus 7 new v2-shape cases in `OpenCodeEventMapperTest`
  (17 total).

### R8.2 Cold-boot probe died at 20 tries (00:00–01:15)

- **Root cause:** `probePrefix` ran `repeat(BOOT_RETRIES=20)` ×
  `Thread.sleep(500)` ≈ 10 s worst case while `opencode serve` needs
  10–15 s on the POCO X7 Pro → `health probe failed after 20 tries` and
  `This engine reported no models` (child-exit fail-fast already
  existed).
- **Fix:** wall-clock budget `BOOT_BUDGET_MS = 45_000` with backoff
  `300 + attempt*25` capped at `500` ms (in the mandated 300–500 ms
  band), fail-fast unchanged; `boot()` publishes
  `_bootNote: StateFlow<String?>` ("Starting OpenCode…") →
  `AgentEngine.bootNoteFlow()` (default `flowOf(null)`) →
  `WorkspaceViewModel` collector → `WorkspaceUiState.bootNote` → calm
  pill under the header row (`WorkspaceTopBar.BootPill`) — never a red
  banner for an expected warm-up. `listModels` already merges
  `/provider` + `/config/providers` + `/model` per-path with
  `runCatching` continue (partial answers always populate) — no change
  needed.

### R8.3 Live Preview "not running" + "ready" simultaneously (00:05)

- **Root cause:** two independent sources of truth — the frame-area hint
  keyed off `frame == null` (always "Linux desktop is not running" on
  the LINUX surface) while the status line keyed off the socket probe
  ("Desktop ready · /tmp/.X11-unix/X1 verified"); `DesktopCapture`
  returned a silent `null` on any failure (no scrot stderr).
- **Fix:** ONE decision function `DesktopUiLogic.linuxHint(alive,
  frameError)` → `NOT_RUNNING` only when the socket is unverified;
  `WAITING` when verified with no frame yet; `FRAME_ERROR` renders the
  EXACT capture error. `DesktopCapture.captureDetailed` returns
  `CaptureOutcome(png, error)` (socket-missing / merged scrot stderr /
  guest-file read / decode), `capturePng` delegates. Proof:
  `DesktopUiLogicTest` (4 cases — "never not-running when verified").

### R8.4 Dead Sign in / API key taps (00:10–00:15)

- **Audit result:** the P1.5 wiring is statically correct
  (`SettingsScreen` collects `login`, panel gated per-provider,
  `startProviderLogin` sets state synchronously) — the defect class is
  STRUCTURAL: cramped in-row dual buttons with ambiguous feedback.
- **Fix (mandate):** rows are now ONE whole-row tap target (≥64 dp,
  ripple, chevron, Connected badge) navigating to a dedicated
  `SettingsRoute.PROVIDER_AUTH` page per provider
  (`ProviderAuthContent`): status card, full-width ≥48 dp **Sign in**
  and **API key** buttons, the live `LoginFlowPanel` for that provider
  only, CLI-install pill on failure. `P0ProvidersSectionGuardTest`
  updated to the new contract (row navigates; page carries both
  ≥48 dp controls; GitHub pair still mapped to `GITHUB_API_KEY`).

---

## Round 9 — STAGE 0: Terminal pivot deep research (2026-12-13, live upstream inspection)

All facts below were pulled **today** from the live repos/docs via `api.github.com` (sources cached under `.scratch/research/`, uncommitted). Pivot: delete the custom HTTP/SSE chat wrapper; run the REAL OpenCode PC TUI (plus Claude Code, Codex, Ubuntu bash) in a native JNI PTY with mobile touch editing.

### 9.1 `scarif-labs/horus` (MIT) — native PTY + session service

| Fact | Value |
|---|---|
| License | **MIT** (`LICENSE` spdx `MIT`), desc: *"Run Claude Code, Codex, and OpenCode on Android in a real Alpine Linux workspace. No root or Termux required."* |
| App shell | React Native (Kotlin `*Manager.kt` = RN view managers) — our app is native Compose, so only the Kotlin/C terminal layer is reusable, not the RN glue |
| PTY C helper | `android/app/src/main/cpp/terminal_pty.c` (15,894 B) — JNI exports: `createSubprocess(argv, cwd, env, rows, cols) → {pid, master_fd}` (errno-encoded: failure = `-(errno)`), `setWindowSize` (TIOCSWINSZ), `waitFor` (blocking waitpid, decoded status), `closeFd`, `readMaster` (poll-driven: `0`=timeout, `>0`=bytes, `-1`=EOF), `writeMaster` (poll: `0`=not-ready) |
| PTY mechanics | child: `setsid()` → open slave → `ioctl(TIOCSCTTY, 0)` → `ioctl(TIOCSWINSZ)` → exec ⇒ **`isatty(0)==1`, ISIG/VINTR (Ctrl+C), TIOCSPGRP job control, SIGWINCH all behave like a real terminal**; master set `O_NONBLOCK`; parent `poll()` deadline-driven (100 ms reads, `PTY_LINGER_GAP_MS` on drain) |
| JNI wrapper | `TerminalPtyJni.kt`: `System.loadLibrary("horus_pty")`; `PtyBackend` interface + `JniPtyBackend` — supervisor unit-tested against a fake backend (pattern we copy: our engine takes a `PtyBackend` interface so JVM tests never load the .so) |
| VT engine | `NativeTerminalEngine.kt` (63 KB): DEC modes handled **47/1047/1049** with xterm-exact cursor save/restore semantics (1049 = DECSC on enter, DECRC on exit), **1006** SGR mouse flag, **2004** bracketed paste, **2026** synchronized output (held frames while sync open; parses `2026:1`/`2026;1`-style mode reports), truecolor both `38;2;r;g;b` and colon form, separate normal/alternate `Screen` buffers with `resized()` reflow |
| Service | `TerminalSessionService.kt` (73 KB): foreground service, `PowerManager.PARTIAL_WAKE_LOCK` tag `"Horus:terminal-sessions"` acquired while sessions live, notification channel + `startForeground`, per-session notifications refreshed on state change, worker-queue pattern (`enqueueWorker`) |
| Our manifest | `app/src/main/AndroidManifest.xml` **already declares** `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` (lines 16–17) — Stage 2 service can use `foregroundServiceType="specialUse"` directly |

### 9.2 Terminal emulator engine choice (a/b/c compared)

| Candidate | License | VT/TUI fidelity | Fit for KubeDroid |
|---|---|---|---|
| **(a) Horus** `terminal_pty.c` + `NativeTerminalEngine`/`TerminalCanvasView` | MIT | 1049/1006/2004/2026/truecolor ✓ — but engine is welded to React Native view managers (`TerminalCanvasViewManager`), no published artifact, rendering layer would need a full rewrite anyway | **PTY layer: YES (adapted, credited).** Rendering: no |
| **(b) Termux** `terminal-emulator` + `terminal-view` | lives inside `termux/termux-app`, license `NOASSERTION` (GPL-3.0 family) | battle-tested for shells; Android `View`-based (not Compose); weak TUI mouse support (no SGR 1006 focus on TUIs) | **Rejected**: GPL contamination risk + View paradigm + lowest TUI fidelity |
| **(c) `JohNan/kmp-terminal-emulator`** | **Apache-2.0** | see matrix below | **CHOSEN — VT engine** |

**(c) feature matrix (verified in repo README + `terminal-core` sources):**

- `terminal-core` (pure Kotlin, **zero UI deps**, JVM-testable): `AnsiParser.kt` (94 KB) parses **OSC 8 hyperlinks** (`setHyperlinkUrl`, line 955-959), **DEC 2026** synchronized output (enable/disable at lines 2168/2248), **DEC 1004** focus reporting (2154/2236), alt-screen `?1049h` (primary + alternate + scrollback buffers, CSI 3J scrollback clear), DECSTBM margins, `UnicodeWidth` (box-drawing/emoji width), `TerminalSelection`/`TerminalSelectionLogic` (word/line select), `KittyKeyboardProtocol` (16-deep flag stack — flags 1/2/4/8/16 = DISAMBIGUATE/REPORT_EVENT_TYPES/REPORT_ALTERNATE_KEYS/…, per-screen isolation across `?1049h/l`), `SixelDecoder`, `KittyGraphics`, `Osc52Policy`, `MouseTrackingMode` enum (None/Click/CellMotion/AllMotion ← maps `?1000h/?1002h/?1003h`), **`PointerMouseEvent.encode(sgrMode)` produces exactly `\x1b[<code;col;rowM` / `…m`** with wheel `64/65`, modifiers OR `4/8/16`, returns `null` for negative coords (our NaN/zero guard starts here).
- `terminal-ui` (Compose Multiplatform renderer): hardware-accelerated canvas, `TerminalGestureDetector`, **pinch-to-zoom font scaling** `enablePinchToZoom`/`onFontSizeChange` (feeds `TIOCSWINSZ` reflow), **touch-scroll wheel disambiguation** (the mandate's `touchScrollSendsWheelOnly` — drag = wheel when mouse tracking on, native scrollback otherwise), long-press drag selection, IME inline composing, `TerminalRenderer` + `BoxDrawingRenderer`, hover URL pill, key bars, OSC 133 prompt marks, progress bar `OSC 9;4`.
- Published: **`io.github.johnan:terminal-core:1.2.2`** + **`io.github.johnan:terminal-ui:1.2.2`** on Maven Central (README install snippet; `release.yml` publishes to Sonatype Central Portal; modules `:terminal-core` `:terminal-ui` `:terminal-tui`; latest release `v1.2.2`). Built with the SAME toolchain as us: Kotlin `2.4.21`, AGP `9.5.3` (their `libs.versions.toml`) — zero version-drift risk. `terminal-ui` androidMain only adds `androidx.core:core-ktx`; commonMain `api(project(":terminal-core"))` + `compose.runtime`.

**DECISION (mandate item 2):** engine **(c) kmp-terminal-emulator `terminal-core`+`terminal-ui` 1.2.2** for VT/render (highest OpenTUI fidelity, Compose-native, JVM-testable, Apache-2.0), **PTY from (a) Horus `terminal_pty.c`** (MIT, clean-room adapted — setsid/TIOCSCTTY/TIOCSWINSZ/poll pattern, credited in NOTICE). (b) rejected. Fallback if Maven resolution fails in CI: vendor `terminal-core` sources as `:third_party:kmp-terminal-core` (Apache-2.0 permits with NOTICE).

### 9.3 OpenCode PC TUI (pinned v2.5.1, verified against `services/site/src/docs/content/cli/*` + `anomalyco/opentui`)

| Fact | Source |
|---|---|
| `opencode` (no args) = **real full-screen TUI**; `opencode run` = non-interactive; `opencode mini` = minimal UI | `cli/index.mdx` |
| Default = shared background server per user; `--standalone` = private server; `--server <url>` | `cli/index.mdx` |
| Leader key **`ctrl+x`** (configurable `leader` in `~/.config/opencode/cli.json`; `OPENCODE_CLI_CONFIG_CONTENT` env overlays inline JSON) | `cli/keybinds.mdx`, `cli/config.mdx` |
| **Models**: `Ctrl+X` `M` or `/models`; **F2** cycles recent models | `cli/tui.mdx` |
| **Agents Build/Plan**: `Ctrl+X` `A` or `/agents`; **`Shift+Tab` cycles agents** (NOT plain Tab) | `cli/tui.mdx` |
| **Sessions**: `Ctrl+X` `L` or `/sessions` (tabs on: `Ctrl+Tab`/`Ctrl+Shift+Tab`, close `Ctrl+X W`) | `cli/tui.mdx` |
| **New**: `Ctrl+X` `N` or `/new` · **Compact**: `Ctrl+X` `C` or `/compact` · **Undo/Redo**: `Ctrl+X U/R` | `cli/tui.mdx`, `keybinds.mdx` (`session.compact` = `<leader>c`) |
| **Command palette**: **`Ctrl+P`** (`command.palette.show` = `ctrl+p`) | `cli/keybinds.mdx` |
| **`/connect`**: TUI provider connect — lists integrations; methods **API key / OAuth / Command / Environment**; *"OAuth opens an authorization URL or shows a code to enter; press `o` to open the URL and `c` to copy the authorization details"*; `opencode auth login [provider] [--method key]` is the CLI twin (needs **interactive TTY**) | `cli/providers.mdx` |
| Slash commands include `/new` `/sessions` `/models` `/agents` `/undo` `/redo` `/editor` `/btw` `/highlights`; type `/` to list+filter | `cli/tui.mdx` |
| **Free no-login models**: enabled by default — *"Free means an `opencode` or `opencode-go` model with no input price"*; hide via `OPENCODE_DISABLE_FREE_MODELS=1` on the server process ⇒ **launching bare `opencode` in the PTY gives working models with zero auth/adapter** | `models.mdx` |
| MCP config: server/project settings live in **`opencode.json(c)`** (global `~/.config/opencode/opencode.json`); CLI `opencode mcp add <name> --url <url>` / `-- cmd…` registers servers; `/mcp` sidebar feature exists (`packages/tui/src/feature-plugins/sidebar/mcp.tsx`) | `cli/commands.mdx`, `cli/config.mdx`, TUI source tree |
| **OpenTUI renderer terminal requirements** (`anomalyco/opentui` `packages/native/src/terminal.zig`, 85 KB): enables **`?1000h ?1002h ?1003h ?1006h`** (mouse incl. SGR), **`?1004h`** focus, **`?2004h`** bracketed paste, **`?1049h`** alt screen, **DEC 2026** synchronized output (DECRQM probe + `SynchronizedOutput` frame wrapper), **Kitty keyboard** flags `DISAMBIGUATE|ALTERNATE_KEYS`, OSC 66 width probe | `opentui` sources (search hits also in `anomalyco/terminal-control` `src/terminal_core.rs`) |
| ⇒ our engine MUST support: 24-bit TrueColor, Unicode box/block glyphs, `?1049h`, SGR 1006 mouse, `?2004h`, OSC 8, `?2026h`, kitty keyboard, clean `TIOCSWINSZ` reflow — **kmp-terminal-core covers every item** (9.2 matrix) | — |

### 9.4 shroot PTY compatibility (factual recon, `mekhontsev/shroot` GPL-3.0 — read-only facts, no code reused)

- shroot exec invocation we already use (`SandboxCommand.shroot`): `shroot --library L --runtime R exec NAME --cwd /root --env HOME=/root --env PATH=… --dns … [--bind-create H G] -- COMMAND`.
- Source recon of `src/exec.c`, `exec_prepare.c`, `guest_execution.c`, `supervisor_execution.c` (124 KB): **no PTY allocation and no dup2-to-pipe of guest stdin/stdout found** — guest stdio is the caller's fds (fd plumbing is for magic-links/`/proc/self/fd` file passing, not tty substitution). ⇒ attaching `shroot exec …` itself to a **PTY slave** gives the guest `isatty(0)==1`; `TIOCSWINSZ` on the master propagates through shroot to the guest process (kernel-level, nothing to relay). **On-device verification gate**: spawn `shroot exec -- bash -c 'tty; test -t 0 && echo TTY_OK'` inside our PTY and assert `TTY_OK` + resize reflow in the Stage 2 PTY test.

### 9.5 Build-system facts for Stage 2

- Native builds already exist in-repo: `:third_party:bcore` uses AGP `externalNativeBuild { ndkBuild { path 'src/main/cpp/Android.mk' } }`, `ndkVersion = "29.0.13846066"`, `abiFilters 'arm64-v8a'` — **our `:core:terminal` copies this exact pattern** with `src/main/cpp/Android.mk` building `libkubedroid_pty.so` from `terminal_pty.c`-style source (clean-room, MIT-credited).
- Repos available to Gradle: `google()`, `mavenCentral()`, `jitpack.io` (settings.gradle.kts `FAIL_ON_PROJECT_REPOS`) ⇒ `io.github.johnan:terminal-*:1.2.2` resolves in CI.
- Kotlin `2.4.21`, AGP `9.5.3`, compileSdk 37.2, minSdk 26, arm64-only product.

### 9.6 Stage-0 decisions

1. **PTY**: clean-room adaptation of Horus `terminal_pty.c` (MIT) → `core/terminal/src/main/cpp/terminal_pty.c`, JNI surface `KubedroidPty` (same errno-encoded contract as `TerminalPtyJni`, renamed + `PtyBackend` interface for JVM fakes). NOTICE credits Horus.
2. **VT/render**: `io.github.johnan:terminal-core:1.2.2` + `terminal-ui:1.2.2` (Apache-2.0). NOTICE credits kmp-terminal-emulator.
3. **Terminal service**: foreground `specialUse` + `PARTIAL_WAKE_LOCK`, Horus pattern (our manifest already has the permissions).
4. **OpenCode launch**: `opencode` bare in `/workspace` (or mounted folder) with `TERM=xterm-256color COLORTERM=truecolor LANG=C.UTF-8`; MCP pre-wired in `~/.config/opencode/opencode.json` via the surviving `ConfigMirror`/`SharedBrainSync` logic (relocated out of the deleted agent-bridge); free models work with no login; `/connect` handles keys/OAuth natively in-TUI (our `o`/`c` copy → floating chip wires to Custom Tabs + clipboard).
5. **Quick-bar key sequences** (verified against `packages/tui/src/config/keybind.ts` @ v2.5.1): Models = `Ctrl+X` `m` (leader chord bytes), Connect = type `/connect\r`, Build/Plan = `Shift+Tab` (`\x1b[Z`), Thinking = **`Ctrl+T` (raw byte `\x14`)** = `variant.cycle` (keybind.ts:180; NEVER `<leader>t` = `terminal.toggle` keybind.ts:100 — that opened the split root shell on device 00:21), Commands = `Ctrl+P`, Sessions = `Ctrl+X` `l` (Connect/Models/Sessions pills esc-guard: clear IME buffer, send `\x1b`, ~40ms pause, then the sequence — a literal `/connect` can never land in an open modal), Thinking is a silent no-op when the model ships a single variant (the pill shows a brief toast saying so), Attach = bracketed paste `\x1b[200~@/workspace/inbox/<name> \x1b[201~`.
