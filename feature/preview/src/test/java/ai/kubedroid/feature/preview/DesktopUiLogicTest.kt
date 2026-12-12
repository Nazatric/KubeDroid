package ai.kubedroid.feature.preview

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * P1.6-b3 gate (video_1.mp4 00:05): the pane must NEVER say "Linux
 * desktop is not running" while /tmp/.X11-unix/X1 is verified, and it
 * must show the EXACT capture error instead of a wrong guess.
 */
class DesktopUiLogicTest {

    @Test
    fun `socket verified without a frame waits — never says not running`() {
        assertEquals(
            LinuxHint.WAITING,
            DesktopUiLogic.linuxHint(desktopAlive = true, frameError = null),
        )
    }

    @Test
    fun `socket verified with a capture failure shows the exact error`() {
        assertEquals(
            LinuxHint.FRAME_ERROR,
            DesktopUiLogic.linuxHint(
                desktopAlive = true,
                frameError = "scrot: can't open display :1",
            ),
        )
    }

    @Test
    fun `only a missing socket reads as not running`() {
        assertEquals(
            LinuxHint.NOT_RUNNING,
            DesktopUiLogic.linuxHint(desktopAlive = false, frameError = null),
        )
    }

    @Test
    fun `socket verified beats a stale capture error — the error is still surfaced`() {
        // Alive wins the "running" question; FRAME_ERROR carries the text.
        assertEquals(
            LinuxHint.FRAME_ERROR,
            DesktopUiLogic.linuxHint(desktopAlive = true, frameError = "shot.png read failed"),
        )
        assertEquals(
            LinuxHint.NOT_RUNNING,
            DesktopUiLogic.linuxHint(desktopAlive = false, frameError = "stale error"),
        )
    }
}
