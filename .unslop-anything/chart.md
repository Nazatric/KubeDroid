# KubeDroid Design Charter

KubeDroid is a calm, ultra-simple, spacious mobile workspace: dark-first **Graphite & Tungsten**, with a crisp **Paper & Slate** light mode. Signal Amber (`#F59E0B`) is the dark-mode primary accent; the light palette uses a contrast-safe amber treatment. The interface favors a low text density, generous one-handed touch targets, and a clear single action at a time.

Use Phosphor-inspired technical line icons through the centralized `WorkspaceIcons` registry. Floating chrome should feel light and frosted without reducing legibility. Prefer soft continuous/squircle geometry, tactile but restrained spring motion, and IBM Plex Sans for everyday interface labels with JetBrains Mono reserved for actual code and terminal content. Offline system sans/monospace fallbacks must remain readable. Avoid decorative gradients, glow, novelty effects, nested cards, clutter, and invented status data.

## Deliberate Phase 1 exceptions

- Keep the requested slide-out drawer for secondary actions (new session, theme, and session switching). The three primary destinations remain visible in the header at all times; do not move them into the drawer.
- Keep one small status indicator beside the single `Ready` footer label because the Phase 1 shell specification explicitly requires it. It is a single functional state marker, not a decorative/repeated dot pattern.
