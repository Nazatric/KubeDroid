package ai.kubedroid.core.apksandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectatorStateTest {

    @Test
    fun `starts closed and not polling`() {
        val state = SpectatorState()
        assertEquals(SpectatorState.Surface.CLOSED, state.surface)
        assertFalse(state.polling)
        assertFalse(state.shouldPoll(now = 1_000))
    }

    @Test
    fun `toggle cycles closed -> apk -> linux -> closed`() {
        val opened = SpectatorState().toggle(SpectatorState.Surface.APK, "com.a", at = 10)
        assertEquals(SpectatorState.Surface.APK, opened.surface)
        assertEquals("com.a", opened.apkPackage)
        assertTrue(opened.polling)

        val linux = opened.toggle(SpectatorState.Surface.LINUX, "com.a", at = 20)
        assertEquals(SpectatorState.Surface.LINUX, linux.surface)
        assertEquals(null, linux.apkPackage)

        val closed = linux.toggle(SpectatorState.Surface.LINUX, null, at = 30)
        assertEquals(SpectatorState.Surface.CLOSED, closed.surface)
        assertFalse(closed.polling)
    }

    @Test
    fun `apk target without a package is a no-op`() {
        val state = SpectatorState()
        assertEquals(state, state.toggle(SpectatorState.Surface.APK, null, at = 1))
    }

    @Test
    fun `frames accumulate only while polling`() {
        val open = SpectatorState().openApk("com.a", at = 0)
        val framed = open.onFrame(at = 250)
        assertEquals(1, framed.frame)
        assertEquals(250, framed.lastFrameAt)
        val closed = framed.close().onFrame(at = 500)
        assertEquals(0, closed.frame)
    }

    @Test
    fun `shouldPoll gates on surface, polling flag and frame interval`() {
        val open = SpectatorState().openLinux(at = 1_000)
        assertFalse(open.shouldPoll(now = 1_100)) // too soon after last frame
        assertTrue(open.shouldPoll(now = 1_250))
        assertFalse(open.shouldPoll(now = 1_250).close().shouldPoll(now = 9_999))
    }

    @Test
    fun `emergency stop collapses and reports the right plan`() {
        val apk = SpectatorState().openApk("com.a", at = 0)
        val (stopped, plan) = apk.emergencyStop()
        assertEquals(SpectatorState.Surface.CLOSED, stopped.surface)
        assertTrue(stopped.emergency)
        assertFalse(stopped.polling)
        assertTrue(plan.stopApk)
        assertTrue(plan.killAgentTurn)

        val (ack, _) = stopped.acknowledgeEmergency()
        assertFalse(ack.emergency)

        val (fromLinux, linuxPlan) = SpectatorState().openLinux(at = 0).emergencyStop()
        assertFalse(linuxPlan.stopApk)
        assertTrue(linuxPlan.killAgentTurn)
        assertEquals(SpectatorState.Surface.CLOSED, fromLinux.surface)

        val (_, idlePlan) = SpectatorState().emergencyStop()
        assertFalse(idlePlan.stopApk)
        assertTrue(idlePlan.killAgentTurn)
    }

    @Test
    fun `reopening after emergency resets the frame counter`() {
        val (stopped, _) = SpectatorState().openApk("com.a", at = 0).onFrame(at = 1).emergencyStop()
        val reopened = stopped.acknowledgeEmergency().openApk("com.a", at = 2)
        assertEquals(0, reopened.frame)
        assertFalse(reopened.emergency)
    }
}
