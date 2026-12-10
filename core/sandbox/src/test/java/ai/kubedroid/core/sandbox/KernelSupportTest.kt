package ai.kubedroid.core.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KernelSupportTest {

    @Test
    fun parse_handlesRealAndroidReleases() {
        assertEquals(KernelVersion(5, 15, 0), KernelVersion.parse("5.15.0"))
        // "-1024-gki" is a build number, not the patch component.
        assertEquals(KernelVersion(5, 15, 0), KernelVersion.parse("5.15.0-1024-gki"))
        assertEquals(KernelVersion(6, 8, 0), KernelVersion.parse("6.8.0-android15-1234567"))
        assertEquals(KernelVersion(4, 19, 191), KernelVersion.parse("4.19.191-perf-gki"))
        assertEquals(KernelVersion(5, 15, 0), KernelVersion.parse("5.15"))
    }

    @Test
    fun parse_rejectsGarbage() {
        assertNull(KernelVersion.parse("not-a-kernel"))
        assertNull(KernelVersion.parse(""))
        assertNull(KernelVersion.parse("15")) // major only, no minor
    }

    @Test
    fun engineFor_respectsThe515Floor() {
        assertEquals(EngineChoice.PROOT, KernelSupport.engineFor("4.19.191"))
        assertEquals(EngineChoice.PROOT, KernelSupport.engineFor("5.10.0"))
        assertEquals(EngineChoice.SHROOT, KernelSupport.engineFor("5.15.0"))
        assertEquals(EngineChoice.SHROOT, KernelSupport.engineFor("6.6.30-android15"))
        assertEquals(EngineChoice.PROOT, KernelSupport.engineFor("unparsable"))
    }

    @Test
    fun comparison_isNumericalNotLexical() {
        assertTrue(KernelVersion(5, 9, 0) < KernelVersion(5, 15, 0))
        assertTrue(KernelVersion(10, 0, 0) > KernelVersion(5, 15, 0))
    }

    @Test
    fun explanation_statesTheChosenEngine() {
        assertTrue(KernelSupport.explanation("6.8.0").contains("Shroot"))
        assertTrue(KernelSupport.explanation("4.19.0").contains("PRoot"))
        assertTrue(KernelSupport.explanation("??").contains("PRoot"))
    }
}
