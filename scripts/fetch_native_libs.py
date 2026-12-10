#!/usr/bin/env python3
"""Fetch and stage the real ARM64 engine binaries before Gradle runs.

Run in CI (and locally before a device build) from the repo root:

    python3 scripts/fetch_native_libs.py

Outputs (git-ignored, rebuilt on every CI run):
  core/sandbox/src/main/jniLibs/arm64-v8a/
      libshroot.so               <- shroot v1.2.0 bundle bin/shroot (static CLI)
      libshroot_guest_*.so       <- bundle libexec/shroot helpers (spawned by CLI)
      libproot.so                <- Termux proot 5.1.107.105 bin/proot
      libproot_loader.so        <- Termux proot libexec/proot/loader
      libbusybox.so              <- Ubuntu busybox-static 1.36.1 bin/busybox (static)
  app/src/main/assets/runtime/
      libtalloc.so.2             <- Termux libtalloc 2.5.0 (DT_NEEDED of proot)
      libandroid-shmem.so        <- Termux libandroid-shmem 0.7 (DT_NEEDED of proot)

Every artifact is pinned by SHA-256 (release-asset digests / upstream package
indexes) and re-verified after download; every staged executable is checked
to be an ELF aarch64 object. Any mismatch fails the build — no stubs.
"""

from __future__ import annotations

import hashlib
import io
import struct
import subprocess
import sys
import tarfile
import tempfile
import urllib.request
from pathlib import Path

# packages.termux.dev prunes superseded pool versions (proot 5.1.107.104
# already 404s there); the official mirrors keep the historical pool with
# byte-identical files — the SHA-256 pin is the source of truth either way.
TERMUX_MIRRORS = [
    "https://packages.termux.dev/apt/termux-main",
    "https://grimler.se/termux/termux-main",
    "https://termux.librehat.com/apt/termux-main",
]


def termux_urls(pool_path: str) -> list[str]:
    return [f"{base}/{pool_path}" for base in TERMUX_MIRRORS]


PINS: dict[str, tuple[list[str], str]] = {
    # mekhontsev/shroot v1.2.0 release asset digest (GitHub API assets[].digest).
    "shroot-1.2.0-android-aarch64.tar.gz": (
        [
            "https://github.com/mekhontsev/shroot/releases/download/v1.2.0/"
            "shroot-1.2.0-android-aarch64.tar.gz",
        ],
        "75678a85fe401648c1b496cd541c62354a3c1634a0f2b879c8370d97ba38c571",
    ),
    # Termux pool keeps only the current build (older ones 404 everywhere);
    # sha cross-checked in two independent locks: thecyberd3m0n/VibeStudioIDE
    # bootstrap-checksums.properties + Nwokike/proot-distro THIRD-PARTY-SOURCES.md.
    "proot_5.1.107.105_aarch64.deb": (
        termux_urls("pool/main/p/proot/proot_5.1.107.105_aarch64.deb"),
        "da329490a50b9708d3be17357013cb3cd1c20b84c1849b51d437cb19ea2b1439",
    ),
    "libtalloc_2.5.0_aarch64.deb": (
        termux_urls("pool/main/libt/libtalloc/libtalloc_2.5.0_aarch64.deb"),
        "556591f43bb773ad8777e1a29522640866a55f95dab71914418b94a8c58ad5a7",
    ),
    "libandroid-shmem_0.7_aarch64.deb": (
        termux_urls("pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb"),
        "0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6",
    ),
    # Ubuntu busybox-static: a fully self-contained static aarch64 busybox.
    # (Termux's busybox is a ~4 KB trampoline over libbusybox.so.1.38.0 and
    # cannot work as a standalone libbusybox.so.) Package sha pinned from a
    # live lock: yzddmr6/xiaomipad-6pro-mainline tools/fetch-busybox-arm64.sh.
    "busybox-static_1.36.1-6ubuntu3.1_arm64.deb": (
        [
            "https://ports.ubuntu.com/pool/main/b/busybox/busybox-static_1.36.1-6ubuntu3.1_arm64.deb",
            "https://archive.ubuntu.com/ubuntu/pool/main/b/busybox/busybox-static_1.36.1-6ubuntu3.1_arm64.deb",
        ],
        "d96535e0402c011e0ee43449799df2f4504d44b842e4f2b3a6cbc845508eaafc",
    ),
}

