# KubeDroid Engineering Constitution

This constitution applies to every phase and every contributor. Keep changes small, testable, accessible, and aligned with the phase boundary.

## Architecture

- Keep strict module boundaries among `:app`, `:core-ui`, `:core-runtime`, `:core-terminal`, `:core-agent`, `:feature-gui`, and `:feature-sandbox`.
- `:app` is the composition root. Feature modules must never depend on `:app`.
- Runtime, terminal, and agent contracts belong to their respective core modules. Shared visual primitives belong in `:core-ui`.
- Avoid leaking implementation details across module APIs; depend on small contracts.

## The 12-Year-Old Simplicity Law — Highest-Priority UI Rule

- Anyone, including a 12-year-old who has never coded, must know what to tap in under two seconds without reading instructions.
- Zero clutter and a low-text budget: no paragraphs, multi-sentence explanations, walls of text, or stacks of tiny badges. An empty state, row, or dialog may use at most one short title (2–4 words) and one short line (under 10 words).
- Use plain everyday words: `Chat`, `Terminal`, `Screen`, `New`, `Settings`, `Send`, `Stop`, and `Retry`. Do not put developer jargon on primary actions.
- Every view or bottom sheet has one obvious primary action. Hide advanced or rare controls inside one Settings sheet using progressive disclosure.
- Give layouts breathing room: 16–20 dp outer margins, 12 dp or larger gaps, and at least 48 dp touch targets.

## Zero-Slop Visual Laws

- No emoji in UI text, buttons, tabs, or icons. No sparkle icons on AI controls.
- Never hardcode hex colors inside composables; use `WorkspaceTheme.colors` tokens (`WorkspaceThemeColors`/`LocalWorkspaceColors` in source).
- No purple/indigo SaaS gradients, neon glows, pulsing decorative dots, or cards inside cards.
- No fake metrics, fake terminal output, fake conversations, or marketing buzzwords such as “Unlock your potential” and “Oops! Something went wrong”.
- Every icon comes from `WorkspaceIcons`. Interactive icons require a non-null `contentDescription`.
- Handle edge-to-edge system bars and IME insets (`statusBarsPadding()`, `navigationBarsPadding()`, and `imePadding()`). Implement honest Loading, Empty, Error-with-Retry, and Content states where a screen needs them.

## Delivery Laws

- A phase is not complete until unit tests, the `unslop-anything` gate, and ARM64 APK assembly pass in GitHub Actions.
- At the end of every phase, update `CONTEXT.md` with exact created files, verified symbols, and status.
- Do not commit generated binaries such as APKs, JARs, TTFs, or PNGs unless a later phase explicitly requires them.
