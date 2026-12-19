package dev.nazatric.kubedroid.core.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticLogFormattingAndEngineWiringTest {
    @Test fun formattingTrimsDecoratedTagsBeforeAddingOnePairOfBrackets() {
        assertEquals(
            "2026-12-16T00:00:00.000+0000 [INFO] [ACP] session/new",
            DiagnosticLogManager.formatDiagnosticLine("2026-12-16T00:00:00.000+0000", "INFO", "[[ACP]]", "session/new"),
        )
        val line = DiagnosticLogManager.formatDiagnosticLine("t", "ERROR", "[DESKTOP]", "password=raw-secret")
        assertFalse(line.contains("[["))
        assertFalse(line.contains("raw-secret"))
    }

    @Test fun desktopAndAgentRuntimeExposeRedactedEventHooks() {
        var root = java.io.File("").canonicalFile
        while (!java.io.File(root, "feature-gui").isDirectory) root = root.parentFile ?: error("Repository root was not found")
        val desktop = java.io.File(root, "feature-gui/src/main/java/dev/nazatric/kubedroid/gui/GuiDesktopController.kt").readText()
        val rfb = java.io.File(root, "feature-gui/src/main/java/dev/nazatric/kubedroid/gui/RfbVncClient.kt").readText()
        val acp = java.io.File(root, "core-runtime/src/main/java/dev/nazatric/kubedroid/core/runtime/AcpProcessTransport.kt").readText()
        val mcp = java.io.File(root, "core-agent/src/main/java/dev/nazatric/kubedroid/agent/mcp/McpProtocol.kt").readText()
        listOf("diagnostic(\"start\"", "diagnostic(\"error\"").forEach { assertTrue(desktop.contains(it)) }
        listOf("rfb_connect", "rfb_handshake", "framebuffer", "first_frame", "disconnect").forEach { assertTrue(rfb.contains(it)) }
        listOf("diagnostic(\"spawn\"", "diagnostic(\"rx\"", "diagnostic(\"tx\"", "diagnostic(\"stderr\"").forEach { assertTrue(acp.contains(it)) }
        listOf("diagnostic(\"request\"", "diagnostic(\"tool_call\"").forEach { assertTrue(mcp.contains(it)) }
    }
}
