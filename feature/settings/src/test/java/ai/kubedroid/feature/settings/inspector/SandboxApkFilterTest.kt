package ai.kubedroid.feature.settings.inspector

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SandboxApkFilterTest {

    @Test
    fun `blackbox framework stub is hidden`() {
        // Device report: the Tools & Storage list showed the internal
        // virtualization stub with no useful actions.
        assertFalse(SandboxApkFilter.visible("top.niunaijun.blackbox.BlackBoxCore", "ai.kubedroid.app"))
        assertFalse(SandboxApkFilter.visible("top.niunaijun.blackbox", "ai.kubedroid.app"))
        assertFalse(SandboxApkFilter.visible("top.niunaijun.blackbox.service.Stub", "ai.kubedroid.app"))
    }

    @Test
    fun `host app is hidden`() {
        assertFalse(SandboxApkFilter.visible("ai.kubedroid.app", "ai.kubedroid.app"))
    }

    @Test
    fun `real sandboxed apks stay visible with their actions`() {
        assertTrue(SandboxApkFilter.visible("com.example.notes", "ai.kubedroid.app"))
        assertTrue(SandboxApkFilter.visible("org.mozilla.firefox", "ai.kubedroid.app"))
        // A lookalike prefix must not hide unrelated packages.
        assertTrue(SandboxApkFilter.visible("top.niunaijun.blackboxx.app", "ai.kubedroid.app"))
    }
}
