package dev.nazatric.kubedroid.agent.acp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AcpSessionPoolTest {
    private class Session : AutoCloseable { var closed = false; override fun close() { closed = true } }

    @Test fun holdsThreeIndependentSessionsAndRejectsFourth() {
        val pool = AcpSessionPool<Session>()
        val first = pool.add("one") { Session() }
        pool.add("two") { Session() }
        pool.add("three") { Session() }
        assertEquals(listOf("one", "two", "three"), pool.ids())
        try { pool.add("four") { Session() }; error("Expected capacity failure") }
        catch (expected: IllegalArgumentException) { assertTrue(expected.message.orEmpty().contains("Close a session")) }
        assertTrue(pool.remove("one"))
        assertTrue(first.closed)
        assertFalse(pool.remove("one"))
        pool.close()
        assertTrue(pool.ids().isEmpty())
    }

    @Test fun rejectsDuplicateIdsAndClosesSessionsOnce() {
        val pool = AcpSessionPool<Session>()
        val session = pool.add("task") { Session() }
        try { pool.add("task") { Session() }; error("Expected duplicate failure") }
        catch (_: IllegalArgumentException) { }
        pool.close()
        pool.close()
        assertTrue(session.closed)
        try { pool.add("later") { Session() }; error("Expected closed failure") }
        catch (_: IllegalArgumentException) { }
    }
}
