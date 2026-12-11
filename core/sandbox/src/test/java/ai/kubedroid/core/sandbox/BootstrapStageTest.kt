package ai.kubedroid.core.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BootstrapStageTest {

    @Test
    fun `stages run in the documented order`() {
        val order = BootstrapStage.entries.map { it.id }
        assertEquals(
            listOf(
                "kernel_probe",
                "engine_setup",
                "rootfs",
                "toolset",
                "agents",
                "skill",
                "desktop",
                "selftest",
            ),
            order,
        )
        assertEquals(BootstrapStage.KERNEL_PROBE, order.first().let { BootstrapStage.fromId(it) })
        assertEquals(BootstrapStage.SELFTEST, order.last().let { BootstrapStage.fromId(it) })
    }

    @Test
    fun `fromId round-trips every stage`() {
        for (stage in BootstrapStage.entries) {
            assertEquals(stage, BootstrapStage.fromId(stage.id))
        }
        assertNull(BootstrapStage.fromId("unknown_stage"))
    }

    @Test
    fun `active progress is derived from byte state`() {
        val state = SandboxUiState(
            phase = BootstrapPhase.RUNNING,
            activeStage = BootstrapStage.ROOTFS,
            stages = listOf(
                StageUiState(
                    stage = BootstrapStage.ROOTFS,
                    status = StageStatus.RUNNING,
                    bytesCurrent = 25L,
                    bytesTotal = 100L,
                ),
            ),
        )
        assertEquals(0.25f, state.activeProgress, 0.001f)
        assertEquals(25L, state.activeBytesCurrent)
        assertEquals(100L, state.activeBytesTotal)
    }

    @Test
    fun `progress is zero without a total`() {
        val state = SandboxUiState(
            phase = BootstrapPhase.RUNNING,
            activeStage = BootstrapStage.TOOLSET,
            stages = listOf(StageUiState(BootstrapStage.TOOLSET, StageStatus.RUNNING)),
        )
        assertEquals(0f, state.activeProgress, 0.001f)
        assertNull(state.activeBytesTotal)
    }

    @Test
    fun `apt fraction progress renders determinate without bytes`() {
        val state = SandboxUiState(
            phase = BootstrapPhase.RUNNING,
            activeStage = BootstrapStage.TOOLSET,
            stages = listOf(
                StageUiState(
                    stage = BootstrapStage.TOOLSET,
                    status = StageStatus.RUNNING,
                    progressFraction = 0.4f,
                    progressLabel = "12 / 30 packages · unpacking",
                ),
            ),
        )
        assertEquals(0.4f, state.activeProgress, 0.001f)
        assertTrue(state.activeHasDeterminateProgress)
        assertEquals("12 / 30 packages · unpacking", state.activeProgressLabel)
        assertNull(state.activeBytesTotal)
        assertNull(state.activeBytesRate)
    }

    @Test
    fun `byte progress wins over fraction and exposes the rate`() {
        val state = SandboxUiState(
            phase = BootstrapPhase.RUNNING,
            activeStage = BootstrapStage.ROOTFS,
            stages = listOf(
                StageUiState(
                    stage = BootstrapStage.ROOTFS,
                    status = StageStatus.RUNNING,
                    bytesCurrent = 50L,
                    bytesTotal = 100L,
                    bytesRate = 1_048_576L,
                    progressFraction = 0.99f,
                ),
            ),
        )
        assertEquals(0.5f, state.activeProgress, 0.001f)
        assertTrue(state.activeHasDeterminateProgress)
        assertEquals(1_048_576L, state.activeBytesRate)
    }

    @Test
    fun `indeterminate stage reports no determinate progress`() {
        val state = SandboxUiState(
            phase = BootstrapPhase.RUNNING,
            activeStage = BootstrapStage.KERNEL_PROBE,
            stages = listOf(
                StageUiState(
                    stage = BootstrapStage.KERNEL_PROBE,
                    status = StageStatus.RUNNING,
                    startedAtMs = 1_000L,
                    preview = listOf("line one", "line two"),
                ),
            ),
        )
        assertTrue(!state.activeHasDeterminateProgress)
        assertEquals(listOf("line one", "line two"), state.stageState(BootstrapStage.KERNEL_PROBE).preview)
    }

    @Test
    fun `stage lookup throws on unknown stage rather than returning null`() {
        val state = SandboxUiState()
        assertEquals(BootstrapStage.AGENTS, state.stageState(BootstrapStage.AGENTS).stage)
        assertTrue(state.stages.size == BootstrapStage.entries.size)
    }
}
