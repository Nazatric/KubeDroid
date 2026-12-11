# KubeDroid

**An on-device AI workspace for Android.** KubeDroid runs a real Ubuntu
userspace container (Shroot, PRoot as fallback) plus two production agent
CLIs — OpenCode and Claude Code — entirely on your phone, with a terminal
workspace, a host MCP server, and a read-only live spectator for watching
the AI drive a sandboxed APK or the Linux desktop.

<p align="center">
  <!-- Screenshots: drop PNGs into docs/screenshots/ and uncomment.
       Suggested set: onboarding.png, bootstrap.png, workspace.png,
       live-preview.png, inspector.png (1080×2400 device frames). -->
  <!-- <img src="docs/screenshots/workspace.png" width="270" alt="Workspace chat"> -->
  <!-- <img src="docs/screenshots/live-preview.png" width="270" alt="Live Preview"> -->
</p>

## Highlights

- **Zero-root Linux sandbox** — Ubuntu 24.04 rootfs under the app's own
  data directory. No root, no Shizuku, no ADB, no AccessibilityService:
  Shroot (kernel ≥ 5.15) or PRoot (termux fallback) with pinned, SHA-256
  verified artifacts only.
- **Real agent CLIs** — OpenCode (official standalone linux-arm64 binary)
  and Claude Code (official native binary), installed layout-agnostically
  into the container's `/usr/local/bin` and driven headlessly
  (`opencode serve`, `claude -p` with stream-JSON).
- **Bootstrap you can watch** — resumable stage pipeline (kernel probe →
  engine → rootfs → toolset → agents → skill → desktop → self-test) with
  determinate byte/package progress, live log tail, retry that resumes
  exactly where it stopped, and a boot self-test that probes the host MCP
  endpoint and `opencode serve` before declaring success.
- **Embedded host MCP server** — `127.0.0.1:8787/mcp` (kotlin-sdk-server,
  Bearer token per boot) so OpenCode/Claude clients inside the container —
  or any loopback client — can call the `linux_gui_*` and `apk_*` tools.
- **Zero-root APK sandbox** — a vendored, clean-room-integrated BlackBox
  engine (Apache-2.0, see `third_party/NOTICE`) installs and runs guest
  APKs in userspace; a clean-room in-process agent exposes
  `apk_install/uninstall/list/launch/stop/snapshot/tap/swipe/type/key/screenshot/logcat`
  with numbered `@eN` accessibility snapshots and `+/-/~` diffs.
- **Live Spectator (strictly read-only)** — toggle between the sandboxed
  APK and the Xvfb desktop in a polled preview with an
  `AI CONTROLLED · READ-ONLY` pill, measured FPS/timestamp, and an
  Emergency Stop that kills the agent turn and stops the APK. Frames flow
  out only; no touch is ever forwarded from the preview.
- **Ecosystem Inspector** — Settings → Inspector probes real MCP servers
  (JSON-RPC latency + tool lists), parses skills frontmatter, inventories
  installed packages, and manages sandbox snapshots/resets and installed
  sandbox APKs (Preview / Clear Data / Uninstall).

## Architecture (short)

```
app/                  Compose UI shell, AppGraph, MCP host wiring
feature/onboarding    Permission cards + preflight facts
feature/bootstrap     Stage pipeline UI (progress, log tail, retry)
feature/workspace     Chat feed, composer, top bar, raw shell, Live Preview
feature/settings      Settings + Live AI Ecosystem Inspector
feature/preview       Live Spectator sheet (APK ↔ Xvfb frame polling)
core/sandbox          Shroot/PRoot engines, bootstrap pipeline, supervisor,
                      pinned assets, DesktopCapture
core/mcp-server       Host MCP server + sandbox/apk tool registry
core/apk-sandbox      BlackBox init facade, clean-room UI agent, protocol
core/agent-bridge     Engine adapters (OpenCode REST/SSE, Claude NDJSON)
core/{common,data,design}  Shared utilities, settings persistence, icons
third_party/          Vendored BlackBox (Bcore, black-reflection, compiler)
```

Full details: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md),
research trail: [`docs/RESEARCH.md`](docs/RESEARCH.md),
milestones: [`docs/MILESTONES.md`](docs/MILESTONES.md).

## Building

Requirements: JDK 21, Android SDK (compileSdk 37.x), NDK 29.0.13846066
(used by the vendored Bcore `ndkBuild`), Gradle wrapper included.

```bash
./gradlew assembleDebug          # debug APK
./gradlew assembleRelease        # release APK (needs signing config)
./gradlew testDebugUnitTest      # JVM unit tests (the CI gate)
```

CI (`.github/workflows`) runs the unslop-anything quality gate plus unit
tests and produces signed ARM64 `KubeDroid-APKs` artifacts; release
signing uses `ANDROID_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`
and `KEY_PASSWORD` secrets.

Native engine helpers (Shroot CLI, PRoot + loader, busybox) are fetched
for the APK by `scripts/fetch_native_libs.py`.

## Security & zero-root guarantees

- Nothing runs as root and nothing is granted device-wide privileges:
  the container is ordinary app-UID processes; guest APKs run inside the
  vendored virtual engine in userspace.
- Every remote byte the bootstrap pulls (rootfs, Node, OpenCode, Claude
  Code, engine helpers) is pinned with a SHA-256 in
  `core/sandbox/.../SandboxAssets.kt` and verified before install.
- Agent install paths are jailed to the app's data directory; MCP listens
  on loopback only and requires a per-boot Bearer token.
- The Live Spectator is one-way by design: screenshots out, no input
  forwarding in.

## License & credits

Apache License 2.0 — see [`LICENSE`](LICENSE). Third-party notices
(vendored BlackBox engine, Dobby, xDL, FreeReflection, toml4j, and
upstream credits) live in [`third_party/NOTICE`](third_party/NOTICE);
`docs/screenshots` and the bundled fonts carry their own licenses
(JetBrains Mono — SIL OFL; Roboto Flex — SIL OFL; Lucide — ISC).

## Status

Milestone 6 hardening is complete on the branch and CI is green; the
`v1.0.0` tag is intentionally held until the full on-device flow
(bootstrap → workspace → MCP → APK sandbox) is verified on hardware.
