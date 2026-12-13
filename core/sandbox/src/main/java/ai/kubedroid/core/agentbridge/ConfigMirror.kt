package ai.kubedroid.core.agentbridge

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Non-destructive deep-merge for agent config files (ARCHITECTURE §5,
 * "Shared brain config mirror"): we own exactly our subtree — `mcp.kubedroid`
 * for OpenCode, `mcpServers.kubedroid` for Claude — and every sibling key,
 * however deeply nested, survives byte-for-byte at the JSON level.
 */
object ConfigMirror {

    /** Returns a copy of [root] with [value] placed at [path], creating missing objects. */
    fun putPath(root: JsonObject, path: List<String>, value: JsonObject): JsonObject {
        require(path.isNotEmpty()) { "path must not be empty" }
        val key = path.first()
        val existing = root[key]
        val child: JsonObject = if (path.size == 1) {
            value
        } else {
            val base = existing as? JsonObject ?: buildJsonObject { }
            putPath(base, path.drop(1), value)
        }
        return JsonObject(root.toMutableMap().apply { put(key, child) })
    }

    /**
     * Remote MCP server entry in OpenCode v2.5.1's `mcp.servers.<name>`
     * shape — validated against the pinned schema
     * (`packages/schema/src/mcp.ts` RemoteConfig + the v2.5.1 docs field
     * table): `type`/`url` required, `headers` string map, `oauth: false`
     * because our endpoint authenticates with a Bearer header only (an
     * OAuth probe against it fails → "MCP server failed: kubedroid").
     * No unknown fields.
     */
    fun opencodeMcpEntry(url: String, token: String): JsonObject = buildJsonObject {
        put("type", "remote")
        put("url", url)
        put(
            "headers",
            buildJsonObject { put("Authorization", "Bearer $token") },
        )
        put("oauth", false)
    }

    /** MCP server entry in Claude's `.mcp.json` `mcpServers.<name>` shape. */
    fun claudeMcpEntry(url: String, token: String): JsonObject = buildJsonObject {
        put("type", "http")
        put("url", url)
        put(
            "headers",
            buildJsonObject { put("Authorization", "Bearer $token") },
        )
    }

    /** Stable rendering so config writes are diff-friendly. */
    fun render(root: JsonObject): String = root.toString()

    /** Reads a JSON object from text, or an empty object when it is absent/corrupt. */
    fun parseOrEmpty(text: String?, json: kotlinx.serialization.json.Json): JsonObject = try {
        json.parseToJsonElement(text ?: "{}").jsonObject
    } catch (_: Exception) {
        buildJsonObject { }
    }

    /** True when [needle] is a primitive equal to [expected] — used for key probes. */
    fun hasPrimitive(root: JsonObject, key: String, expected: String): Boolean {
        val value = root[key] as? JsonPrimitive ?: return false
        return value.content == expected
    }
}
