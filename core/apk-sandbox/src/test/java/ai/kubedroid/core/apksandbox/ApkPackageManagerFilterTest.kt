package ai.kubedroid.core.apksandbox

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device report: `top.niunaijun.blackbox.BlackBoxCore` (BlackBox's own
 * framework/stub) still listed under Installed Sandbox APKs. The root
 * filter lives in [ApkPackageManager.isUserInstalled] — the Settings UI
 * and the `apk_*` MCP tools both read it.
 */
class ApkPackageManagerFilterTest {

    private val host = "ai.kubedroid.app"

    @Test
    fun `framework stub variants and host app are hidden`() {
        val stubs = listOf(
            "top.niunaijun.blackbox.BlackBoxCore",
            "top.niunaijun.blackbox",
            "top.niunaijun.blackbox.blackboxcore",
            "top.niunaijun.blackbox.proxy.ProxyActivity",
            "TOP.NIUNAIJUN.BLACKBOX.CORE",
            host,
            "",
        )
        stubs.forEach { name ->
            assertFalse("$name must be hidden", ApkPackageManager.isUserInstalled(name, host))
        }
    }

    @Test
    fun `real user-installed sandboxed apks stay visible`() {
        val real = listOf(
            "com.example.calculator",
            "org.mozilla.firefox",
            "top.niunaijun.blackboxx.app", // boundary look-alike
            "top.niunaijun.blackboxextra", // boundary look-alike
        )
        real.forEach { name ->
            assertTrue("$name must stay visible", ApkPackageManager.isUserInstalled(name, host))
        }
    }

    @Test
    fun `blackboxcore label is hidden even under another package name`() {
        assertFalse(
            ApkPackageManager.isUserInstalled("com.something.else", host, label = "BlackBoxCore"),
        )
        assertTrue(
            ApkPackageManager.isUserInstalled("com.something.else", host, label = "Something"),
        )
    }
}
