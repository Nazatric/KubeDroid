package ai.kubedroid.core.terminal

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Session lifecycle over a fake PTY: byte pump → emulator, EOF reaping,
 * write loop, TIOCSWINSZ propagation (kernel + emulator), signalling.
 */
class TerminalSessionTest {

    private class FakePtyBackend : PtyBackend {
        val chunks = ArrayDeque<ByteArray>()
        val writes = mutableListOf<ByteArray>()
        val signals = mutableListOf<Int>()
        @Volatile var finished = false
        var exitStatus: Int = 7
        var lastResize: Pair<Int, Int>? = null
        var lastArgv: Array<String>? = null
        var lastEnv: Array<String>? = null
        var lastCwd: String? = null
        var spawnSize: Pair<Int, Int>? = null
        var closed = false

        @Synchronized
        fun enqueue(text: String) {
            chunks.addLast(text.toByteArray(Charsets.UTF_8))
        }

        override suspend fun spawn(
            argv: Array<String>,
            cwd: String?,
            envp: Array<String>,
            rows: Int,
            cols: Int,
        ): PtyProcess {
            lastArgv = argv
            lastEnv = envp
            lastCwd = cwd
            spawnSize = rows to cols
            return PtyProcess(pid = 4242, masterFd = 99)
        }

        override suspend fun resize(masterFd: Int, rows: Int, cols: Int): Boolean {
            lastResize = rows to cols
            return true
        }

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

        override suspend fun write(masterFd: Int, buffer: ByteArray, offset: Int, count: Int): Int {
            writes += buffer.copyOfRange(offset, offset + count)
            return count
        }

        override suspend fun close(masterFd: Int) {
            closed = true
        }

        override suspend fun waitFor(pid: Int): Int = exitStatus

        override suspend fun signal(pid: Int, sig: Int) {
            signals += sig
        }
    }

    private fun await(timeoutMs: Long = 3_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("condition not met within ${timeoutMs}ms", condition())
    }

    private fun rowText(session: TerminalSession, row: Int): String =
        session.emulator.snapshotScreenState().rows.getOrNull(row)
            ?.joinToString("") { it.char.toString() }
            ?.trimEnd()
            ?: ""

    @Test
    fun `spawned bytes reach the emulator and eof reaps the exit code`() {
        runBlocking {
            val fake = FakePtyBackend()
            fake.enqueue("hello from guest\r\n")
            fake.finished = true
            val session = TerminalSession(id = "t1", label = "Ubuntu Shell", backend = fake)

            session.start(
                argv = listOf("/bin/sh", "-l"),
                cwd = "/data/project",
                env = mapOf("TERM" to "xterm-256color", "LANG" to "C.UTF-8"),
                rows = 24,
                cols = 80,
            )

            await { rowText(session, 0).contains("hello from guest") }
            await { session.exitCode.value != null }

            assertEquals(7, session.exitCode.value)
            assertFalse(session.isRunning.value)
            assertArrayEquals(arrayOf("/bin/sh", "-l"), fake.lastArgv)
            assertTrue(fake.lastEnv!!.contains("TERM=xterm-256color"))
            assertTrue(fake.lastEnv!!.contains("LANG=C.UTF-8"))
            assertEquals("/data/project", fake.lastCwd)
            assertEquals(24 to 80, fake.spawnSize)
            session.close()
        }
    }

    @Test
    fun `writes loop onto the pty master`() {
        runBlocking {
            val fake = FakePtyBackend()
            val session = TerminalSession(id = "t2", label = "OpenCode", backend = fake)
            session.start(listOf("opencode"), null, emptyMap(), 24, 80)

            session.writeText("ls -la\r")
            await { fake.writes.isNotEmpty() }
            assertEquals("ls -la\r", String(fake.writes.first(), Charsets.UTF_8))

            fake.finished = true
            session.close()
            await { !session.isRunning.value }
        }
    }

    @Test
    fun `resize hits the kernel and the emulator grid`() {
        runBlocking {
            val fake = FakePtyBackend()
            val session = TerminalSession(id = "t3", label = "OpenCode", backend = fake)
            session.start(listOf("opencode"), null, emptyMap(), 24, 80)

            assertTrue(session.resize(30, 100))
            assertEquals(30 to 100, fake.lastResize)
            val state = session.emulator.snapshotScreenState()
            assertEquals(30, state.terminalRows)
            assertEquals(100, state.cols)

            fake.finished = true
            session.close()
        }
    }

    @Test
    fun `hangup signals the child with sighup`() {
        runBlocking {
            val fake = FakePtyBackend()
            val session = TerminalSession(id = "t4", label = "Ubuntu Shell", backend = fake)
            session.start(listOf("/bin/sh"), null, emptyMap(), 24, 80)

            session.hangup()
            await { fake.signals.isNotEmpty() }
            assertEquals(TerminalSession.SIGHUP, fake.signals.first())

            fake.finished = true
            session.close()
        }
    }

    @Test
    fun `double start is rejected`() {
        runBlocking {
            val fake = FakePtyBackend()
            val session = TerminalSession(id = "t5", label = "OpenCode", backend = fake)
            session.start(listOf("opencode"), null, emptyMap(), 24, 80)
            try {
                val rejected = runCatching { session.start(listOf("opencode"), null, emptyMap(), 24, 80) }
                assertTrue(rejected.isFailure)
            } finally {
                fake.finished = true
                session.close()
            }
        }
    }

    @Test
    fun `close before start never touches the backend`() {
        runBlocking {
            val fake = FakePtyBackend()
            val session = TerminalSession(id = "t6", label = "OpenCode", backend = fake)
            session.close()
            session.writeText("x")
            session.resize(10, 10)
            assertNull(session.exitCode.value)
            assertFalse(fake.closed)
        }
    }
}
