package ai.kubedroid.core.sandbox

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1.5 (device video_2 01:07): Start Desktop must never look like a
 * no-op — `ensureDesktop()` returns a Result whose failure text says
 * exactly why the desktop could not start. The very existence of
 * `result.isFailure` here (and in LivePreviewSheet) pins the signature:
 * reverting to a silent `Unit` breaks compilation of this test and the
 * sheet. The bootstrap-phase guards live in
 * BootstrapPipeline.ensureRuntimeSession (Result too).
 */
class DesktopStartResultTest {

    @Test
    fun `ensureDesktop without an initialized runtime fails with a reason`() = runTest {
        // The unit JVM never initializes the runtime — the guard path.
        val result = SandboxRuntime.ensureDesktop()
        assertTrue("must be a Result, never a silent Unit", result.isFailure)
        val message = result.exceptionOrNull()?.message ?: ""
        assertTrue(
            "failure must name the reason, got: $message",
            message.contains("not initialized"),
        )
    }
}
