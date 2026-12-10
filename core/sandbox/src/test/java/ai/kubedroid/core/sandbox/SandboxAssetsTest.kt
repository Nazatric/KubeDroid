package ai.kubedroid.core.sandbox

import org.junit.Assert.assertTrue
import org.junit.Test

class SandboxAssetsTest {

    @Test
    fun `every remote asset is https and sha256-pinned`() {
        val assets = listOf(SandboxAssets.UBUNTU_ROOTFS)
        for (asset in assets) {
            assertTrue("url not https: ${asset.url}", asset.url.startsWith("https://"))
            assertTrue(
                "${asset.fileName} sha256 is not lowercase hex: ${asset.sha256}",
                Regex("^[0-9a-f]{64}$").matches(asset.sha256),
            )
            assertTrue(asset.fileName.endsWith(".tar.gz"))
        }
    }

    @Test
    fun `agent versions are exact pins`() {
        assertTrue(SandboxAssets.OPENCODE_VERSION.matches(Regex("^\\d+\\.\\d+\\.\\d+$")))
        assertTrue(SandboxAssets.CLAUDE_CODE_VERSION.matches(Regex("^\\d+\\.\\d+\\.\\d+$")))
        assertTrue(SandboxAssets.UNSLOP_VERSION.matches(Regex("^\\d+\\.\\d+\\.\\d+$")))
    }

    @Test
    fun `core toolset covers the bootstrap self-test commands`() {
        val required = listOf("nodejs", "npm", "python3", "git", "ripgrep", "curl", "jq", "xvfb", "openbox")
        for (pkg in required) {
            assertTrue("missing $pkg", SandboxAssets.CORE_PACKAGES.contains(pkg))
        }
        assertTrue(SandboxAssets.CORE_PACKAGES.contains(SandboxAssets.BUILD_PACKAGES).not())
    }
}
