package ai.kubedroid.feature.workspace

import ai.kubedroid.core.terminal.PtyBackend
import ai.kubedroid.core.terminal.PtyProcess
import ai.kubedroid.core.terminal.TerminalSession
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Gate (+Attach, device bug 00:32-00:36): the picked file's mention
 * lands in the prompt as a single `@path ` payload, bracketed when the
 * TUI armed `?2004h` (and plain otherwise) - never a silent no-op.
 */
class AttachPasteTest {

    private class FakePtyBackend : PtyBackend {
        val chunks = ArrayDeque<ByteArray>()
        @Volatile var finished = false

        fun enqueue(text: String) {
            chunks.addLast(text.toByteArray(Charsets.UTF_8))
        }

        override suspend fun spawn(
            argv: Array<String>,
            cwd: String?,
            envp: Array<String>,
            rows: Int,
            cols: Int,
        ): PtyProcess = PtyProcess(pid = 1, masterFd = 9)

        override suspend fun resize(masterFd: Int, rows: Int, cols: Int): Boolean = true

        override suspend fun read(masterFd: Int, buffer: ByteArray): Int {
            val chunk = synchronized(chunks) { chunks.removeFirstOrNull() }
            if (chunk != null) {
                val n = minOf(chunk.size, buffer.size)
                chunk.copyInto(buffer, 0, 0, n)
                return n
            }
            if (finished) return -1
            Thread.sleep(5)
            return 0
        }

        override suspend fun write(masterFd: Int, buffer: ByteArray, offset: Int, count: Int): Int = count

        override suspend fun close(masterFd: Int) = Unit

        override suspend fun waitFor(pid: Int): Int = 0

        override suspend fun signal(pid: Int, sig: Int) = Unit
    }

    private fun await(timeoutMs: Long = 3_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("condition not met within ${timeoutMs}ms", condition())
    }

    @Test
    fun `attach mention is bracketed once the tui arms ?2004h`() = runBlocking {
        val fake = FakePtyBackend()
        fake.enqueue("\u001b[?2004h")
        val session = TerminalSession(id = "attach", label = "OpenCode", backend = fake)
        session.start(
            argv = listOf("sh"),
            cwd = null,
            env = emptyMap(),
            rows = 24,
            cols = 80,
        )
        val mention = "@/workspace/inbox/Screenshot_2026-12-01.png "
        await { session.formatPaste(mention).startsWith("\u001b[200~") }
        val payload = session.formatPaste(mention)
        assertEquals("\u001b[200~$mention\u001b[201~", payload)
        // Exactly ONE mention inside the brackets - nothing duplicated.
        assertEquals(1, payload.split("@/workspace/inbox/").size - 1)
        session.close()
    }

    @Test
    fun `attach mention stays plain when bracketed paste is off`() = runBlocking {
        val fake = FakePtyBackend()
        fake.finished = true // no ?2004h ever arrives
        val session = TerminalSession(id = "attach2", label = "Ubuntu Shell", backend = fake)
        session.start(
            argv = listOf("sh"),
            cwd = null,
            env = emptyMap(),
            rows = 24,
            cols = 80,
        )
        val mention = "@/workspace/inbox/report.pdf "
        await { session.exitCode.value != null }
        assertEquals(mention, session.formatPaste(mention))
        session.close()
    }
}
