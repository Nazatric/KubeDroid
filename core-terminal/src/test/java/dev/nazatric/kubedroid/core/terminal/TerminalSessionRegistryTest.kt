package dev.nazatric.kubedroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalSessionRegistryTest {
    private data class Shell(val sessionId: String)

    @Test fun eachTabOwnsOneIndependentShellAndClosingOneLeavesOthersAlive() {
        val closed = mutableListOf<String>()
        val registry = TerminalSessionRegistry(create = ::Shell, dispose = { closed += it.sessionId })
        val first = registry.session("tab-one")
        val second = registry.session("tab-two")
        assertSame(first, registry.session("tab-one"))
        assertNotSame(first, second)
        assertEquals(setOf("tab-one", "tab-two"), registry.snapshot().keys)
        registry.closeSession("tab-one")
        assertEquals(listOf("tab-one"), closed)
        assertSame(second, registry.session("tab-two"))
        assertFalse(registry.snapshot().containsKey("tab-one"))
    }

    @Test fun closeAllDisposesEveryIndependentShellAndRejectsInvalidKeys() {
        val closed = mutableListOf<String>()
        val registry = TerminalSessionRegistry(create = ::Shell, dispose = { closed += it.sessionId })
        registry.session("tab-one")
        registry.session("tab-two")
        registry.closeAll()
        assertEquals(setOf("tab-one", "tab-two"), closed.toSet())
        assertTrue(registry.snapshot().isEmpty())
        assertFalse(runCatching { registry.session(" ") }.isSuccess)
    }
}
