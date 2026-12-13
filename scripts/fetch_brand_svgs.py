#!/usr/bin/env python3
"""Fetch OFFICIAL brand SVGs and emit .scratch/svg/brand_*.svg for svg2vd.

Provenance (zero hand-drawn marks, zero emoji):
 - @lobehub/icons (MIT) — npm package ships each brand's official Mono
   mark as JSX path data (es/<Brand>/components/Mono.mjs):
   OpenCode, Anthropic, Claude, Gemini, DeepSeek, OpenRouter, OpenAI,
   Github, Antigravity, Google.
 - anomalyco/opencode (MIT) — the geometric OpenCode WORDMARK from
   .github/assets/logo-ornate-dark.svg (branch dev).

Usage: python3 scripts/fetch_brand_svgs.py   (requires npm + gh)
Then:  python3 scripts/svg2vd.py .scratch/svg/brand_*.svg \
           --out core/design/src/main/res/drawable
"""
import json
import re
import subprocess
import sys
import urllib.request
from pathlib import Path

BRANDS = {
    "opencode": "OpenCode",
    "anthropic": "Anthropic",
    "claude": "Claude",
    "gemini": "Gemini",
    "deepseek": "DeepSeek",
    "openrouter": "OpenRouter",
    "openai": "OpenAI",
    "github": "Github",
    "antigravity": "Antigravity",
    "google": "Google",
}
SCRATCH = Path(".scratch")
OUT = SCRATCH / "svg"
PATH_RE = re.compile(r'jsx\("path",\s*\{\s*d:\s*"((?:[^"\\]|\\.)*)"', re.S)
VB_RE = re.compile(r'viewBox:\s*"([^"]+)"')
FR_RE = re.compile(r'fillRule:\s*"([^"]+)"')


def sh(*args: str) -> None:
    subprocess.run(args, check=True)


def main() -> int:
    OUT.mkdir(parents=True, exist_ok=True)
    pkg = SCRATCH / "package"
    if not (pkg / "es").exists():
        SCRATCH.mkdir(exist_ok=True)
        sh("npm", "pack", "@lobehub/icons", "--pack-destination", str(SCRATCH))
        tgz = next(SCRATCH.glob("lobehub-icons-*.tgz"))
        sh("tar", "xzf", str(tgz), "-C", str(SCRATCH))
    for name, folder in BRANDS.items():
        mono = pkg / "es" / folder / "components" / "Mono.mjs"
        code = mono.read_text()
        vb = (VB_RE.search(code) or ["0 0 24 24"])[1] if VB_RE.search(code) else "0 0 24 24"
        fr_m = FR_RE.search(code)
        fillrule = fr_m.group(1) if fr_m else "nonzero"
        paths = [
            raw.replace('\\"', '"').replace("\\\\", "\\").replace("\\n", " ").strip()
            for raw in PATH_RE.findall(code)
        ]
        paths = [d for d in paths if d]
        if not paths:
            print(f"{name}: NO PATHS", file=sys.stderr)
            return 1
        parts = [
            f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{vb}" '
            f'fill="currentColor" fill-rule="{fillrule}">'
        ]
        parts += [f'  <path d="{d}"/>' for d in paths]
        parts.append("</svg>")
        (OUT / f"brand_{name}.svg").write_text("\n".join(parts))
        print(f"brand_{name}.svg ({len(paths)} paths)")
    # Official OpenCode geometric wordmark (anomalyco/opencode, MIT).
    req = urllib.request.Request(
        "https://api.github.com/repos/anomalyco/opencode/contents/"
        ".github/assets/logo-ornate-dark.svg?ref=dev",
        headers={"User-Agent": "kubedroid-build"},
    )
    with urllib.request.urlopen(req) as resp:
        payload = json.loads(resp.read().decode())
    import base64
    wordmark = base64.b64decode(payload["content"]).decode()
    vb = re.search(r'viewBox="([^"]+)"', wordmark).group(1)
    pairs = re.findall(r'<path\s+d="([^"]+)"[^>]*fill="(#[0-9A-Fa-f]{6})"', wordmark)
    svg = [
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{vb}" fill="currentColor">'
    ]
    svg += [f'  <path d="{d}" fill="{f}"/>' for d, f in pairs]
    svg.append("</svg>")
    (OUT / "brand_opencode_wordmark.svg").write_text("\n".join(svg))
    print(f"brand_opencode_wordmark.svg ({len(pairs)} paths)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
