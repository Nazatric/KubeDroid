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
                    command.startsWith("[ ! -f /tmp/kubedroid-xvnc.log") -> true to "xvnc tail"
                    else -> { delay(500); true to "READY 5901" }
                }
            },
            startTimeoutMillis = 40,
        )
        val result = controller.start(768, 1024)
        assertFalse(result.isSuccess)
        assertEquals("Desktop could not start. Check details or retry.", result.exceptionOrNull()?.message)
        assertTrue(controller.lastStartLog().contains("Desktop took too long to start"))
        assertTrue(controller.lastStartLog().contains("xvnc tail"))
        assertFalse(controller.lastStartLog().contains("xvfb tail"))
        assertFalse(controller.lastStartLog().contains("x11vnc tail"))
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

    @Test fun packageInstallStreamsProgressAndConvertsUnexpectedFailuresToVisibleResults() = runBlocking {
        val lines = mutableListOf<String>()
        val controller = GuiDesktopController(
            runCommand = { _, _ -> error("fallback should not run") },
            runCommandStreaming = { _, _, onOutput ->
                onOutput("Downloading packages")
                onOutput("Configuring desktop")
                true to "installed"
            },
        )
        val result = controller.install(lines::add)
        assertTrue(result.first)
        assertEquals(listOf("Downloading packages", "Configuring desktop"), lines)
        controller.close()

        val failed = GuiDesktopController(runCommand = { _, _ -> throw IllegalStateException("install unavailable") })
        val failure = failed.install()
        assertFalse(failure.first)
        assertTrue(failure.second.contains("install unavailable"))
        failed.close()
    }

    @Test fun packageInstallCanBeCancelledWithoutReportingSuccess() = runBlocking {
        val controller = GuiDesktopController(
            runCommand = { _, _ -> true to "unused" },
            runCommandStreaming = { _, _, _ -> delay(5_000); true to "done" },
        )
        val install = launch { controller.install() }
        delay(40)
        install.cancelAndJoin()
        assertTrue(install.isCancelled)
        controller.close()
    }

    @Test fun desktopQuickAppsUseOnlyTheSupportedAllowlist() = runBlocking {
        val commands = mutableListOf<String>()
        val controller = GuiDesktopController(runCommand = { command, _ -> commands += command; true to "OPENED terminal" })
        assertTrue(controller.launchQuickApp("terminal").first)
        assertTrue(commands.single().endsWith(" app terminal"))
        assertFalse(runCatching { controller.launchQuickApp("; id") }.isSuccess)
        controller.close()
    }

    @Test fun liveAgentContextOnlyDescribesObservedDesktopState() = runBlocking {
        val controller = GuiDesktopController(runCommand = { command, _ ->
            when {
                command.endsWith(" status") -> true to "INSTALLED\nRUNNING 5901"
                else -> true to "STOPPED"
            }
        })
        assertTrue(controller.agentContext(null).contains("status has not been checked yet"))
        val status = controller.status()
        assertEquals(true, status.running)
        assertTrue(controller.agentContext(status).contains("reports the Linux desktop running"))
        assertTrue(controller.agentContext(GuiDesktopStatus(installed = true)).contains("installed but not running"))
        assertTrue(controller.agentContext(GuiDesktopStatus(installed = false)).contains("packages are not installed"))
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
        assertEquals("Desktop could not start. Check details or retry.", result.exceptionOrNull()?.message)
        assertFalse(controller.lastStartLog().contains("private-value"))
        assertTrue(controller.lastStartLog().contains("[redacted]"))
        controller.close()
    }

    @Test fun refreshStatusKeepsVerifiedInstallAcrossTransientTabChecks() = runBlocking {
        var success = true
        var throwStatus = false
        var output = "INSTALLED\nRUNNING 5901"
        val controller = GuiDesktopController(runCommand = { command, _ ->
            if (command.endsWith(" status")) {
                if (throwStatus) error("offline") else success to output
            } else true to "STOPPED"
        })
        assertTrue(controller.refreshStatus().installed)
        success = false
        output = ""
        val cached = controller.refreshStatus()
        assertTrue(cached.installed)
        assertTrue(cached.running)
        assertEquals(5901, cached.port ?: -1)
        throwStatus = true
        assertTrue(controller.refreshStatus().running)
        throwStatus = false
        success = true
        output = "NOT_INSTALLED\nSTOPPED"
        assertFalse(controller.refreshStatus().installed)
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
