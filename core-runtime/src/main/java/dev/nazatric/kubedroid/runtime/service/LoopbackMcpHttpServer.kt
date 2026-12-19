package dev.nazatric.kubedroid.runtime.service

import dev.nazatric.kubedroid.agent.DiagnosticLogSink
import dev.nazatric.kubedroid.agent.mcp.McpProtocolHandler
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking

/** Authenticated MCP HTTP endpoint that is intentionally bound only to IPv4 loopback. */
class LoopbackMcpHttpServer(
    private val handler: McpProtocolHandler,
    private val maxBodyBytes: Int = DEFAULT_MAX_BODY_BYTES,
    private val diagnostics: DiagnosticLogSink? = null,
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val clients = ConcurrentHashMap.newKeySet<Socket>()
    private val executor = ThreadPoolExecutor(
        MCP_WORKER_COUNT,
        MCP_WORKER_COUNT,
        0L,
        TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(MCP_QUEUE_CAPACITY),
        { task -> Thread(task, "kubedroid-mcp-client").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy(),
    )
    private var socket: ServerSocket? = null
    private var acceptThread: Thread? = null
    @Volatile private var bearerToken: String? = null

    data class Endpoint(val port: Int, val bearerToken: String)

    @Synchronized
    fun start(): Endpoint {
        check(!closed.get()) { "MCP server is closed" }
        check(socket == null) { "MCP server is already started" }
        val server = ServerSocket(0, 16, java.net.InetAddress.getByName("127.0.0.1"))
        val token = ByteArray(TOKEN_BYTES).also(SecureRandom()::nextBytes).let(Base64.getUrlEncoder().withoutPadding()::encodeToString)
        socket = server
        bearerToken = token
        diagnostics?.event("mcp", "server_started", "loopback=true")
        acceptThread = Thread({ accept(server) }, "kubedroid-mcp-http").apply { isDaemon = true; start() }
        return Endpoint(server.localPort, token)
    }

    private fun accept(server: ServerSocket) {
        while (!closed.get()) {
            try {
                val client = server.accept()
                clients.add(client)
                try {
                    executor.execute { serve(client) }
                } catch (_: RejectedExecutionException) {
                    clients.remove(client)
                    runCatching { client.close() }
                }
            } catch (_: SocketException) {
                if (!closed.get()) {
                    closed.set(true)
                    bearerToken = null
                    runCatching { server.close() }
                    clients.toList().forEach { client -> runCatching { client.close() } }
                    executor.shutdownNow()
                    diagnostics?.critical("mcp", "accept_loop_stopped", "socket_error=true")
                }
                return
            }
        }
    }

    private fun serve(client: Socket) {
        try {
            client.use { connection ->
            connection.soTimeout = SOCKET_TIMEOUT_MS
            val input = BufferedInputStream(connection.getInputStream())
            val output = BufferedOutputStream(connection.getOutputStream())
            val headerLines = mutableListOf<String>()
            var headerBytes = 0
            while (true) {
                val line = readLine(input, MAX_HEADER_BYTES - headerBytes) ?: return
                headerBytes += line.length + 2
                if (headerBytes > MAX_HEADER_BYTES) { respond(output, 431, "Request Header Fields Too Large"); return }
                if (line.isEmpty()) break
                headerLines += line
            }
            val request = headerLines.firstOrNull()?.split(' ').orEmpty()
            val headers = headerLines.drop(1).mapNotNull { line ->
                val at = line.indexOf(':'); if (at <= 0) null else line.substring(0, at).trim().lowercase() to line.substring(at + 1).trim()
            }.toMap()
            if (request.size < 2 || request[0] != "POST" || request[1] != "/mcp") { respond(output, 404, "Not Found"); return }
            val origin = headers["origin"]
            if (origin != null && origin !in ALLOWED_ORIGINS) { respond(output, 403, "Forbidden"); return }
            val suppliedToken = headers["authorization"].orEmpty().toByteArray(Charsets.US_ASCII)
            val expectedToken = "Bearer ${bearerToken.orEmpty()}".toByteArray(Charsets.US_ASCII)
            if (!MessageDigest.isEqual(suppliedToken, expectedToken)) { respond(output, 401, "Unauthorized"); return }
            val length = headers["content-length"]?.toIntOrNull()
            if (length == null || length < 0 || length > maxBodyBytes) { respond(output, 413, "Payload Too Large"); return }
            val body = ByteArray(length)
            var offset = 0
            while (offset < length) {
                val count = input.read(body, offset, length - offset)
                if (count < 0) { respond(output, 400, "Bad Request"); return }
                offset += count
            }
            val result = runCatching { runBlocking { handler.handle(body.toString(Charsets.UTF_8)) } }
                .onFailure { diagnostics?.critical("mcp", "request_failed", "type=${it.javaClass.simpleName.take(64)}") }
                .getOrElse { "{}" }
            if (result.isEmpty()) { respond(output, 202, "Accepted"); return }
            val bytes = result.toByteArray(Charsets.UTF_8)
            output.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
            output.write(bytes); output.flush()
            }
        } catch (failure: Exception) {
            diagnostics?.event("mcp", "client_io_failed", "type=${failure.javaClass.simpleName.take(64)}")
        } finally {
            clients.remove(client)
        }
    }

    private fun readLine(input: BufferedInputStream, maxBytes: Int): String? {
        val bytes = ArrayList<Byte>()
        while (bytes.size <= maxBytes) {
            val value = input.read()
            if (value < 0) return if (bytes.isEmpty()) null else bytes.toByteArray().toString(Charsets.US_ASCII)
            if (value == '\n'.code) {
                if (bytes.lastOrNull() == '\r'.code.toByte()) bytes.removeAt(bytes.lastIndex)
                return bytes.toByteArray().toString(Charsets.US_ASCII)
            }
            bytes += value.toByte()
        }
        return "x".repeat(maxBytes + 1)
    }

    private fun respond(output: BufferedOutputStream, status: Int, message: String) {
        val bytes = "{\"error\":\"$message\"}".toByteArray(Charsets.UTF_8)
        output.write("HTTP/1.1 $status $message\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
        output.write(bytes); output.flush()
    }

    @Synchronized override fun close() {
        if (!closed.compareAndSet(false, true)) return
        bearerToken = null
        runCatching { socket?.close() }
        socket = null
        clients.toList().forEach { client -> runCatching { client.close() } }
        executor.shutdownNow()
        if (Thread.currentThread() !== acceptThread) {
            runCatching { acceptThread?.join(SHUTDOWN_WAIT_MS) }
        }
        runCatching { executor.awaitTermination(SHUTDOWN_WAIT_MS, TimeUnit.MILLISECONDS) }
        diagnostics?.event("mcp", "server_stopped", "")
    }

    companion object {
        const val DEFAULT_MAX_BODY_BYTES = 1024 * 1024
        private const val TOKEN_BYTES = 32
        private const val MAX_HEADER_BYTES = 16 * 1024
        private const val SOCKET_TIMEOUT_MS = 5_000
        private const val MCP_WORKER_COUNT = 4
        private const val MCP_QUEUE_CAPACITY = 16
        private const val SHUTDOWN_WAIT_MS = 1_000L
        private val ALLOWED_ORIGINS = setOf("http://localhost", "http://127.0.0.1")
    }
}
