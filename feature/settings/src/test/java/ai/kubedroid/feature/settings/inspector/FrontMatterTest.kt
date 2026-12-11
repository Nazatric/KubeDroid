package ai.kubedroid.feature.settings.inspector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FrontMatterTest {

    @Test
    fun `parses name description and version`() {
        val fm = FrontMatterParser.parse(
            """
            ---
            name: deploy-check
            description: Verifies the deploy pipeline
            version: 1.2.0
            ---
            # Body
            """.trimIndent(),
        )
        assertFalse(fm.malformed)
        assertEquals("deploy-check", fm.name)
        assertEquals("Verifies the deploy pipeline", fm.description)
        assertEquals("1.2.0", fm.version)
        assertNull(fm.error)
    }

    @Test
    fun `quoted values lose their quotes`() {
        val fm = FrontMatterParser.parse(
            "---\nname: \"my skill\"\ndescription: 'single'\n---\nbody",
        )
        assertFalse(fm.malformed)
        assertEquals("my skill", fm.name)
        assertEquals("single", fm.description)
    }

    @Test
    fun `block scalar description folds following lines`() {
        val fm = FrontMatterParser.parse(
            """
            ---
            name: folded
            description: >
              first line
              second line
            version: 0.1
            ---
            """.trimIndent(),
        )
        assertFalse(fm.malformed)
        assertEquals("first line second line", fm.description)
        assertEquals("0.1", fm.version)
    }

    @Test
    fun `missing opening fence is malformed with reason`() {
        val fm = FrontMatterParser.parse("name: x\n---\n")
        assertTrue(fm.malformed)
        assertNotNull(fm.error)
        assertTrue(fm.error!!.contains("opening"))
    }

    @Test
    fun `missing closing fence is malformed with reason`() {
        val fm = FrontMatterParser.parse("---\nname: x\nno fence here")
        assertTrue(fm.malformed)
        assertTrue(fm.error!!.contains("closing"))
    }

    @Test
    fun `non key value line inside frontmatter is malformed`() {
        val fm = FrontMatterParser.parse("---\nname: ok\nbroken line without colon\n---\n")
        assertTrue(fm.malformed)
        assertTrue(fm.error!!.contains("key: value"))
    }

    @Test
    fun `missing name is malformed`() {
        val fm = FrontMatterParser.parse("---\ndescription: only\n---\n")
        assertTrue(fm.malformed)
        assertTrue(fm.error!!.contains("name"))
        assertEquals("only", fm.description)
    }

    @Test
    fun `unknown keys are tolerated and blank body is fine`() {
        val fm = FrontMatterParser.parse("---\nname: ok\nlicense: Apache-2.0\n---\n")
        assertFalse(fm.malformed)
        assertEquals("ok", fm.name)
        assertNull(fm.version)
    }

    @Test
    fun `crlf line endings are handled`() {
        val fm = FrontMatterParser.parse("---\r\nname: win\r\n---\r\nbody")
        assertFalse(fm.malformed)
        assertEquals("win", fm.name)
    }
}
