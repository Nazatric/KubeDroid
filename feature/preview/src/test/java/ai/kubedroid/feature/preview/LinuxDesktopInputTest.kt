package ai.kubedroid.feature.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device item 3 gate — Interact mode maps frame touches onto the real
 * 1280x720 desktop and builds the exact xdotool commands (tap, drag
 * press/move/release, wheel buttons 4/5).
 */
class LinuxDesktopInputTest {

    @Test
    fun `frame pixels map onto the 1280x720 desktop`() {
        assertEquals(0, LinuxDesktopInput.mapX(0f, 800))
        assertEquals(640, LinuxDesktopInput.mapX(400f, 800))
        assertEquals(1279, LinuxDesktopInput.mapX(800f, 800))
        assertEquals(0, LinuxDesktopInput.mapY(0f, 450))
        assertEquals(360, LinuxDesktopInput.mapY(225f, 450))
        assertEquals(719, LinuxDesktopInput.mapY(450f, 450))
        // Clamping + degenerate frames never escape the desktop.
        assertEquals(1279, LinuxDesktopInput.mapX(9999f, 800))
        assertEquals(0, LinuxDesktopInput.mapX(10f, 0))
        assertEquals(0, LinuxDesktopInput.mapY(-5f, 450))
    }

    @Test
    fun `tap script moves and clicks`() {
        assertEquals(
            "DISPLAY=:1 xdotool mousemove 640 360 click 1",
            LinuxDesktopInput.tapScript(640, 360),
        )
    }

    @Test
    fun `drag script is one press-move-release invocation`() {
        assertEquals(
            "DISPLAY=:1 xdotool mousemove 10 20 mousedown 1 " +
                "mousemove 300 400 mouseup 1",
            LinuxDesktopInput.dragScript(10, 20, 300, 400),
        )
        assertTrue(LinuxDesktopInput.pressScript(1, 2).contains("mousedown 1"))
        assertTrue(LinuxDesktopInput.moveScript(3, 4).contains("mousemove 3 4"))
        assertTrue(LinuxDesktopInput.releaseScript(5, 6).contains("mouseup 1"))
    }

    @Test
    fun `wheel uses buttons 4 up and 5 down at the finger cell`() {
        assertEquals(
            "DISPLAY=:1 xdotool mousemove 100 200 click 4",
            LinuxDesktopInput.wheelScript(100, 200, down = false),
        )
        assertEquals(
            "DISPLAY=:1 xdotool mousemove 100 200 click 5",
            LinuxDesktopInput.wheelScript(100, 200, down = true),
        )
    }
}