JNI_LIBS = Path("core/sandbox/src/main/jniLibs/arm64-v8a")
ASSETS_RUNTIME = Path("app/src/main/assets/runtime")
CACHE = Path("build/fetch-native-libs")
EM_AARCH64 = 183  # ELF e_machine for AArch64.


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _fetch_one(url: str, dest: Path) -> str | None:
    """Tries urllib then curl for one URL; returns an error string or None."""
    try:
        request = urllib.request.Request(url, headers={"User-Agent": "KubeDroid-fetch/0.1"})
        with urllib.request.urlopen(request, timeout=120) as response, dest.open("wb") as out:
            while True:
                chunk = response.read(1 << 20)
                if not chunk:
                    break
                out.write(chunk)
        return None
    except Exception as urllib_error:  # noqa: BLE001 - reported to the caller
        print(f"  urllib failed ({type(urllib_error).__name__}: {urllib_error}); trying curl")
        dest.unlink(missing_ok=True)
        result = subprocess.run(
            [
                "curl", "-fsSL", "--retry", "3", "--retry-delay", "2",
                "-A", "KubeDroid-fetch/0.1",
                "-o", str(dest), url,
            ],
            capture_output=True,
            text=True,
        )
        if result.returncode == 0:
            return None
        dest.unlink(missing_ok=True)
        return (
            f"urllib {type(urllib_error).__name__}: {urllib_error}; "
            f"curl exit {result.returncode}: {result.stderr.strip()[:300]}"
        )


def _termux_diagnostics(sample_url: str) -> str:
    """On failure, interrogate the Termux Packages index + pool directory so
    the annotation shows the real current Filename/SHA256 for the package."""
    if "/pool/" not in sample_url:
        return ""
    base = sample_url.split("/pool/")[0]
    package = Path(sample_url.split("/pool/")[1]).name.split("_")[0]
    out: list[str] = []
    for probe in (
        f"{base}/dists/stable/main/binary-aarch64/Packages",
        f"{base}/pool/main/{sample_url.split('/pool/main/')[1].rsplit('/', 1)[0]}/",
    ):
        try:
            request = urllib.request.Request(probe, headers={"User-Agent": "KubeDroid-fetch/0.1"})
            with urllib.request.urlopen(request, timeout=60) as response:
                body = response.read(400_000).decode("utf-8", "replace")
            if probe.endswith("Packages"):
                records = [
                    block for block in body.split("\n\n")
                    if f"Package: {package}\n" in block + "\n"
                ]
                if records:
                    keep = [
                        line for line in records[-1].splitlines()
                        if line.startswith(("Package:", "Version:", "Filename:", "SHA256:"))
                    ]
                    out.append(f"index record for {package}: " + " | ".join(keep))
                else:
                    out.append(f"index has no {package} record (body head: {body[:200]!r})")
            else:
                names = [line for line in body.splitlines() if package in line]
                out.append(f"pool dir listing: {names[:12]}")
        except Exception as probe_error:  # noqa: BLE001 - diagnostics only
            out.append(f"probe {probe} failed: {type(probe_error).__name__}: {probe_error}")
    return "\n  ".join(out)


def download(name: str) -> Path:
    urls, expected = PINS[name]
    CACHE.mkdir(parents=True, exist_ok=True)
    dest = CACHE / name
    if dest.exists() and sha256_file(dest) == expected:
        print(f"  cache hit {name}")
        return dest
    errors: list[str] = []
    for url in urls:
        print(f"  downloading {url}")
        error = _fetch_one(url, dest)
        if error is None:
            break
        errors.append(f"{url} -> {error}")
    else:
        diagnostics = _termux_diagnostics(urls[0])
        raise SystemExit(
            f"download failed for {name}; tried {len(urls)} URL(s):\n  "
            + "\n  ".join(errors)
            + (f"\n  {diagnostics}" if diagnostics else "")
        )
    actual = sha256_file(dest)
    if actual != expected:
        dest.unlink(missing_ok=True)
        raise SystemExit(f"SHA-256 MISMATCH for {name}\n  expected {expected}\n  actual   {actual}")
    print(f"  verified {name} sha256={actual[:16]}…")
    return dest


