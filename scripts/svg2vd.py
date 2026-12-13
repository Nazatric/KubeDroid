#!/usr/bin/env python3
"""Convert SVGs into Android VectorDrawable XML.

Usage: scripts/svg2vd.py <input.svg>... --out <res/drawable>

Two modes, auto-detected:
 - stroke mode (Lucide): 24x24 stroke-based icons, white strokes,
   single-color via android:tint at the usage site;
 - fill mode (official brand marks): fill-based paths (no stroke
   attributes) become black fills tintable at the usage site, with
   fill-rule=evenodd mapped to android:fillType="evenOdd". Brand
   sources are the OFFICIAL marks shipped in @lobehub/icons (MIT),
   extracted by scripts/fetch_brand_svgs.py — never hand-drawn.
"""
import re
import sys
from pathlib import Path


def convert(svg: str) -> str:
    m = re.search(r'viewBox="([\d.\-\s]+)"', svg)
    if not m:
        raise ValueError("missing viewBox")
    parts = m.group(1).split()
    vb_w, vb_h = parts[2], parts[3]
    sw = re.search(r'stroke-width="([\d.]+)"', svg)
    stroke_width = sw.group(1) if sw else "2"
    paths = re.findall(r'<path\s+d="([^"]+)"', svg)
    # <line x1 y1 x2 y2> -> straight path (feather-style icons).
    for x1, y1, x2, y2 in re.findall(
        r'<line\s+x1="([\d.\-]+)"\s+y1="([\d.\-]+)"\s+x2="([\d.\-]+)"\s+y2="([\d.\-]+)"',
        svg,
    ):
        paths.append(f"M{x1},{y1} L{x2},{y2}")
    # <rect ...> -> rounded-rect path (lucide pause/square etc.). Attribute
    # order varies between lucide versions, so parse the tag generically.
    for tag in re.findall(r'<rect\s+[^>]*?/?>', svg):
        def attr(name, default=None):
            found = re.search(rf'{name}="([\d.\-]+)"', tag)
            return found.group(1) if found else default
        x, y = attr("x", "0"), attr("y", "0")
        w, h = attr("width"), attr("height")
        rx = attr("rx", "0")
        if w is None or h is None:
            continue
        r = float(rx or 0)
        if r == 0:
            paths.append(f"M{x},{y} h{w} v{h} h{-float(w)} Z")
        else:
            x, y, w, h = float(x), float(y), float(w), float(h)
            paths.append(
                f"M{x + r},{y} H{x + w - r} A{r},{r} 0 0 1 {x + w},{y + r}"
                f" V{y + h - r} A{r},{r} 0 0 1 {x + w - r},{y + h}"
                f" H{x + r} A{r},{r} 0 0 1 {x},{y + h - r}"
                f" V{y + r} A{r},{r} 0 0 1 {x + r},{y} Z"
            )
    if not paths:
        raise ValueError("no paths")
    # Fill mode: official brand marks carry fill="currentColor" and no
    # stroke attributes — render as tintable black fills instead of
    # white strokes.
    fill_mode = 'stroke=' not in svg.split(">", 1)[0] and (
        'fill="currentColor"' in svg or 'stroke=' not in svg
    )
    if fill_mode:
        fill_type = ' android:fillType="evenOdd"' if 'fill-rule="evenodd"' in svg else ""
        # Per-path explicit fills (official multi-tone marks, e.g. the
        # OpenCode wordmark) are preserved; currentColor/none → tintable
        # black.
        fills = re.findall(r'<path\s+[^>]*?fill="(#[0-9A-Fa-f]{6})"', svg)
        body_parts = []
        for i, d in enumerate(paths):
            if i < len(fills):
                color = "#" + fills[i][1:].upper()
                color = "#FF" + color[1:]
            else:
                color = "#FF000000"
            body_parts.append(
                f'        <path\n            android:pathData="{d}"\n'
                f'            android:fillColor="{color}"{fill_type} />'
            )
        body = "\n".join(body_parts)
    else:
        body = "\n".join(
            f'        <path\n            android:pathData="{d}"\n'
            f'            android:strokeColor="#FFFFFFFF"\n'
            f'            android:strokeWidth="{stroke_width}"\n'
            f'            android:strokeLineCap="round"\n'
            f'            android:strokeLineJoin="round" />'
            for d in paths
        )
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        f'    android:width="24dp"\n    android:height="24dp"\n'
        f'    android:viewportWidth="{vb_w}"\n    android:viewportHeight="{vb_h}">\n'
        f"{body}\n</vector>\n"
    )


def main() -> int:
    args = sys.argv[1:]
    out = Path(args[args.index("--out") + 1])
    files = [
        a for i, a in enumerate(args)
        if not a.startswith("--") and (i == 0 or args[i - 1] != "--out")
    ]
    out.mkdir(parents=True, exist_ok=True)
    for f in files:
        p = Path(f)
        vd = convert(p.read_text())
        dest = out / (p.stem.replace("-", "_") + ".xml")
        dest.write_text(vd)
        print(f"{p.name} -> {dest.name}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
