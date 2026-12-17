#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT="$ROOT/app/src/main/jniLibs/arm64-v8a"
NOTICE_OUT="$ROOT/app/src/main/assets/third-party"
WORK="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/kubedroid-proot-v5.3.0"
TAG="v5.3.0"
SOURCE_SHA256="7a6438129520d6ee69b271b878dcd00fca2cdf18dbb64826b46a86056c5b3420"
RELEASE_ASSET="proot-v5.3.0-aarch64-static"
RELEASE_SIZE="1479432"
RELEASE_SHA256="fa10b1a7818c2f5b1dcb5834450570c368c9ecf66d31521509621b95c4538a45"
SHROOT_TAG="v1.2.0"
SHROOT_BUNDLE="shroot-1.2.0-android-aarch64.tar.gz"
SHROOT_SIZE="5506753"
SHROOT_SHA256="75678a85fe401648c1b496cd541c62354a3c1634a0f2b879c8370d97ba38c571"
mkdir -p "$OUT" "$WORK"
rm -rf "$NOTICE_OUT/proot" "$NOTICE_OUT/shroot"
mkdir -p "$NOTICE_OUT/proot" "$NOTICE_OUT/shroot"
find "$OUT" -maxdepth 1 -type f -name 'lib*.so*' -delete

command -v curl >/dev/null || { echo "curl is required" >&2; exit 1; }
command -v readelf >/dev/null || { echo "readelf is required" >&2; exit 1; }
command -v file >/dev/null || { echo "file is required" >&2; exit 1; }

archive="$WORK/proot.tar.gz"
curl --fail --location --retry 4 --retry-all-errors \
  "https://codeload.github.com/proot-me/proot/tar.gz/refs/tags/$TAG" -o "$archive"
echo "$SOURCE_SHA256  $archive" | sha256sum --check --status || {
  echo "Pinned PRoot source checksum did not match" >&2
  exit 1
}
rm -rf "$WORK/source"
mkdir -p "$WORK/source"
tar -xzf "$archive" --strip-components=1 -C "$WORK/source"
test -f "$WORK/source/COPYING" || { echo "Pinned PRoot source is missing its license" >&2; exit 1; }
cp "$WORK/source/COPYING" "$NOTICE_OUT/proot/COPYING"

api="$WORK/release.json"
curl --fail --silent --show-error --location \
  "https://api.github.com/repos/proot-me/proot/releases/tags/$TAG" -o "$api"
python3 - "$api" "$RELEASE_ASSET" "$RELEASE_SIZE" <<'PY'
import json, sys
release = json.load(open(sys.argv[1], encoding="utf-8"))
assets = {asset["name"]: asset for asset in release.get("assets", [])}
asset = assets.get(sys.argv[2])
if not asset or int(asset["size"]) != int(sys.argv[3]):
    raise SystemExit("The pinned official ARM64 PRoot release asset changed")
PY
binary="$WORK/$RELEASE_ASSET"
curl --fail --location --retry 4 --retry-all-errors \
  "https://github.com/proot-me/proot/releases/download/$TAG/$RELEASE_ASSET" -o "$binary"
test "$(wc -c < "$binary" | tr -d ' ')" = "$RELEASE_SIZE" || {
  echo "The PRoot download was incomplete" >&2
  exit 1
}
printf '%s  %s\n' "$RELEASE_SHA256" "$binary" | sha256sum --check --status || {
  echo "The pinned PRoot ARM64 release checksum did not match" >&2
  exit 1
}

ndk="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [[ -z "$ndk" ]]; then
  sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  if [[ -z "$sdk" ]]; then
    echo "Android SDK was not found" >&2
    exit 1
  fi
  ndk="$(find "$sdk/ndk" -mindepth 1 -maxdepth 1 -type d -print 2>/dev/null | sort -V | tail -n 1)"
