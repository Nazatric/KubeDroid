package dev.nazatric.kubedroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneToolPolicyTest {
    @Test fun desktopControlIsOptInAndUsesTheSharedGlobFilter() {
        val off = phoneToolNames(true, true, true, true, false, false, "")
        assertTrue(off.none { it.startsWith("desktop.") })

        val all = phoneToolNames(true, false, false, false, false, true, "")
        assertEquals(setOf("desktop.status", "desktop.open_app", "desktop.stop"), all)

        val filtered = phoneToolNames(true, false, false, false, false, true, "desktop.open_*")
        assertEquals(setOf("desktop.open_app"), filtered)
    }
}
