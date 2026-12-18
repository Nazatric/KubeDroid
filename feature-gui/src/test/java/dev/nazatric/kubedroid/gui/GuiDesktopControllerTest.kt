package dev.nazatric.kubedroid.gui

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuiDesktopControllerTest {
    @Test fun startHasHardTimeoutAndReturnsRetryableFailure() = runBlocking {
        val controller = GuiDesktopController(
            runCommand = { command, _ ->
                when {
                    command.endsWith(" stop") -> true to "STOPPED"
                    command.endsWith(" status") -> true to "INSTALLED\nSTOPPED"
                    else -> { delay(500); true to "READY 5901" }
                }
            },
            startTimeoutMillis = 40,
        )
        val result = controller.start(768, 1024)
        assertFalse(result.isSuccess)
        assertTrue(result.exceptionOrNull()?.message?.contains("Try again") == true)
        assertTrue(controller.lastStartLog().contains("20 seconds"))
        controller.close()
        assertEquals(20_000L, GuiDesktopController.START_TIMEOUT_MILLIS)
    }

    @Test fun startCanBeCancelledWithoutLeavingTheControllerBusy() = runBlocking {
        val controller = GuiDesktopController(runCommand = { command, _ ->
            when {
                command.endsWith(" stop") -> true to "STOPPED"
                command.endsWith(" status") -> true to "INSTALLED\nSTOPPED"
                else -> { delay(5_000); true to "READY 5901" }
            }
        })
        val job = launch { controller.start(768, 1024) }
        delay(50)
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        controller.close()
    }

    @Test fun desktopEntryAttemptsAtMostOnceAndHonorsUserStop() = runBlocking {
        var starts = 0
        val controller = GuiDesktopController(runCommand = { command, _ ->
            when {
                command.endsWith(" status") -> true to "INSTALLED\nSTOPPED"
                command.endsWith(" stop") -> true to "STOPPED"
                else -> { starts++; false to "not ready" }
            }
        })
        assertFalse(controller.startOnDesktopEntry(768, 1024)?.isSuccess ?: true)
        assertEquals(null, controller.startOnDesktopEntry(768, 1024))
        assertEquals(1, starts)
        controller.close()

        val stoppedController = GuiDesktopController(runCommand = { command, _ ->
            if (command.endsWith(" status")) true to "INSTALLED\nSTOPPED" else true to "STOPPED"
        })
        stoppedController.markStoppedByUser()
        assertEquals(null, stoppedController.startOnDesktopEntry(768, 1024))
        stoppedController.close()
    }

    @Test fun failedStartKeepsLogsRedactedAndRetryable() = runBlocking {
        val controller = GuiDesktopController(runCommand = { command, _ ->
            if (command.endsWith(" stop")) true to "STOPPED"
            else false to "KUBEDROID_VNC_PASS=private-value\nstart failed"
        })
        val result = controller.start(768, 1024)
        assertFalse(result.isSuccess)
        assertTrue(result.exceptionOrNull()?.message?.contains("Try again") == true)
        assertFalse(controller.lastStartLog().contains("private-value"))
        assertTrue(controller.lastStartLog().contains("[redacted]"))
        controller.close()
    }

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
