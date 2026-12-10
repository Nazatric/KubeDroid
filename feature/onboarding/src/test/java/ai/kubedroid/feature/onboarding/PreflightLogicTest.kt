package ai.kubedroid.feature.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreflightLogicTest {

    private fun facts(release: String = "6.8.0-android15") = SystemFacts(
        kernelName = "Linux",
        kernelRelease = release,
        machine = "aarch64",
        abis = listOf("arm64-v8a", "armeabi-v7a", "armeabi"),
        androidRelease = "16",
        sdkInt = 36,
        cores = 8,
        totalBytes = 128L * 1024 * 1024 * 1024,
        freeBytes = 40L * 1024 * 1024 * 1024,
        appVersionName = "0.1.0",
        appVersionCode = 1L,
        uptimeMs = 90_000L,
    )

    private fun granted() = mapOf(
        PermissionKind.NOTIFICATIONS to Grant.GRANTED,
        PermissionKind.BATTERY_OPTIMIZATION to Grant.GRANTED,
        PermissionKind.OVERLAY to Grant.GRANTED,
    )

    @Test
    fun rows_coverEveryReportedFact() {
        val rows = PreflightLogic.rows(facts())
        val labels = rows.map { it.label }
        assertEquals(
            listOf(
                "Kernel", "Architecture", "Android", "CPU cores",
                "Storage", "App", "Uptime",
            ),
            labels,
        )
        val kernel = rows.first { it.label == "Kernel" }
        assertEquals("Linux 6.8.0-android15", kernel.value)
        val arch = rows.first { it.label == "Architecture" }
        assertEquals("arm64-v8a, armeabi-v7a, armeabi", arch.value)
        val storage = rows.first { it.label == "Storage" }
        assertTrue(storage.value.contains("free of"))
        val uptime = rows.first { it.label == "Uptime" }
        assertEquals("1m 30s", uptime.value)
    }

    @Test
    fun verdict_isReadyOnlyWhenRequiredPermissionsAreGranted() {
        val ready = PreflightLogic.verdict(granted(), "6.8.0-android15")
        assertTrue(ready.ready)
        assertTrue(ready.missingLabels.isEmpty())
        assertTrue(ready.engineNote.contains("Shroot"))
        assertTrue(ready.overlayGranted)

        val missingNotifications = granted() + mapOf(
            PermissionKind.NOTIFICATIONS to Grant.DENIED,
        )
        val notReady = PreflightLogic.verdict(missingNotifications, "6.8.0-android15")
        assertFalse(notReady.ready)
        assertEquals(listOf("status notifications"), notReady.missingLabels)
    }

    @Test
    fun verdict_reportsTheKernelFallback() {
        val verdict = PreflightLogic.verdict(granted(), "4.19.191-perf")
        assertTrue(verdict.ready)
        assertTrue(verdict.engineNote.contains("PRoot"))
        assertTrue(verdict.engineNote.contains("below 5.15"))
    }
}
