package ai.kubedroid.feature.settings.inspector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillsScanTest {

    @Test
    fun `marker stream splits files and parses frontmatter`() {
        val out = """
            @@FILE@/root/.sandbox-shared/skills/deploy/SKILL.md
            ---
            name: deploy
            description: Ships the build
            version: 2.0
            ---
            # Deploy
            @@END@
            @@FILE@/root/.sandbox-shared/skills/other/SKILL.md
            ---
            name: other
            ---
            body
            @@END@
        """.trimIndent()
        val rows = SkillsScan.parse(out)
        assertEquals(2, rows.size)
        val deploy = rows.first { it.name == "deploy" }
        assertEquals("Ships the build", deploy.description)
        assertEquals("2.0", deploy.version)
        assertFalse(deploy.malformed)
        assertTrue(deploy.markdown!!.contains("# Deploy"))
        val other = rows.first { it.name == "other" }
        assertTrue(other.markdown!!.contains("body"))
    }

    @Test
    fun `malformed frontmatter is flagged with its reason`() {
        val out = """
            @@FILE@/x/SKILL.md
            no fence at all
            @@END@
        """.trimIndent()
        val rows = SkillsScan.parse(out)
        assertEquals(1, rows.size)
        assertTrue(rows[0].malformed)
        assertTrue(rows[0].error!!.contains("fence"))
        // Falls back to the file name when frontmatter has no name.
        assertEquals("SKILL", rows[0].name)
    }

    @Test
    fun `broken skill symlink becomes its own row`() {
        val rows = SkillsScan.parse("@@BROKEN_SKILL@/root/.sandbox-shared/skills/ghost/SKILL.md")
        assertEquals(1, rows.size)
        assertTrue(rows[0].brokenLink)
        assertEquals("SKILL.md", rows[0].name)
    }

    @Test
    fun `broken agent dir symlinks are surfaced and everything sorts`() {
        val out = """
            @@BROKEN_LINK@/root/.claude/skills
            @@FILE@/root/.sandbox-shared/skills/aaa/SKILL.md
            ---
            name: aaa
            ---
            @@END@
        """.trimIndent()
        val rows = SkillsScan.parse(out)
        assertEquals(2, rows.size)
        val link = rows.first { it.brokenLink && it.path == "/root/.claude/skills" }
        assertEquals("symlink target is missing", link.description)
        assertEquals("aaa", rows.first { !it.brokenLink }.name)
    }

    @Test
    fun `empty output parses to empty list`() {
        assertTrue(SkillsScan.parse("").isEmpty())
        assertTrue(SkillsScan.parse("random noise").isEmpty())
    }
}
