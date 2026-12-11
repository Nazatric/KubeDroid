package ai.kubedroid.core.apksandbox

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Wire protocol between the MCP tool handlers and [SandboxUiAgent] over a
 * local socket (`kubedroid-apk-agent`). One JSON object per line, both
 * directions — deliberately dumb so it stays trivially unit testable and
 * debuggable with `cat`-style tooling.
 *
 * One flat request class (an `op` discriminator plus per-op fields) instead
 * of a sealed hierarchy: identical wire behavior, zero polymorphic
 * serialization machinery, and every field round-trip testable.
 * No Android types cross this boundary.
 */
object AgentProtocol {
    const val SOCKET_NAME = "kubedroid-apk-agent"

    @Serializable
    data class Request(
        val id: String,
        /** One of: snapshot, diff, tap, swipe, type, key, screenshot, status. */
        val op: String,
        val x: Int = 0,
        val y: Int = 0,
        val x1: Int = 0,
        val y1: Int = 0,
        val x2: Int = 0,
        val y2: Int = 0,
        val durationMs: Long = 300,
        val text: String = "",
        val keyCode: Int = 0,
        val metaState: Int = 0,
        val maxWidth: Int = 800,
    )

    @Serializable
    data class Response(
        val id: String,
        val ok: Boolean,
        /** Snapshot payload, base64 image, diff wire, status JSON. */
        val payload: String = "",
        /** Present when [ok] is false. */
        val message: String = "",
    )

    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun ok(id: String, payload: String): Response = Response(id, true, payload = payload)

    fun error(id: String, message: String): Response =
        Response(id, false, message = message)

    /** Request line → object. Throws [kotlinx.serialization.SerializationException]. */
    fun decodeRequest(line: String): Request =
        json.decodeFromString(Request.serializer(), line)

    fun encodeRequest(request: Request): String =
        json.encodeToString(Request.serializer(), request)

    fun decodeResponse(line: String): Response =
        json.decodeFromString(Response.serializer(), line)

    fun encodeResponse(response: Response): String =
        json.encodeToString(Response.serializer(), response)
}
