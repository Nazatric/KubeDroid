package ai.kubedroid.core.agentbridge

import ai.kubedroid.core.sandbox.ContainerRunner
import ai.kubedroid.core.sandbox.EngineChoice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Shared Brain Sync (M4): one canonical skills directory symlinked into
 * every agent's home, plus a JSON-merge of our `kubedroid-host` MCP entry
 * into both agent configs — with a **mirror** that copies any MCP server
 * the user/AI adds in one config into the other (shape-converted, never
 * overwriting an existing entry, never deleting anything).
 *
 * Every step is non-destructive: corrupt files are reported untouched,
 * our subtree (`mcp.servers.kubedroid` / `mcpServers.kubedroid`) is the
 * only thing we own, and the AI keeps full freedom to edit, add or delete
 * anything.
 *
 * OpenCode v2.5.1 reads servers from `mcp.servers.<name>` (pinned source:
 * `packages/cli/.../mcp/add.ts` writes `["mcp","servers",name]` and the
 * v2.5.1 docs show the same shape); Claude reads flat `mcpServers.<name>`.
 */
object SharedBrainSync {

    const val SHARED_SKILLS_DIR = "/root/.sandbox-shared/skills"
    const val SKILLS_MARKER = "skills_sync=ok"
    const val BRAIN_MARKER = "shared_brain=ok"
    const val CORRUPT_OPENCODE = "shared_brain=corrupt_opencode"
    const val CORRUPT_CLAUDE = "shared_brain=corrupt_claude"

    data class Report(val skills: String, val brain: String) {
        val ok: Boolean
            get() = skills == SKILLS_MARKER && brain == BRAIN_MARKER
    }

    private val _syncedKey = MutableStateFlow<String?>(null)

    /** Last `url|token` endpoint key whose sync committed into both configs. */
    val syncedKey: StateFlow<String?> = _syncedKey.asStateFlow()

    /** Called by the app watcher after [sync] reports [Report.ok]. */
    fun markSynced(key: String) {
        _syncedKey.value = key
    }

    /**
     * Spawn gate: the opencode/claude PTY must start only after the LIVE
     * port + token are on disk — OpenCode reads `opencode.json` once at
     * startup, and a stale entry from a previous boot renders the red
     * `MCP server failed: kubedroid` toast (device 00:34–00:37).
     * Returns false on timeout so a broken sync can never hang the tab.
     */
    suspend fun awaitSynced(key: String, timeoutMs: Long): Boolean =
        withTimeoutOrNull(timeoutMs) { _syncedKey.first { it == key } } != null

    /**
     * Canonical skills dir + symlinks from `~/.agents/skills`,
     * `~/.config/opencode/skills`, `~/.claude/skills`. Pre-existing real
     * directories are merged in (no-clobber) and then repointed.
     */
    fun skillsScript(): String = """
        set -e
        shared="$SHARED_SKILLS_DIR"
        mkdir -p "${'$'}shared"
        for d in /root/.agents/skills /root/.config/opencode/skills /root/.claude/skills; do
          mkdir -p "${'$'}(dirname "${'$'}d")"
          if [ -L "${'$'}d" ]; then
            [ "${'$'}(readlink "${'$'}d")" = "${'$'}shared" ] || ln -sfn "${'$'}shared" "${'$'}d"
          elif [ -d "${'$'}d" ]; then
            if cp -an "${'$'}d/." "${'$'}shared/" 2>/dev/null; then
              rm -rf "${'$'}d"
              ln -s "${'$'}shared" "${'$'}d"
            else
              echo "skills_sync=merge_failed:${'$'}d"
              exit 1
            fi
          else
            ln -s "${'$'}shared" "${'$'}d"
          fi
        done
        echo $SKILLS_MARKER
    """.trimIndent()

