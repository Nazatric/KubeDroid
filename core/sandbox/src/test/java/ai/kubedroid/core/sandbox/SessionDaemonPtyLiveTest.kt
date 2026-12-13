package ai.kubedroid.core.sandbox

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Live gate: runs the REAL embedded sessiond.py under the runner's
 * python3 and drives the PTY channel over the wire — spawn a tty child,
 * observe echoed input as binary `pty` events, resize (TIOCSWINSZ),
 * signal, and reap through `ptyexit`. This is the M6-safe path every
 * terminal tab uses on device.
 */
class SessionDaemonPtyLiveTest {

    private lateinit var process: Process
    private lateinit var writer: BufferedWriter
    private val inbox = LinkedBlockingQueue<Any>()
    private var nextId = 1L

    @org.junit.After
    fun stopDaemon() {
        runCatching {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    @Before
    fun startDaemon() {
        val probe = runCatching {
            ProcessBuilder("python3", "--version").start().waitFor()
        }.getOrDefault(-1)
        assumeTrue("python3 not available on this host", probe == 0)

        process = ProcessBuilder("python3", "-u", "-c", SessionDaemon.SOURCE)
            .redirectErrorStream(true)
            .start()
        writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
        Thread {
            try {
                BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        SessionCodec.parse(line)?.let { inbox.put(it) }
                    }
                }
            } catch (_: Exception) {
                // Stream closed with the process.
            }
        }.apply { isDaemon = true; name = "sessiond-live-reader"; start() }
    }

    private fun request(op: String, args: List<String>, timeoutMs: Long = 10_000): SessionCodec.Reply {
        val id = nextId++
        writer.write(SessionCodec.request(id, op, args))
        writer.write("\n")
        writer.flush()
        val deadline = System.currentTimeMillis() + timeoutMs
        val deferred = mutableListOf<Any>()
        try {
            while (System.currentTimeMillis() < deadline) {
                val msg = inbox.poll(200, TimeUnit.MILLISECONDS) ?: continue
                if (msg is SessionCodec.Reply && msg.id == id) return msg
                // Events seen while waiting belong to later assertions.
                deferred += msg
            }
            throw AssertionError("no reply for $op within ${timeoutMs}ms")
        } finally {
            if (deferred.isNotEmpty()) inbox.addAll(deferred)
        }
    }

    private fun nextEvent(timeoutMs: Long = 10_000): SessionCodec.Event {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val msg = inbox.poll(200, TimeUnit.MILLISECONDS) ?: continue
            if (msg is SessionCodec.Event) return msg
        }
        throw AssertionError("no event within ${timeoutMs}ms")
    }

    private fun awaitEvent(kind: String, key: String, timeoutMs: Long = 10_000): SessionCodec.Event {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val msg = inbox.poll(200, TimeUnit.MILLISECONDS) ?: continue
            if (msg is SessionCodec.Event && msg.kind == kind && msg.key == key) return msg
        }
        throw AssertionError("no $kind/$key event within ${timeoutMs}ms")
    }

    @Test
    fun `ping pty spawn echo resize signal reap`() {
        // ping — round trip sanity
        val pong = request(SessionCodec.OP_PING, emptyList())
        assertEquals(0, pong.code)
        assertEquals("pong", pong.payload)

        // pty_spawn: a real tty child (sh) on a fresh PTY
        val spawn = request(
            SessionCodec.OP_PTY_SPAWN,
            listOf(
                SessionCodec.b64("t1"),
                "1",
                SessionCodec.b64("cat"),
                "0", // env count (daemon env only)
                SessionCodec.b64("/tmp"),
                "24",
                "80",
            ),
        )
        assertEquals("pty_spawn: ${spawn.payload}", 0, spawn.code)
        val pid = spawn.payload.toInt()
        assertTrue("pid assigned", pid > 0)

        // write input through the master → child echoes a framed reply
        val write = request(
            SessionCodec.OP_PTY_WRITE,
            listOf(SessionCodec.b64("t1"), SessionCodec.b64("hello-pty\n")),
        )
        assertEquals(0, write.code)

        // binary-safe pty event carrying the child's output
        val out = awaitEvent("pty", "t1")
        assertTrue(
            "event carries echoed/written payload, got: ${out.data}",
            out.data.contains("hello-pty"),
        )
        // raw bytes survive even if the chunk were non-UTF8
        assertTrue("bytes mirror data", out.bytes.isNotEmpty())

        // TIOCSWINSZ resize
        val resize = request(
            SessionCodec.OP_PTY_RESIZE,
            listOf(SessionCodec.b64("t1"), "30", "100"),
        )
        assertEquals(0, resize.code)

        // kill → ptyexit carries the signal-decoded code (-9)
        val signal = request(
            SessionCodec.OP_PTY_SIGNAL,
            listOf(SessionCodec.b64("t1"), "9"),
        )
        assertEquals(0, signal.code)
        val exit = awaitEvent("ptyexit", "t1")
        assertEquals("-9", exit.data)

        // close is idempotent after death
        val close = request(SessionCodec.OP_PTY_CLOSE, listOf(SessionCodec.b64("t1")))
        assertEquals(0, close.code)

        // unknown pty names fail loudly, never hang
        val missing = request(
            SessionCodec.OP_PTY_WRITE,
            listOf(SessionCodec.b64("nope"), SessionCodec.b64("x")),
        )
        assertTrue("missing pty errors", missing.code != 0)

        request(SessionCodec.OP_SHUTDOWN, emptyList())
    }

    @Test
    fun `spawn rejects duplicate live names`() {
        val first = request(
            SessionCodec.OP_PTY_SPAWN,
            listOf(
                SessionCodec.b64("dup"),
                "1",
                SessionCodec.b64("sleep"),
                SessionCodec.b64("30"),
                "0",
                SessionCodec.b64("/tmp"),
                "24",
                "80",
            ),
        )
        assertEquals(0, first.code)
        val second = request(
            SessionCodec.OP_PTY_SPAWN,
            listOf(
                SessionCodec.b64("dup"),
                "1",
                SessionCodec.b64("sleep"),
                SessionCodec.b64("30"),
                "0",
                SessionCodec.b64("/tmp"),
                "24",
                "80",
            ),
        )
        assertTrue("duplicate rejected", second.code != 0)
        request(SessionCodec.OP_PTY_SIGNAL, listOf(SessionCodec.b64("dup"), "9"))
        request(SessionCodec.OP_SHUTDOWN, emptyList())
    }
}
