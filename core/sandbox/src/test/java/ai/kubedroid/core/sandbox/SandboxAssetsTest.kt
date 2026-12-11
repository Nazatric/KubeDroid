package ai.kubedroid.core.sandbox

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SandboxAssetsTest {

    private val allAssets = listOf(
        SandboxAssets.UBUNTU_ROOTFS,
        SandboxAssets.NODE_ASSET,
        SandboxAssets.OPENCODE_ASSET,
        SandboxAssets.CLAUDE_ASSET,
    )

    @Test
    fun `every remote asset is https and sha256-pinned`() {
        for (asset in allAssets) {
            assertTrue("url not https: ${asset.url}", asset.url.startsWith("https://"))
            assertTrue(
                "${asset.fileName} sha256 is not lowercase hex: ${asset.sha256}",
                Regex("^[0-9a-f]{64}$").matches(asset.sha256),
            )
        }
    }

    @Test
    fun `archive assets are tarballs and the claude binary keeps its platform name`() {
        assertTrue(SandboxAssets.UBUNTU_ROOTFS.fileName.endsWith(".tar.gz"))
        assertTrue(SandboxAssets.NODE_ASSET.fileName.endsWith(".tar.gz"))
        assertTrue(SandboxAssets.OPENCODE_ASSET.fileName.endsWith(".tar.gz"))
        assertTrue(SandboxAssets.CLAUDE_ASSET.fileName.startsWith("claude-linux-arm64"))
    }

    @Test
    fun `node asset is the official v22 linux-arm64 tarball`() {
        assertTrue(SandboxAssets.NODE_ASSET.fileName.startsWith("node-v${SandboxAssets.NODE_VERSION}-linux-arm64"))
        assertTrue(SandboxAssets.NODE_ASSET.url.contains("nodejs.org/dist/"))
        assertTrue(SandboxAssets.NODE_VERSION.startsWith("22."))
    }

    @Test
    fun `agent assets point at their official release channels`() {
        assertTrue(SandboxAssets.OPENCODE_ASSET.url.contains("github.com/anomalyco/opencode/releases"))
        assertTrue(SandboxAssets.OPENCODE_ASSET.fileName.contains("linux-arm64"))
        assertTrue(SandboxAssets.CLAUDE_ASSET.url.contains("downloads.claude.ai/claude-code-releases/"))
        assertTrue(SandboxAssets.CLAUDE_ASSET.url.contains("linux-arm64/claude"))
    }

    @Test
    fun `agent versions are exact pins`() {
        assertTrue(SandboxAssets.OPENCODE_VERSION.matches(Regex("^\\d+\\.\\d+\\.\\d+$")))
        assertTrue(SandboxAssets.CLAUDE_CODE_VERSION.matches(Regex("^\\d+\\.\\d+\\.\\d+$")))
        assertTrue(SandboxAssets.UNSLOP_VERSION.matches(Regex("^\\d+\\.\\d+\\.\\d+$")))
    }

    @Test
    fun `core toolset covers the bootstrap self-test commands without apt bloat`() {
        val required = listOf(
            "python3", "git", "ripgrep", "curl", "jq",
            "xvfb", "openbox", "xdotool", "scrot", "ca-certificates", "zstd",
        )
        for (pkg in required) {
            assertTrue("missing $pkg", SandboxAssets.CORE_PACKAGES.contains(pkg))
        }
        // M4.5 hotfix: these pulled hundreds of recommends-heavy debs on
        // device — node ships as NODE_ASSET, screenshots use scrot.
        for (bloat in listOf("nodejs", "npm", "imagemagick")) {
            assertFalse("$bloat must not return to the apt set", SandboxAssets.CORE_PACKAGES.contains(bloat))
        }
        assertTrue(SandboxAssets.CORE_PACKAGES.contains(SandboxAssets.BUILD_PACKAGES).not())
    }
}