    /**
     * One container run: merge our MCP entry into both configs and mirror
     * every other server across, both directions, jq deep-merge semantics
     * (only absent target keys are added; existing entries always win —
     * except OUR subtree, which always takes the fresh endpoint).
     * `KUBE_MCP_OC` / `KUBE_MCP_CL` carry our entry subtrees as JSON.
     */
    fun brainScript(): String = """
        set -e
        oc="${'$'}HOME/.config/opencode/opencode.json"
        cl="${'$'}HOME/.claude/.mcp.json"
        mkdir -p "${'$'}(dirname "${'$'}oc")" "${'$'}(dirname "${'$'}cl")"
        [ -s "${'$'}oc" ] || printf '{}' > "${'$'}oc"
        [ -s "${'$'}cl" ] || printf '{}' > "${'$'}cl"
        if ! jq -e . "${'$'}oc" >/dev/null 2>&1; then echo $CORRUPT_OPENCODE; exit 0; fi
        if ! jq -e . "${'$'}cl" >/dev/null 2>&1; then echo $CORRUPT_CLAUDE; exit 0; fi
        jq -s --argjson mine "${'$'}KUBE_MCP_OC" '
          .[0] as ${'$'}oc | .[1] as ${'$'}cl |
          (${'$'}oc.mcp // {}) as ${'$'}om |
          (${'$'}om.servers // {}) as ${'$'}osrv |
          (${'$'}cl.mcpServers // {}) as ${'$'}cm |
          (${'$'}cm | to_entries
            | map(select(.key != "kubedroid"
                         and ${'$'}osrv[.key] == null
                         and ${'$'}om[.key] == null)
            | {key: .key,
               value: (if (.value.type == "http" and (.value.url // "") != "")
                       then {type: "remote", url: .value.url}
                         + (if .value.headers then {headers: .value.headers} else {} end)
                       elif (.value.type == "stdio" and (.value.command // "") != "")
                       then {type: "local", command: .value.command}
                         + (if .value.args then {args: .value.args} else {} end)
                         + (if .value.env then {env: .value.env} else {} end)
                       else empty end)})
            | from_entries) as ${'$'}mirrored |
          (${'$'}om | del(.servers, .kubedroid)) as ${'$'}rest |
          ${'$'}oc | .mcp = (${'$'}rest +
            {servers: (${'$'}osrv + ${'$'}mirrored + ${'$'}mine)})
        ' "${'$'}oc" "${'$'}cl" > "${'$'}oc.tmp" && mv "${'$'}oc.tmp" "${'$'}oc"
        jq -s --argjson mine "${'$'}KUBE_MCP_CL" '
          .[0] as ${'$'}oc | .[1] as ${'$'}cl |
          (${'$'}oc.mcp // {}) as ${'$'}om |
          (${'$'}om.servers // {}) as ${'$'}osrv |
          (${'$'}osrv + (${'$'}om | del(.servers, .kubedroid))) as ${'$'}ocAll |
          (${'$'}ocAll | to_entries
            | map(select(.key != "kubedroid"
                         and (${'$'}cl.mcpServers // {})[.key] == null)
            | {key: .key,
               value: (if (.value.type == "remote" and (.value.url // "") != "")
                       then {type: "http", url: .value.url}
                         + (if .value.headers then {headers: .value.headers} else {} end)
                       elif (.value.type == "local" and (.value.command // "") != "")
                       then {type: "stdio", command: .value.command}
                         + (if .value.args then {args: .value.args} else {} end)
                         + (if .value.env then {env: .value.env} else {} end)
                       else empty end)})
            | from_entries) as ${'$'}mirrored |
          ${'$'}cl | .mcpServers = ((${'$'}cl.mcpServers // {}) + ${'$'}mirrored + ${'$'}mine)
        ' "${'$'}oc" "${'$'}cl" > "${'$'}cl.tmp" && mv "${'$'}cl.tmp" "${'$'}cl"
        echo $BRAIN_MARKER
    """.trimIndent()

    /** `{"kubedroid": <opencode entry>}` payload for `KUBE_MCP_OC`. */
    fun opencodeMcpPayload(url: String?, token: String?): String {
        val entry = if (url != null && token != null) {
            ConfigMirror.opencodeMcpEntry(url, token)
        } else {
            JsonObject(emptyMap())
        }
        return buildJsonObject { put("kubedroid", entry) }.toString()
    }

    /** `{"kubedroid": <claude entry>}` payload for `KUBE_MCP_CL`. */
    fun claudeMcpPayload(url: String?, token: String?): String {
        val entry = if (url != null && token != null) {
            ConfigMirror.claudeMcpEntry(url, token)
        } else {
            JsonObject(emptyMap())
        }
        return buildJsonObject { put("kubedroid", entry) }.toString()
    }

    /**
     * Both config payloads, or null when the MCP host has not published
     * its endpoint yet. Device report: a null URL used to be serialized
     * as an empty `kubedroid` object, which the Inspector parses as
     * `missing url/command (type=?)` — Deferred means the existing
     * configs stay byte-for-byte untouched instead.
     */
    fun brainPayloads(url: String?, token: String?): Pair<String, String>? {
        if (url == null || token == null) return null
        return opencodeMcpPayload(url, token) to claudeMcpPayload(url, token)
    }

    /**
     * Run both syncs. Failures are captured as marker text — the caller
     * records them for `health()`; nothing throws.
     */
    suspend fun sync(
        runner: ContainerRunner,
        engine: EngineChoice,
        mcpUrl: String?,
        mcpToken: String?,
    ): Report {
        val skills = runCatching {
            val result = runner.sh(engine, skillsScript(), 15_000)
            when {
                !result.succeeded -> "skills_sync=failed(exit ${'$'}{result.exitCode}): " +
                    result.output.take(200)
                SKILLS_MARKER in result.output -> SKILLS_MARKER
                else -> "skills_sync=no_marker: ${'$'}{result.output.take(200)}"
            }
        }.getOrElse { "skills_sync=error: ${'$'}{it.message}" }

        val payloads = brainPayloads(mcpUrl, mcpToken)
        val brain = if (payloads == null) {
            // Never overwrite a good entry with `{}` — wait for the host.
            "shared_brain=deferred_no_endpoint"
        } else {
            runCatching {
                val result = runner.sh(
                    engine = engine,
                    script = brainScript(),
                    timeoutMs = 15_000,
                    extraEnv = mapOf(
                        "KUBE_MCP_OC" to payloads.first,
                        "KUBE_MCP_CL" to payloads.second,
                    ),
                )
                when {
                    !result.succeeded -> "shared_brain=failed(exit ${'$'}{result.exitCode}): " +
                        result.output.take(200)
                    CORRUPT_OPENCODE in result.output -> CORRUPT_OPENCODE
                    CORRUPT_CLAUDE in result.output -> CORRUPT_CLAUDE
                    BRAIN_MARKER in result.output -> BRAIN_MARKER
                    else -> "shared_brain=no_marker: ${'$'}{result.output.take(200)}"
                }
            }.getOrElse { "shared_brain=error: ${'$'}{it.message}" }
        }

        return Report(skills = skills, brain = brain)
    }
}
