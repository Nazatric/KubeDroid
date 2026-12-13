package ai.kubedroid.core.sandbox

import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Host-side routing for the PTY channel: `pty`/`ptyexit` events land on
 * the right channel, binary chunks survive the framing, and
 * [SessionPtyBackend] maps handles ↔ names for readers. Uses a scripted fake daemon over real pipes.
 */
class GuestSessionPtyRoutingTest {

    /** Minimal Process speaking the session protocol like sessiond.py. */
    private class FakeDaemon : Process() {
        private val requests = PipedInputStream(64 * 1024)
        private val replies = PipedOutputStream()
        private val hostIn = PipedInputStream(replies, 64 * 1024)
        private val hostOut = PipedOutputStream(requests)

        init {
            Thread {
                val reader = requests.bufferedReader(Charsets.UTF_8)
                while (true) {
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("req\t")) continue
                    handle(line)
                }
            }.apply { isDaemon = true; name = "fake-sessiond"; start() }
        }

        private fun handle(line: String) {
            val parts = line.split('\t')
            val id = parts[1].toLong()
            val op = parts[2]
            val args = parts.drop(3)
            fun reply(code: Int, payload: String) {
                replies.write(
                    ("res\t$id\t$code\t${SessionCodec.b64(payload)}\n").toByteArray(Charsets.UTF_8),
                )
                replies.flush()
            }
            fun event(kind: String, key: String, data: ByteArray) {
                replies.write(
                    ("evt\t$kind\t$key\t${SessionCodec.b64(data)}\n").toByteArray(Charsets.UTF_8),
                )
                replies.flush()
            }
            when (op) {
                SessionCodec.OP_PING -> reply(0, "pong")
                SessionCodec.OP_PTY_SPAWN -> {
                    val name = SessionCodec.unb64(args[0])
                    reply(0, "777")
                    // Echo a binary-unsafe chunk (0xFF survives framing).
                    event("pty", name, byteArrayOf(0x1b.toByte(), '['.code.toByte(), '3'.code.toByte(), '2'.code.toByte(), 'm'.code.toByte(), 0xFF.toByte()))
                }
                SessionCodec.OP_PTY_WRITE -> reply(0, "5")
                SessionCodec.OP_PTY_RESIZE -> reply(0, "")
                SessionCodec.OP_PTY_SIGNAL -> {
                    val name = SessionCodec.unb64(args[0])
                    reply(0, "")
                    event("ptyexit", name, "-9".toByteArray())
                }
                SessionCodec.OP_PTY_CLOSE -> reply(0, "")
                else -> reply(127, "unknown op: $op")
            }
        }

        override fun getOutputStream(): OutputStream = hostOut
        override fun getInputStream(): InputStream = hostIn
        override fun getErrorStream(): InputStream = InputStream.nullInputStream()
        override fun waitFor(): Int = 0
        override fun exitValue(): Int = 0
        override fun destroy() = Unit
    }

    private fun awaitEvent(session: GuestSession, name: String, timeoutMs: Long = 5_000): ByteArray? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            session.ptyRead(name, 100)?.let { return it }
        }
        return null
    }

    @Test
    fun `pty events route to the named channel with bytes intact`() = runBlocking {
        val session = GuestSession(FakeDaemon(), EngineChoice.SHROOT, null)
        session.startReader()

        val pid = session.ptySpawn(
            name = "term-1",
            argv = listOf("sh"),
            env = mapOf("TERM" to "xterm-256color"),
            cwd = "/root",
            rows = 24,
            cols = 80,
        )
        assertEquals(777L, pid)

        val chunk = awaitEvent(session, "term-1")
        assertTrue("chunk arrived", chunk != null)
        assertArrayEquals(
            byteArrayOf(0x1b.toByte(), '['.code.toByte(), '3'.code.toByte(), '2'.code.toByte(), 'm'.code.toByte(), 0xFF.toByte()),
            chunk,
        )

        session.ptyWrite("term-1", "x".toByteArray())
        session.ptyResize("term-1", 30, 100)
        session.ptySignal("term-1", 9)
        val exit = session.ptyWaitFor("term-1", 5_000)
        assertEquals(-9, exit)
        session.ptyClose("term-1")
        assertNull(session.ptyRead("nope", 10))
    }

    @Test
    fun `session backend maps handles reads bytes and reaps exit`() = runBlocking {
        val session = GuestSession(FakeDaemon(), EngineChoice.SHROOT, null)
        session.startReader()
        val backend = SessionPtyBackend(session)

        val process = backend.spawn(
            argv = arrayOf("sh"),
            cwd = "/root",
            envp = arrayOf("TERM=xterm-256color"),
            rows = 24,
            cols = 80,
        )
        assertEquals(777, process.pid)
        assertTrue("handle assigned", process.masterFd > 0)

        val buffer = ByteArray(64)
        val n = backend.read(process.masterFd, buffer)
        assertTrue("read got bytes", n > 0)
        assertEquals(0x1b.toByte(), buffer[0])
        assertEquals(0xFF.toByte(), buffer[n - 1])

        assertEquals(5, backend.write(process.masterFd, "hello".toByteArray(), 0, 5))
        assertTrue(backend.resize(process.masterFd, 30, 100))
        backend.signal(process.pid, 9)
        assertEquals(-9, backend.waitFor(process.pid))
        backend.close(process.masterFd)

        // Reads after close are EOF, never a crash.
        assertEquals(-1, backend.read(process.masterFd, buffer))
    }
}
