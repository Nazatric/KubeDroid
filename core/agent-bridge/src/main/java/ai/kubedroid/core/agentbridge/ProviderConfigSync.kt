package ai.kubedroid.core.agentbridge

import ai.kubedroid.core.data.VaultKeys
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Multi-provider key injection (M3 device fix): vault secrets become
 * environment variables for the OpenCode serve process and a non-destructive
 * `provider` subtree merge into `~/.config/opencode/opencode.json`.
 *
 * The merge runs **inside the container** with `jq` (pinned in TOOLSET):
 * `existing.provider * ours.provider` — jq's object deep-merge keeps every
 * sibling key byte-for-byte and only upserts the leaves we own. A corrupt
 * config file is left untouched (`provider_config=skipped_corrupt`), never
 * destroyed. Claude Code reads `ANTHROPIC_API_KEY` from the same vault via
 * [ClaudeCodeAdapter] at spawn time.
 */
object ProviderConfigSync {

    /** OpenCode config id for the user's custom OpenAI-compatible endpoint. */
    const val CUSTOM_PROVIDER_ID = "kubedroid-custom"

    const val MERGED_MARKER = "provider_config=merged"
    const val CORRUPT_MARKER = "provider_config=skipped_corrupt"

    /**
     * Environment for the serve process: standard ai-sdk provider key names
     * only when the vault actually holds a non-blank value.
     */
    fun providerEnv(vaultValues: Map<String, String>): Map<String, String> {
        val env = linkedMapOf<String, String>()
        fun put(vaultKey: String, vararg envNames: String) {
            val value = vaultValues[vaultKey]?.takeIf { it.isNotBlank() } ?: return
            for (name in envNames) env[name] = value
        }
        put(VaultKeys.ANTHROPIC_API_KEY, "ANTHROPIC_API_KEY")
        put(VaultKeys.OPENAI_API_KEY, "OPENAI_API_KEY")
        put(VaultKeys.DEEPSEEK_API_KEY, "DEEPSEEK_API_KEY")
        put(VaultKeys.OPENROUTER_API_KEY, "OPENROUTER_API_KEY")
        // ai-sdk's google provider accepts either name.
        put(VaultKeys.GEMINI_API_KEY, "GEMINI_API_KEY", "GOOGLE_GENERATIVE_AI_API_KEY")
        // P0-6: GitHub key (API-key row or device-flow account marker).
        put(VaultKeys.GITHUB_API_KEY, "GITHUB_TOKEN", "GITHUB_API_KEY")
        return env
    }

    /**
     * The `provider` subtree to deep-merge at `opencode.json.provider`.
     * Keys map to OpenCode's built-in provider ids; the custom endpoint gets
     * a namespaced id the user/AI may edit freely (we only upsert it).
     */
    fun providerBlock(vaultValues: Map<String, String>): JsonObject = buildJsonObject {
        fun builtin(vaultKey: String, providerId: String) {
            val key = vaultValues[vaultKey]?.takeIf { it.isNotBlank() } ?: return
            put(
                providerId,
                buildJsonObject {
                    put("options", buildJsonObject { put("apiKey", key) })
                },
            )
        }
        builtin(VaultKeys.ANTHROPIC_API_KEY, "anthropic")
        builtin(VaultKeys.OPENAI_API_KEY, "openai")
        builtin(VaultKeys.DEEPSEEK_API_KEY, "deepseek")
        builtin(VaultKeys.OPENROUTER_API_KEY, "openrouter")
        builtin(VaultKeys.GEMINI_API_KEY, "google")

        val baseUrl = vaultValues[VaultKeys.CUSTOM_OPENAI_BASE_URL]?.takeIf { it.isNotBlank() }
        if (baseUrl != null) {
            val apiKey = vaultValues[VaultKeys.CUSTOM_OPENAI_API_KEY]?.takeIf { it.isNotBlank() }
            put(
                CUSTOM_PROVIDER_ID,
                buildJsonObject {
                    put("npm", "@ai-sdk/openai-compatible")
                    put("name", "KubeDroid Custom")
                    put(
                        "options",
                        buildJsonObject {
                            put("baseURL", baseUrl)
                            if (apiKey != null) put("apiKey", apiKey)
                        },
                    )
                },
            )
        }
    }

    /** True when [providerBlock] has anything to merge. */
    fun hasEntries(block: JsonObject): Boolean = block.isNotEmpty()

    /**
     * In-container merge script. `jq` is verified by the TOOLSET stage.
     * `$KUBE_PROVIDER_JSON` carries the [providerBlock] wrapper
     * (`{"provider": {...}}`) as an environment variable — no shell quoting
     * hazards, JSON travels verbatim.
     */
    fun mergeScript(configPath: String = "\$HOME/.config/opencode/opencode.json"): String = buildString {
        append("set -e\n")
        append("f=\"").append(configPath).append("\"\n")
        append("mkdir -p \"\$(dirname \"\$f\")\"\n")
        append("[ -s \"\$f\" ] || printf '{}' > \"\$f\"\n")
        // A corrupt file is the user's — leave it alone and say so.
        append("if ! jq -e . \"\$f\" >/dev/null 2>&1; then echo ")
        append(CORRUPT_MARKER)
        append("; exit 0; fi\n")
        append("tmp=\"\$f.kubedroid.tmp\"\n")
        append("printf '%s' \"\$KUBE_PROVIDER_JSON\" | ")
        append("jq -s '.[0].provider = ((.[0].provider // {}) * (.[1].provider // {})) | .[0]' ")
        append("\"\$f\" - > \"\$tmp\"\n")
        append("mv \"\$tmp\" \"\$f\"\n")
        append("echo ")
        append(MERGED_MARKER)
        append("\n")
    }

    /** Wrapper payload for the `KUBE_PROVIDER_JSON` env var. */
    fun mergePayload(block: JsonObject): String =
        JsonObject(mapOf("provider" to block)).toString()
}
