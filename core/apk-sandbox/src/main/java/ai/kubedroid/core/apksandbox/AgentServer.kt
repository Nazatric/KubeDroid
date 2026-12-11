package ai.kubedroid.core.apksandbox

import android.net.LocalServerSocket
import android.net.LocalSocket
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import kotlinx.coroutines.runBlocking

/**
 * Local-socket server exposing [SandboxUiAgent] to the MCP tool handlers.
 * One request per connection, one JSON line each way — the boundary keeps
 * the tool plane decoupled from the agent (and stays correct even if the
 * engine ever moves guest activities out of the host process).
 */
object AgentServer {
    @Volatile
    private var thread: Thread? = null

    /** Idempotent; called from [ApkSandbox.onCreate]. */
    @Synchronized
    fun ensureStarted() {
        if (thread?.isAlive == true) return
        thread = Thread({
            try {
                loop()
            } catch (t: Throwable) {
                android.util.Log.e("KubeDroidApkAgent", "agent server died", t)
            }
        }, "apk-agent-server").apply {
            isDaemon = true
            start()
        }
    }

    val isRunning: Boolean get() = thread?.isAlive == true

    private fun loop() {
        val server = LocalServerSocket(AgentProtocol.SOCKET_NAME)
        while (true) {
            val client = server.accept() ?: break
            client.use { socket -> handle(socket) }
        }
    }

    private fun handle(socket: LocalSocket) {
        try {
            val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
            val writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8))
            val line = reader.readLine() ?: return
            val response = try {
                runBlocking { dispatch(AgentProtocol.decodeRequest(line)) }
            } catch (t: Throwable) {
                AgentProtocol.Response.Error("?", t.message ?: t::class.java.simpleName)
            }
            writer.write(AgentProtocol.encodeResponse(response))
            writer.newLine()
            writer.flush()
        } catch (t: Throwable) {
            android.util.Log.e("KubeDroidApkAgent", "request handling failed", t)
        }
    }

    private suspend fun dispatch(request: AgentProtocol.Request): AgentProtocol.Response {
        val ok: (String) -> AgentProtocol.Response = { payload ->
            AgentProtocol.Response.Ok(request.id, payload)
        }
        return try {
            when (request) {
                is AgentProtocol.Request.Snapshot -> ok(SandboxUiAgent.snapshot().toWire())
                is AgentProtocol.Request.SnapshotDiff -> {
                    val result = SandboxUiAgent.snapshotDiff()
                    ok(diffPayload(result.previousActivity, result.snapshot, result.diff).toWire())
                }
                is AgentProtocol.Request.Tap -> ok(actionDiff {
                    SandboxUiAgent.tap(request.x, request.y)
                })
                is AgentProtocol.Request.Swipe -> ok(actionDiff {
                    SandboxUiAgent.swipe(
                        request.x1, request.y1, request.x2, request.y2, request.durationMs,
                    )
                })
                is AgentProtocol.Request.Type -> ok(actionDiff { SandboxUiAgent.type(request.text) })
                is AgentProtocol.Request.Key -> ok(actionDiff {
                    SandboxUiAgent.key(request.keyCode, request.metaState)
                })
                is AgentProtocol.Request.Screenshot -> ok(SandboxUiAgent.screenshot(request.maxWidth).first)
                is AgentProtocol.Request.Status -> ok(SandboxUiAgent.statusJson())
            }
        } catch (t: Throwable) {
            AgentProtocol.Response.Error(request.id, t.message ?: t::class.java.simpleName)
        }
    }
}

/** Diff payload: activity header + `+`/`-`/`~` lines (spec: nothing else). */
data class DiffPayload(val header: String, val lines: List<String>) {
    fun toWire(): String = buildString {
        append("{\"header\":")
        append(header.toJsonString())
        append(",\"lines\":[")
        lines.forEachIndexed { index, line ->
            if (index > 0) append(',')
            append(line.toJsonString())
        }
        append("]}")
    }

    private fun String.toJsonString(): String = buildString {
        append('"')
        for (ch in this@toJsonString) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
        append('"')
    }
}

private fun diffPayload(
    previousActivity: String?,
    snapshot: Snapshot,
    diff: DiffEngine.Diff?,
): DiffPayload = DiffPayload(
    header = DiffEngine.activityHeader(previousActivity, snapshot.activity),
    lines = diff?.lines() ?: emptyList(),
)

/** Runs an injected action, then reports the header + ref diff it caused. */
private suspend fun actionDiff(action: suspend () -> String): String {
    action()
    val result = SandboxUiAgent.snapshotDiff()
    return diffPayload(result.previousActivity, result.snapshot, result.diff).toWire()
}