def assert_elf_aarch64(path: Path, label: str) -> None:
    data = path.read_bytes()
    header = data[:24]
    if len(header) < 20 or header[:4] != b"\x7fELF":
        raise SystemExit(
            f"{label}: {path.name} is not an ELF (first bytes: {header[:16].hex()})"
        )
    ei_class, ei_data = header[4], header[5]
    # ELF spec: EI_DATA 1 = ELFDATA2LSB (little), 2 = ELFDATA2MSB (big).
    if ei_data == 1:
        endian = "<"
    elif ei_data == 2:
        endian = ">"
    else:
        raise SystemExit(
            f"{label}: {path.name} invalid EI_DATA={ei_data} "
            f"(header[0:24]={header.hex()})"
        )
    e_machine = struct.unpack(endian + "H", header[18:20])[0]
    if e_machine != EM_AARCH64:
        raise SystemExit(
            f"{label}: {path.name} e_machine={e_machine} (0x{e_machine:x}) "
            f"ei_class={ei_class} ei_data={ei_data} "
            f"header[0:24]={header.hex()} expected EM_AARCH64 ({EM_AARCH64})"
        )
    print(f"  ELF aarch64 ok: {label} ({path.name}, {path.stat().st_size} B)")


def stage(source: Path, dest_dir: Path, dest_name: str, label: str) -> None:
    dest_dir.mkdir(parents=True, exist_ok=True)
    dest = dest_dir / dest_name
    dest.write_bytes(source.read_bytes())
    dest.chmod(0o755)
    assert_elf_aarch64(dest, label)


def extract_checked(tar: tarfile.TarFile, dest: Path, members: list, label: str) -> None:
    """Extraction with path-traversal defense.

    Python 3.12+ uses the standard "data" filter; older interpreters (and
    archives the strict filter rejects outright) fall back to an explicit
    absolute-path/`..` check. The archive itself is always SHA-256 pinned
    before we get here, so this is defense in depth, not the only gate.
    """
    if hasattr(tarfile, "data_filter"):
        try:
            tar.extractall(dest, members=members, filter="data")
            return
        except tarfile.FilterError as exc:
            print(f"  data filter rejected {label} ({exc}); using manual checks")
    for member in members:
        parts = Path(member.name).parts
        if member.name.startswith("/") or ".." in parts:
            raise SystemExit(f"unsafe member in {label}: {member.name}")
    tar.extractall(dest, members=members)


def extract_shroot(archive: Path) -> None:
    """Single-top-dir bundle: CLI -> libshroot.so, helpers keep their names."""
    with tarfile.open(archive, "r:gz") as tar:
        all_members = tar.getmembers()
        file_names = {m.name for m in all_members if m.isfile() or m.issym()}
        cli_name = next((n for n in file_names if n.endswith("/bin/shroot")), None)
        if cli_name is None:
            raise SystemExit(f"shroot bundle has no bin/shroot; members: {sorted(file_names)[:20]}")
        top = cli_name.split("/")[0]
        helpers = sorted(
            n for n in file_names
            if n.startswith(f"{top}/libexec/shroot/") and n.endswith(".so")
        )
        if not helpers:
            raise SystemExit("shroot bundle has no libexec/shroot helpers")
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            extract_checked(tar, tmp_path, all_members, label="shroot bundle")
            stage(tmp_path / cli_name, JNI_LIBS, "libshroot.so", "shroot CLI")
            for helper in helpers:
                rel = Path(helper).relative_to(f"{top}/libexec/shroot")
                stage(tmp_path / helper, JNI_LIBS, rel.name, "shroot helper")
    print(f"  staged shroot CLI + {len(helpers)} helpers into {JNI_LIBS}")


