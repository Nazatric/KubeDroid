package ai.kubedroid.core.apksandbox

import kotlinx.serialization.PolymorphicSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.subclass

/**
 * Wire protocol between the MCP tool handlers and [SandboxUiAgent] over a
 * local socket (`kubedroid-apk-agent`). One JSON object per line, both
 * directions — deliberately dumb so it stays trivially unit testable and
 * debuggable with `cat`-style tooling.
 *
 * Pure JVM: no Android types cross this boundary; the agent serializes
 * views to [SnapshotNode]s before replying.
 */
object AgentProtocol {
    const val SOCKET_NAME = "kubedroid-apk-agent"

    /**
     * Explicit polymorphic registration: the sealed parents declare no
     * generated `serializer()` in this setup, so every subclass is bound
     * by hand — compile-time checked, no reflection at runtime.
     */
    private val module = SerializersModule {
        subclass(Request.Snapshot::class)
        subclass(Request.SnapshotDiff::class)
        subclass(Request.Tap::class)
        subclass(Request.Swipe::class)
        subclass(Request.Type::class)
        subclass(Request.Key::class)
        subclass(Request.Screenshot::class)
        subclass(Request.Status::class)
        subclass(Response.Ok::class)
        subclass(Response.Error::class)
    }

    private val requestSerializer = PolymorphicSerializer(Request::class)
    private val responseSerializer = PolymorphicSerializer(Response::class)

    val json = Json {
        serializersModule = module
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    sealed interface Request {
        val id: String

        /** Full `@eN` snapshot of the resumed activity. */
        @Serializable
        data class Snapshot(override val id: String) : Request

        /** Snapshot diffed against the previous one (+/-/~ lines only). */
        @Serializable
        data class SnapshotDiff(override val id: String) : Request

        @Serializable
        data class Tap(override val id: String, val x: Int, val y: Int) : Request

        @Serializable
        data class Swipe(
            override val id: String,
            val x1: Int,
            val y1: Int,
            val x2: Int,
            val y2: Int,
            val durationMs: Long = 300,
        ) : Request

        @Serializable
        data class Type(override val id: String, val text: String) : Request

        /** KeyEvent; modifiers as Android KeyEvent.META_* bits. */
        @Serializable
        data class Key(override val id: String, val keyCode: Int, val metaState: Int = 0) : Request

        @Serializable
        data class Screenshot(override val id: String, val maxWidth: Int = 800) : Request

        /** Which activity/package is resumed right now (or `none`). */
        @Serializable
        data class Status(override val id: String) : Request
    }

    sealed interface Response {
        val id: String

        @Serializable
        data class Ok(
            override val id: String,
            /** Snapshot payload, base64 image, status JSON — shape per request. */
            val payload: String = "",
        ) : Response

        @Serializable
        data class Error(override val id: String, val message: String) : Response
    }

    /** Request line → object. Throws [kotlinx.serialization.SerializationException]. */
    fun decodeRequest(line: String): Request =
        json.decodeFromString(requestSerializer, line)

    fun encodeRequest(request: Request): String =
        json.encodeToString(requestSerializer, request)

    fun decodeResponse(line: String): Response =
        json.decodeFromString(responseSerializer, line)

    fun encodeResponse(response: Response): String =
        json.encodeToString(responseSerializer, response)
}
