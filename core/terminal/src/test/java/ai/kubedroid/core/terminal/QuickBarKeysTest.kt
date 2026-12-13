package ai.kubedroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Gate: quick-bar key-sequence generator matches the OpenCode contract. */
class QuickBarKeysTest {

    @Test
    fun `leader sequences are ctrl+x plus the bound key`() {
        assertEquals("\u0018m", QuickBarKeys.MODELS)
        assertEquals("\u0018l", QuickBarKeys.SESSIONS)
        assertEquals("\u0018n", QuickBarKeys.NEW_SESSION)
        assertEquals("\u0018c", QuickBarKeys.COMPACT)
        assertEquals("\u0018a", QuickBarKeys.AGENT_CYCLE)
        assertEquals("\u0018t", QuickBarKeys.THINKING)
    }

    @Test
    fun `palette is ctrl+p and shift-tab cycles agents`() {
        assertEquals("\u0010", QuickBarKeys.PALETTE)
        assertEquals("\u001b[Z", QuickBarKeys.SHIFT_TAB)
        assertEquals("\t", QuickBarKeys.TAB)
    }

    @Test
    fun `slash command submits with carriage return`() {
        assertEquals("/connect\r", QuickBarKeys.slashCommand("connect"))
        assertEquals("/sessions\r", QuickBarKeys.slashCommand("/sessions"))
    }

    @Test
    fun `arrows follow the emulator cursor-key mode`() {
        assertEquals("\u001b[A", QuickBarKeys.arrow('u', applicationMode = false))
        assertEquals("\u001bOA", QuickBarKeys.arrow('u', applicationMode = true))
        assertEquals("\u001bOB", QuickBarKeys.arrow('d', applicationMode = true))
        assertEquals("\u001b[C", QuickBarKeys.arrow('r', applicationMode = false))
        assertEquals("\u001b[D", QuickBarKeys.arrow('l', applicationMode = false))
        assertNull(QuickBarKeys.arrow('x', applicationMode = false))
    }

    @Test
    fun `control keys are single bytes`() {
        assertEquals("\u001b", QuickBarKeys.ESC)
        assertEquals("\u0003", QuickBarKeys.CTRL_C)
        assertEquals("\r", QuickBarKeys.ENTER)
    }
}
