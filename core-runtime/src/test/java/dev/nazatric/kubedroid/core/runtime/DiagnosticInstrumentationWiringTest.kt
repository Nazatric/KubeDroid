package dev.nazatric.kubedroid.core.runtime

import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticInstrumentationWiringTest {
    @Test
    fun diagnosticCategoriesUseRequiredRedactedTags() {
        assertEquals("[DESKTOP]", DiagnosticLogManager.diagnosticTagForCategory("gui"))
        assertEquals("[ACP]", DiagnosticLogManager.diagnosticTagForCategory("agent"))
        assertEquals("[LINUX]", DiagnosticLogManager.diagnosticTagForCategory("runtime"))
        assertEquals("[LINUX]", DiagnosticLogManager.diagnosticTagForCategory("terminal"))
        assertEquals("[MCP]", DiagnosticLogManager.diagnosticTagForCategory("mcp"))
        assertEquals("[CRASH]", DiagnosticLogManager.diagnosticTagForCategory("crash"))
    }
}
