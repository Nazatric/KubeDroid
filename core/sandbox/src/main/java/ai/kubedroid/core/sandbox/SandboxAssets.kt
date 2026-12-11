package ai.kubedroid.core.sandbox

/**
 * Every remote byte the bootstrapper pulls is pinned here: URL + SHA-256,
 * plus the exact agent tool versions installed inside the container.
 * Values were recorded in docs/RESEARCH.md §M2 from upstream release
 * metadata; changing any of them requires updating the pin deliberately.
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

    /** OpenCode CLI, installed globally in the container at this exact version. */
    const val OPENCODE_VERSION = "2.5.1"

    /** Claude Code CLI, installed globally in the container at this exact version. */
    const val CLAUDE_CODE_VERSION = "2.1.341"

    /** unslop-anything skill pre-seeded at /root/.sandbox-shared/skills. */
    const val UNSLOP_VERSION = "3.5.0"

    /** Shared skill directory inside the guest (pre-seeded once, linked twice). */
    const val SKILL_DIR = "/root/.sandbox-shared/skills/unslop-anything"

    const val SKILL_RELATIVE_PATH = "$SKILL_DIR/SKILL.md"

    /** apt packages for the core runtime; openjdk is the toggleable build pack. */
    val CORE_PACKAGES = listOf(
        "nodejs", "npm", "python3", "git", "ripgrep", "curl", "jq",
        "xvfb", "openbox", "xdotool", "scrot", "ca-certificates",
        // M4: `convert` resizes MCP screenshots; `zstd` writes snapshots.
        "imagemagick", "zstd",
    )

    const val BUILD_PACKAGES = "openjdk-17-jdk"
}
