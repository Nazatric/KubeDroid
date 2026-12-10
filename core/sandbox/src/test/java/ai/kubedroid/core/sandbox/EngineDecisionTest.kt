package ai.kubedroid.core.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineDecisionTest {

    private fun facts(
        kernel: EngineChoice = EngineChoice.SHROOT,
        cliPresent: Boolean = true,
        cliRuns: Boolean = true,
        prootPresent: Boolean = true,
        prootLoaderPresent: Boolean = true,
        busyboxPresent: Boolean = true,
    ) = EngineProbeFacts(
        kernel = kernel,
        shrootCliPresent = cliPresent,
        shrootCliRuns = cliRuns,
        shrootCliOutput = if (cliRuns) "shroot 1.2.0" else "exec failed",
        prootPresent = prootPresent,
        prootLoaderPresent = prootLoaderPresent,
        busyboxPresent = busyboxPresent,
    )

    @Test
    fun `kernel at or above 5_15 with working binaries selects shroot`() {
        assertEquals(EngineDecision.SHROOT, decideEngine(facts()))
    }

    @Test
    fun `kernel below floor selects proot when proot binaries exist`() {
        assertEquals(
            EngineDecision.PROOT,
            decideEngine(facts(kernel = EngineChoice.PROOT)),
        )
    }

    @Test
    fun `shroot cli failure falls back to proot`() {
        assertEquals(
            EngineDecision.PROOT,
            decideEngine(facts(cliRuns = false)),
        )
    }

    @Test
    fun `missing proot loader with broken shroot yields none`() {
        assertEquals(
            EngineDecision.NONE,
            decideEngine(facts(cliRuns = false, prootLoaderPresent = false)),
        )
    }

    @Test
    fun `missing busybox blocks both engines`() {
        assertEquals(
            EngineDecision.NONE,
            decideEngine(facts(busyboxPresent = false)),
        )
    }

    @Test
    fun `none decision carries technical reasons`() {
        val reasons = engineMissingReasons(facts(cliRuns = false, prootLoaderPresent = false))
        assertTrue(reasons.any { it.contains("libproot_loader.so") })
        assertTrue(reasons.any { it.contains("libshroot.so --version failed") })
        assertTrue(reasons.isNotEmpty())
    }

    @Test
    fun `kernel version parse feeds the floor check`() {
        assertEquals(EngineChoice.SHROOT, KernelSupport.engineFor("5.15.0-1024-gki"))
        assertEquals(EngineChoice.SHROOT, KernelSupport.engineFor("6.8.0-android15"))
        assertEquals(EngineChoice.PROOT, KernelSupport.engineFor("5.4.0-190-generic"))
        assertEquals(EngineChoice.PROOT, KernelSupport.engineFor("not-a-kernel"))
    }
}
