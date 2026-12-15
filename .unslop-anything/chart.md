# Chart

Stack: Native Android (Kotlin 2.2, Jetpack Compose, Material 3 Expressive 1.5.0, Compose BOM 2026.11.01), multi-module Gradle; embedded Linux container (Shroot/PRoot) + OpenCode 2.5.1 + Claude Code 2.1.341 agents; host MCP server (kotlin-sdk-server 0.16.0, Ktor CIO)
Platforms: Android (phones, ARM64, API 26+)
Visits: on

## Top tasks
1. Bootstrap the AI sandbox — onboarding permission cards, resumable rootfs/agent download, self-test → main workspace.
2. Talk to the AI agent (OpenCode or Claude Code) to build, edit and run things inside the Linux sandbox — workspace chat feed with model/effort/mode controls.
3. Attach a file, image or APK to a chat message so the AI can work on it (inbox copy flow).
4. Spectate the AI driving a sandboxed APK or the Xvfb desktop in the read-only Live Preview (Emergency Stop always at hand).
5. Inspect and repair the AI ecosystem in Settings — MCP server health probes, skills reader, package inventory, sandbox backup/reset.

## Users and context
Developers and power users on a phone, one-handed, often on the go or away from a workstation; sessions are long (builds, agent runs) so the Foreground Service and battery-optimization exemption matter. The human watches more than they type — the app is half terminal, half spectator sport.

## Brand
- Color: OLED-black `#000000` base (default toggle) with surface steps `#0A0A0B`/`#141416`; primary "Signal Mint" `#00E5A0` (terminal cursor / go state), secondary amber `#FFB300` (warnings, effort indicators), error `#FF5C5C`. Dynamic Material You color is available as an opt-in, never the default.
- Type: Roboto Flex for UI text (full type scale), JetBrains Mono for terminal, code blocks, diffs, `@e` refs and numeric readouts.
- Keep: pure OLED black canvas, Signal Mint as the only accent that means "live/ready", monospace terminal feed, wavy byte-progress, spring-based motion. These win over any detector tell.
- Style: material-you is off by default; the standing style is custom OLED dark on Android, 2026-12-10.

## Accepted
- `LinearWavyProgressIndicator`/`CircularWavyProgressIndicator` wavy shape: it is the brand's "bytes flowing" signature, decided at project start, 2026-12-10.
- Navigation drawer (hamburger): the Part 2.1 spec mandates a circular drawer menu carrying MANY destinations — live tabs with close, four agent quick-launch rows, workspace folder, Live Preview, Settings — well past the "three to five peer destinations" tab threshold, 2026-12-10.
- Monospace, dense terminal-style chat feed: the product IS a terminal workspace; density is intentional, not placeholder.
- Collapsible thinking/tool cards with technical detail (exit codes, stderr): diagnostics are a feature — no friendly-error flattening.

## Off limits
- System permission dialogs and OEM battery screens: owned by Android, we only render our own cards around them.
- Bcore guest app internals (their own settings/UX): we drive them through the clean-room agent, never restyle them.