def deb_extract(deb: Path) -> Path:
    """Parse the ar container, then let GNU tar unpack data.tar.* (any compression)."""
    work = Path(tempfile.mkdtemp(prefix="deb-"))
    with deb.open("rb") as handle:
        magic = handle.read(8)
        if magic != b"!<arch>\n":
            raise SystemExit(f"{deb.name}: not an ar archive")
        data_path = None
        while True:
            header = handle.read(60)
            if len(header) < 60:
                break
            member_name = header[:16].decode("ascii", "replace").strip().rstrip("/")
            size = int(header[48:58].decode("ascii").strip())
            body = handle.read(size)
            if size % 2 == 1:
                handle.read(1)  # ar padding
            if member_name.startswith("data.tar."):
                compression = member_name[len("data.tar."):]
                data_path = work / f"data.tar.{compression}"
                data_path.write_bytes(body)
                break
        if data_path is None:
            raise SystemExit(f"{deb.name}: no data.tar.* member")
    subprocess.run(
        ["tar", "-xf", str(data_path), "-C", str(work)],
        check=True,
        capture_output=True,
    )
    return work


def find_in(root: Path, rel_suffix: str) -> Path:
    """Finds the extracted member whose relative path ends with rel_suffix."""
    matches = sorted(
        p
        for p in root.rglob("*")
        if p.is_file() and str(p.relative_to(root)).endswith(rel_suffix)
    )
    if not matches:
        keyword = rel_suffix.split(".so")[0].split("/")[-1]
        candidates = [
            str(p.relative_to(root))
            for p in sorted(root.rglob("*"))
            if p.is_file() and keyword in str(p.relative_to(root))
        ][:10]
        raise SystemExit(
            f"no member matching {rel_suffix!r} under {root}; "
            f"candidates for {keyword!r}: {candidates}"
        )
    print(f"    {rel_suffix} <- {matches[0].relative_to(root)} ({matches[0].stat().st_size} B)")
    return matches[0]


def main() -> int:
    print("fetch_native_libs: staging ARM64 engine binaries")
    extract_shroot(download("shroot-1.2.0-android-aarch64.tar.gz"))

    proot_root = deb_extract(download("proot_5.1.107.105_aarch64.deb"))
    stage(find_in(proot_root, "bin/proot"), JNI_LIBS, "libproot.so", "proot")
    stage(find_in(proot_root, "libexec/proot/loader"), JNI_LIBS, "libproot_loader.so", "proot loader")

    busybox_root = deb_extract(download("busybox-static_1.36.1-6ubuntu3.1_arm64.deb"))
    stage(find_in(busybox_root, "bin/busybox"), JNI_LIBS, "libbusybox.so", "busybox")

    # Support libraries are dlopen'd by proot from app-writable storage
    # (allowed: they are data, not exec entry points) — staged as assets and
    # copied to filesDir/sandbox/runtime-lib at bootstrap time.
    talloc_root = deb_extract(download("libtalloc_2.5.0_aarch64.deb"))
    talloc = find_in(talloc_root, "libtalloc.so.2")
    stage(talloc, ASSETS_RUNTIME, "libtalloc.so.2", "libtalloc")

    shmem_root = deb_extract(download("libandroid-shmem_0.7_aarch64.deb"))
    # libandroid-shmem is linked without -soname, so proot's DT_NEEDED is the
    # plain filename `libandroid-shmem.so` — stage it under exactly that name.
    shmem = find_in(shmem_root, "libandroid-shmem.so")
    stage(shmem, ASSETS_RUNTIME, "libandroid-shmem.so", "libandroid-shmem")

    staged = sorted(p.name for p in JNI_LIBS.glob("*.so"))
    assets = sorted(p.name for p in ASSETS_RUNTIME.glob("*"))
    print(f"jniLibs: {staged}")
    print(f"assets:  {assets}")
    required = {
        "libshroot.so",
        "libshroot_guest_image.so",
        "libshroot_guest_supervisor.so",
        "libshroot_guest_bootstrap.so",
        "libproot.so",
        "libproot_loader.so",
        "libbusybox.so",
    }
    missing = required - set(staged)
    if missing:
        raise SystemExit(f"missing staged binaries: {sorted(missing)}")
    print("fetch_native_libs: OK")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except SystemExit:
        raise
    except Exception as exc:  # noqa: BLE001 - last line must name the failure
        import traceback

        traceback.print_exc()
        print(f"FATAL: {type(exc).__name__}: {exc}", file=sys.stderr)
        sys.exit(1)
