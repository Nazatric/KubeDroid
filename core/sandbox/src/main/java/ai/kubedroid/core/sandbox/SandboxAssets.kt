package ai.kubedroid.core.sandbox

/**
 * Every remote byte the bootstrapper pulls is pinned here: URL + SHA-256,
 * plus the exact agent tool versions installed inside the container.
 * Values were recorded in docs/RESEARCH.md §M2/§M4.5 from upstream release
 * metadata; changing any of them requires updating the pin deliberately.
 *
 * M4.5 (real-device hotfix): apt no longer ships nodejs/npm/imagemagick —
 * Node arrives as the official Node 22 LTS tarball and the agent CLIs are
 * standalone native binaries, all downloaded host-side with byte progress
 * and SHA-256 verification, then installed in-container.
 */
object SandboxAssets {

    data class PinnedAsset(val fileName: String, val url: String, val sha256: String)

    /**
     * Ubuntu 24.04.5 minimal rootfs for arm64 (pinned in two independent
     * builds). The engine binaries themselves never download: the Shroot
     * CLI + helpers and PRoot + loader + busybox ship inside the APK's
     * nativeLibraryDir via scripts/fetch_native_libs.py.
     */
    val UBUNTU_ROOTFS = PinnedAsset(
        fileName = "ubuntu-base-24.04.5-base-arm64.tar.gz",
        url = "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-arm64.tar.gz",
        sha256 = "a91d5a93010193712d346d761372b7c9db6dfcf093893161c64ca107f05914f2",
    )

    /**
     * Node.js 22 LTS official linux-arm64 tarball (pin recorded from
     * nodejs.org/dist/latest-v22.x/SHASUMS256.txt). Extracted into the
     * container's /usr/local — node, npm and npx ship in one archive,
     * replacing Ubuntu's ancient nodejs/npm debs.
     */
    val NODE_ASSET = PinnedAsset(
        fileName = "node-v22.24.0-linux-arm64.tar.gz",
        url = "https://nodejs.org/dist/v22.24.0/node-v22.24.0-linux-arm64.tar.gz",
        sha256 = "c43161714546e5d65752727747aa2cec49248b03429bc26d406a8c1b097cee85",
    )
    const val NODE_VERSION = "22.24.0"

    /** OpenCode CLI version, installed as the official standalone binary. */
    const val OPENCODE_VERSION = "2.5.1"

    /**
     * OpenCode official standalone release asset (anomalyco/opencode
     * v2.5.1; SHA-256 pinned from release metadata, size 132,082,464 B —
     * verified on device at M4.5). The GitHub tarball extracts `./opencode`
     * at the archive ROOT (device-observed; npm-style archives nest
     * `package/bin/opencode` instead) — installation resolves the layout
     * dynamically, never from a hardcoded path (see BootstrapScripts).
     */
    val OPENCODE_ASSET = PinnedAsset(
        fileName = "opencode-linux-arm64.tar.gz",
        url = "https://github.com/anomalyco/opencode/releases/download/v2.5.1/opencode-linux-arm64.tar.gz",
        sha256 = "6afc1b953127381518082622e338aec53d4f11f4840d99c3123e3b8845f23372",
    )

    /** Claude Code CLI version, installed as the official native binary. */
    const val CLAUDE_CODE_VERSION = "2.1.345"

    /**
     * Claude Code official native linux-arm64 binary. URL scheme and
     * checksum source verified live against https://claude.ai/install.sh
     * (bootstrap.sh): version + manifest.json over downloads.claude.ai;
     * the SHA-256 below is the manifest's `platforms["linux-arm64"]`
     * checksum for 2.1.345 — the same value install.sh verifies.
     */
    val CLAUDE_ASSET = PinnedAsset(
        fileName = "claude-linux-arm64",
        url = "https://downloads.claude.ai/claude-code-releases/2.1.345/linux-arm64/claude",
        sha256 = "15c947b38f057fae24a172a02f236e5d08dab8377f2c7b152c41905f59975ac1",
    )

    /** unslop-anything skill pre-seeded at /root/.sandbox-shared/skills. */
    const val UNSLOP_VERSION = "3.5.0"

    /**
     * Shared skill directory inside the guest (pre-seeded once, linked to
     * ~/.agents/skills, ~/.config/opencode/skills and ~/.claude/skills).
     */
    const val SKILL_DIR = "/root/.sandbox-shared/skills/unslop-anything"

    const val SKILL_RELATIVE_PATH = "$SKILL_DIR/SKILL.md"

    /**
     * apt packages for the core runtime; openjdk is the toggleable build pack.
     * M4.5: dropped `nodejs`/`npm` (Node 22 tarball instead) and
     * `imagemagick` (scrot captures; the MCP host downscales in Kotlin) —
     * those two pulled hundreds of recommends-heavy debs on device.
     */
    val CORE_PACKAGES = listOf(
        "python3", "git", "ripgrep", "curl", "jq",
        "xvfb", "openbox", "xdotool", "scrot", "ca-certificates",
        // xsetroot paints the #14161B desktop backdrop (device: pure
        // black root when this was missing from the minimal rootfs).
        "x11-xserver-utils",
        // M4: `zstd` writes snapshots; screenshots run through scrot.
        "zstd",
        // Device report item 3: a REAL desktop — tint2 taskbar,
        // pcmanfm desktop icons, lxterminal, feh wallpaper, dbus session
        // bus, fonts, window/copy helpers, plus the networking/userland
        // set the report asked to verify (wget/sudo/iproute2/net-tools,
        // pip for guest tooling).
        "tint2", "pcmanfm", "lxterminal", "feh", "dbus-x11",
        "fonts-dejavu-core", "wmctrl", "xclip",
        "wget", "sudo", "iproute2", "net-tools", "python3-pip",
    )

    const val BUILD_PACKAGES = "openjdk-17-jdk"
}