fi
test -n "$ndk" && test -d "$ndk" || { echo "Android NDK was not found" >&2; exit 1; }
host_tag="linux-x86_64"
toolchain="$ndk/toolchains/llvm/prebuilt/$host_tag/bin"
cc="$toolchain/aarch64-linux-android26-clang"
strip="$toolchain/llvm-strip"
test -x "$cc" || { echo "Android ARM64 compiler was not found" >&2; exit 1; }

# The upstream loader is a freestanding helper. Build it with the same pinned PRoot source.
make -C "$WORK/source/src" clean >/dev/null
make -C "$WORK/source/src" loader.elf \
  CC="$cc" LD="$cc -Wl,-z,max-page-size=16384" STRIP="$strip" \
  CFLAGS="-O2 -fPIC -ffreestanding" V=1
cp "$WORK/source/src/loader.elf" "$OUT/libproot_loader.so"
cp "$binary" "$OUT/libproot.so"
chmod 0755 "$OUT/libproot.so" "$OUT/libproot_loader.so"

# Shroot publishes a checksummed Android ARM64 runtime bundle. Its helper .so files
# are intentionally executable processes; they are not loaded into ART.
shroot_archive="$WORK/$SHROOT_BUNDLE"
shroot_checksum="$WORK/$SHROOT_BUNDLE.sha256"
shroot_url="https://github.com/mekhontsev/shroot/releases/download/$SHROOT_TAG"
curl --fail --location --retry 4 --retry-all-errors \
  "https://api.github.com/repos/mekhontsev/shroot/releases/tags/$SHROOT_TAG" -o "$WORK/shroot-release.json"
python3 - "$WORK/shroot-release.json" "$SHROOT_BUNDLE" "$SHROOT_SIZE" "$SHROOT_SHA256" <<'PY'
import json, sys
release = json.load(open(sys.argv[1], encoding="utf-8"))
assets = {asset["name"]: asset for asset in release.get("assets", [])}
asset = assets.get(sys.argv[2])
if release.get("tag_name") != "v1.2.0" or not asset:
    raise SystemExit("Pinned Shroot Android release metadata is missing")
if int(asset["size"]) != int(sys.argv[3]) or asset.get("digest") != "sha256:" + sys.argv[4]:
    raise SystemExit("Pinned Shroot Android release metadata changed")
PY
curl --fail --location --retry 4 --retry-all-errors "$shroot_url/$SHROOT_BUNDLE" -o "$shroot_archive"
curl --fail --location --retry 4 --retry-all-errors "$shroot_url/$SHROOT_BUNDLE.sha256" -o "$shroot_checksum"
printf '%s  %s\n' "$SHROOT_SHA256" "$shroot_archive" | sha256sum --check --status || {
  echo "Pinned Shroot Android bundle checksum did not match" >&2
  exit 1
}
grep -F "$SHROOT_SHA256" "$shroot_checksum" >/dev/null || {
  echo "Shroot's published checksum file did not match the pinned release" >&2
  exit 1
}
python3 - "$shroot_archive" <<'PY'
import pathlib, sys, tarfile
with tarfile.open(sys.argv[1], "r:gz") as archive:
    for item in archive.getmembers():
        path = pathlib.PurePosixPath(item.name)
        if path.is_absolute() or ".." in path.parts:
            raise SystemExit("Unsafe path in official Shroot release archive")
