package dev.nazatric.kubedroid.gui

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuiDesktopControllerTest {
    @Test fun statusDoesNotMistakeNotInstalledForInstalledAndReadsRunningPort() = runBlocking {
        var output = "NOT_INSTALLED\nSTOPPED"
        val controller = GuiDesktopController(runCommand = { _, _ -> true to output })
        assertFalse(controller.status().installed)
        output = "INSTALLED\nRUNNING 5901"
        val status = controller.status()
        assertTrue(status.installed)
        assertTrue(status.running)
        assertEquals(5901, status.port ?: -1)
        controller.close()
    }
}
