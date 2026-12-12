package ai.kubedroid.feature.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalSlashTest {

    @Test
    fun `built-in commands are intercepted locally`() {
        assertEquals(LocalSlashAction.OPEN_MODELS, LocalSlash.intercept("/models"))
        assertEquals(LocalSlashAction.CLEAR, LocalSlash.intercept("/clear"))
        assertEquals(LocalSlashAction.COMPACT, LocalSlash.intercept("/compact"))
    }

    @Test
    fun `interception trims the submitted line`() {
        assertEquals(LocalSlashAction.CLEAR, LocalSlash.intercept("  /clear  "))
        assertEquals(LocalSlashAction.OPEN_MODELS, LocalSlash.intercept("/models\nextra"))
    }

    @Test
    fun `prompt-based commands pass through to the agent`() {
        assertNull(LocalSlash.intercept("/init"))
        assertNull(LocalSlash.intercept("/skill:review"))
        assertNull(LocalSlash.intercept("/models please"))
        assertNull(LocalSlash.intercept("hello /clear"))
        assertNull(LocalSlash.intercept(""))
    }
}