PY
shroot_root="$WORK/shroot-package"
rm -rf "$shroot_root"
mkdir -p "$shroot_root"
tar -xzf "$shroot_archive" --strip-components=1 --no-same-owner -C "$shroot_root"
python3 - "$shroot_root/libexec/shroot/runtime.json" <<'PYMETA'
import json, pathlib, sys
metadata = json.loads(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"))
expected = {"image", "run", "supervisor", "bootstrap", "service"}
if metadata.get("format") != 1 or metadata.get("system") != "Android" or metadata.get("version") != "1.2.0":
    raise SystemExit("Shroot bundle is not the expected Android runtime format")
if metadata.get("architecture", "").lower() not in {"aarch64", "arm64"}:
    raise SystemExit("Shroot bundle is not ARM64")
if metadata.get("minimumKernel") != "5.15" or metadata.get("testHooks") is not False:
    raise SystemExit("Shroot bundle has unexpected kernel or test-hook metadata")
helpers = metadata.get("helpers", {})
if set(helpers) != expected or len(set(helpers.values())) != len(expected):
    raise SystemExit("Shroot bundle helper metadata is incomplete")
for role, filename in helpers.items():
    if filename != f"libshroot_guest_{role}.so":
        raise SystemExit("Unexpected Shroot helper filename")
PYMETA
test -x "$shroot_root/bin/shroot"
test -f "$shroot_root/lib/libshroot.so" || { echo "Shroot release is missing libshroot.so" >&2; exit 1; }
cp "$shroot_root/bin/shroot" "$OUT/libshroot_cli.so"
cp "$shroot_root/lib/libshroot.so" "$OUT/libshroot.so"
for runtime_library in "$shroot_root"/lib/lib*.so*; do
  test -f "$runtime_library" || continue
  cp "$runtime_library" "$OUT/$(basename "$runtime_library")"
done
test -f "$shroot_root/share/doc/shroot/LICENSE" || { echo "Shroot release is missing its license" >&2; exit 1; }
cp "$shroot_root/share/doc/shroot/LICENSE" "$NOTICE_OUT/shroot/LICENSE"
test -d "$shroot_root/share/doc/shroot/licenses" || { echo "Shroot release is missing dependency licenses" >&2; exit 1; }
cp -R "$shroot_root/share/doc/shroot/licenses" "$NOTICE_OUT/shroot/licenses"
for helper in image run supervisor bootstrap service; do
  source_file="$shroot_root/libexec/shroot/libshroot_guest_${helper}.so"
  test -f "$source_file" || { echo "Shroot release is missing $helper" >&2; exit 1; }
  cp "$source_file" "$OUT/libshroot_guest_${helper}.so"
done
chmod 0755 "$OUT"/libshroot*.so

verify_arm64_elf() {
  local path="$1"
  local description
  description="$(file -b "$path")"
  [[ "$description" == *"ELF 64-bit LSB"* && "$description" == *"ARM aarch64"* ]] || {
    echo "Not an ARM64 ELF binary: $path ($description)" >&2
    exit 1
  }
  readelf -h "$path" | grep -Eq 'Machine:[[:space:]]+AArch64' || {
    echo "ELF machine check failed: $path" >&2
    exit 1
  }
  python3 - "$path" "$OUT" <<'PYDEPS'
import os, re, subprocess, sys
path, directory = sys.argv[1:]
text = subprocess.check_output(["readelf", "-d", path], text=True, stderr=subprocess.DEVNULL)
needed = re.findall(r"Shared library: \[(.*?)\]", text)
system = {"libc.so", "libm.so", "libdl.so", "libpthread.so", "librt.so", "libgcc_s.so", "liblog.so", "libandroid.so", "libz.so", "libstdc++.so", "libc++_shared.so"}
missing = [name for name in needed if name not in system and not os.path.isfile(os.path.join(directory, name))]
if missing:
    raise SystemExit(f"Unstaged runtime dependencies for {path}: {', '.join(missing)}")
PYDEPS
  readelf -lW "$path" | python3 -c 'import re,sys; rows=[int(value,16) for value in re.findall(r"^\s*LOAD\s+.*?\s+(0x[0-9a-fA-F]+)\s*$",sys.stdin.read(),re.M)]; sys.exit(0 if rows and min(rows)>=16384 else 1)' || {
    echo "ELF load segments are not aligned for 16 KB pages: $path" >&2
    exit 1
  }
}
for binary_path in "$OUT"/lib*.so*; do
  verify_arm64_elf "$binary_path"
done

printf 'Prepared verified ARM64 PRoot and Shroot files in %s\n' "$OUT"
