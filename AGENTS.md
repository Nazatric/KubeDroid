# KubeDroid Engineering Constitution

This constitution applies to every phase (1–15). Prefer small, testable changes and preserve the phase boundary stated in `CONTEXT.md`.

## Architecture law

The project is a strict seven-module Android workspace: `:app`, `:core-ui`, `:core-runtime`, `:core-terminal`, `:core-agent`, `:feature-gui`, and `:feature-sandbox`. Keep dependency direction explicit: `:app` is the composition root and may depend on core and feature modules; core modules must not depend on `:app`; feature modules must never depend on `:app`. Keep platform/runtime details behind contracts in core modules. Do not leak UI types into runtime contracts.

## The 12-year-old simplicity law — highest-priority UI rule

- Anyone, including a 12-year-old who has never coded, should know what to tap in under two seconds without reading instructions.
- Zero clutter and low text budget: never show paragraphs, multi-sentence explanations, walls of text, or stacks of tiny badges. Any empty state, row, or dialog gets at most one 2–4-word title and one line under 10 words.
- Use plain everyday words (`Chat`, `Terminal`, `Screen`, `New`, `Settings`, `Send`, `Stop`, `Retry`). Never put developer jargon on primary actions.
- One primary action per view or sheet. Put advanced or rare controls inside one Settings sheet (progressive disclosure).
- Use spacious 16–20 dp outer margins, 12 dp or larger gaps, and at least 48 dp touch targets. Never cram tiny buttons together.

## Zero-slop visual laws

- No emojis in UI text, buttons, tabs, or icons. No sparkle icons on AI controls.
- No hardcoded hex colors in composables. Use `WorkspaceThemeColors` semantic tokens.
- No purple/indigo SaaS gradients, neon glows, pulsing decorative dots, or cards nested inside cards.
- No fake placeholder metrics or marketing buzzwords (including “Unlock your potential” and “Oops! Something went wrong”). Never invent terminal output, conversations, metrics, or app previews.
- Use `WorkspaceIcons` for the shared icon vocabulary. Interactive icons must expose a non-null accessibility description through their parent control.
- Every screen must account for edge-to-edge system bars and IME insets (`statusBarsPadding()`, `navigationBarsPadding()`, `imePadding()` where relevant) and provide honest Loading, Empty, Error-with-Retry, and Content states appropriate to the feature.

## Engineering and CI law

- Keep Kotlin idiomatic, imports used, and AndroidX Compose Material 3 only; do not add Material 2 imports.
- Use the version catalog and Java 17 toolchain. Keep module boundaries and public APIs intentional.
- Never declare a phase complete until unit tests, the `unslop-anything` gate, and ARM64 APK assembly pass in GitHub Actions. The APK must remain installable and debug-signed unless an explicitly configured release workflow applies.
- Do not add generated binaries (JAR, TTF, PNG) to source control. Use vector XML for launcher artwork.

## Handoff law

Every phase updates `CONTEXT.md` with exact files created/changed, verified symbols, versions, module graph, and CI status. Mark work complete only after the required checks are green; otherwise state what remains unverified.
