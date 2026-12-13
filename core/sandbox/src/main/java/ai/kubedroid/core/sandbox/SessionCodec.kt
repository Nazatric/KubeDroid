package ai.kubedroid.core.sandbox

import java.util.Base64

/**
 * Line framing for the single-session guest multiplexer (M6 device bug:
 * concurrent `shroot exec` processes collide on the store lease with
 * `Device or resource busy (errno=16)`).
 *
 * Everything is tab-separated; every variable string travels base64 so
 * scripts, env values and NDJSON lines can never break the frame:
 *
 * ```
 * req  <id> <op> <arg…>            host → daemon
 * res  <id> <code> <b64 payload>   daemon → host (one per request)
 * evt  <kind> <key> <b64 data>     daemon → host (streamed, unordered)
 * ```
 *
 * Event kinds: `line` (exec output line, key = request id), `out`/`err`
 * (named child stream, key = child name), `exit` (named child exited,
 * data = exit code), `pty` (raw PTY chunk, key = pty name, binary-safe
 * via [Event.bytes]), `ptyexit` (PTY child exited, data = exit code).
 */
object SessionCodec {

    const val OP_PING = "ping"
    const val OP_EXEC = "exec"
    const val OP_SPAWN = "spawn"
    const val OP_KILL = "kill"
    const val OP_STATUS = "status"
    const val OP_WRITE = "write"
    const val OP_CLOSE_STDIN = "close_stdin"
    const val OP_SHUTDOWN = "shutdown"
    // Terminal pivot: PTY channel for terminal tabs (one engine exec only).
    const val OP_PTY_SPAWN = "pty_spawn"
    const val OP_PTY_WRITE = "pty_write"
    const val OP_PTY_RESIZE = "pty_resize"
    const val OP_PTY_SIGNAL = "pty_signal"
    const val OP_PTY_CLOSE = "pty_close"

    /** Host-side cap mirroring [ContainerRunner]'s MAX_CAPTURE. */
    const val MAX_PAYLOAD = 32 * 1024

    fun b64(data: String): String = b64(data.toByteArray(Charsets.UTF_8))

    fun b64(data: ByteArray): String = Base64.getEncoder().encodeToString(data)

    fun unb64(data: String): String =
        String(Base64.getDecoder().decode(data.toByteArray(Charsets.US_ASCII)), Charsets.UTF_8)

    fun request(id: Long, op: String, args: List<String>): String = buildString {
        append("req\t").append(id).append('\t').append(op)
        for (arg in args) {
            append('\t').append(arg)
        }
    }

    fun encodeArgs(vararg args: String): List<String> = args.map { b64(it) }

    /** Parsed `res` line. */
    data class Reply(val id: Long, val code: Int, val payload: String)

    /**
     * Parsed `evt` line. The payload stays base64 until asked for so PTY
     * chunks survive byte-for-byte ([bytes]) while text consumers keep
     * the UTF-8 view ([data]).
     */
    data class Event(val kind: String, val key: String, val b64: String) {
        val bytes: ByteArray
            get() = Base64.getDecoder().decode(b64.toByteArray(Charsets.US_ASCII))

        val data: String
            get() = runCatching { String(bytes, Charsets.UTF_8) }.getOrDefault("")
    }

    /** Returns a [Reply], an [Event], or null for an unparsable line. */
    fun parse(line: String): Any? {
        val parts = line.split('\t')
        return when {
            parts.size >= 4 && parts[0] == "res" -> {
                val id = parts[1].toLongOrNull() ?: return null
                val code = parts[2].toIntOrNull() ?: return null
                Reply(id, code, runCatching { unb64(parts[3]) }.getOrDefault(""))
            }
            parts.size >= 4 && parts[0] == "evt" -> {
                // Raw b64 kept: PTY events carry arbitrary binary.
                Event(parts[1], parts[2], parts[3])
            }
            else -> null
        }
    }
}
