# Third-party notices

KubeDroid is MIT-licensed. These separately executed runtime tools are not linked into the app process; their upstream licenses remain with those tools.

## PRoot

- Source: <https://github.com/proot-me/proot>
- Pinned release: `v5.3.0`; the ARM64 static release asset is fetched by `scripts/prepare-runtime-binaries.sh` and checked against its pinned SHA-256, GitHub release metadata, ELF machine type, executable packaging, and 16 KB load-segment alignment.
- License: GNU General Public License v2.0 or (at your option) any later version. See the upstream `COPYING` file.
- The PRoot loader is built from the same pinned source archive. The source archive SHA-256 is pinned in the preparation script.

## Shroot

- Source: <https://github.com/mekhontsev/shroot>
- Pinned release: `v1.2.0`, Android ARM64 bundle; SHA-256 and runtime metadata (Android, ARM64, minimum kernel 5.15, production helpers) are verified by `scripts/prepare-runtime-binaries.sh` before the CLI, shared library, and executable helpers are staged for APK packaging.
- License: GNU General Public License v3.0; see the upstream `LICENSE` and embedded dependency notices.
- The Shroot CLI and helper executables run as OS processes. KubeDroid does not link Shroot into its app process. The runtime uses Shroot only when its Android ARM64 launcher is packaged and the detected kernel is 5.15 or newer.

## Apache Commons Compress

- Maven coordinate: `org.apache.commons:commons-compress:1.27.1`
- License: Apache License 2.0.
- Project: <https://commons.apache.org/proper/commons-compress/>
