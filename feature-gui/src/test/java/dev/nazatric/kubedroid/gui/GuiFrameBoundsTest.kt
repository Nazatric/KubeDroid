package dev.nazatric.kubedroid.gui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuiFrameBoundsTest {
    @Test fun acceptsUsableDesktopFramesWithinPixelBudget() {
        assertTrue(isSupportedGuiFrame(768, 1024))
        assertTrue(isSupportedGuiFrame(1600, 1400))
        assertFalse(isSupportedGuiFrame(0, 720))
        assertFalse(isSupportedGuiFrame(4097, 1))
        assertFalse(isSupportedGuiFrame(1600, 1600))
        assertFalse(isSupportedGuiFrame(4096, 4096))
        assertFalse(isSupportedGuiFrame(Int.MAX_VALUE, Int.MAX_VALUE))
    }
}
