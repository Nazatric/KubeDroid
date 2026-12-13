package ai.kubedroid.core.agentbridge

import ai.kubedroid.core.data.VaultKeys
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderConfigSyncTest {

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    @Test
    fun `provider env only includes non-blank vault values`() {
        val env = ProviderConfigSync.providerEnv(
            mapOf(
                VaultKeys.OPENAI_API_KEY to "sk-openai",
                VaultKeys.GEMINI_API_KEY to "g-key",
                VaultKeys.DEEPSEEK_API_KEY to "   ",
            ),
        )
        assertEquals("sk-openai", env["OPENAI_API_KEY"])
        // Both google spellings ai-sdk accepts.
        assertEquals("g-key", env["GEMINI_API_KEY"])
        assertEquals("g-key", env["GOOGLE_GENERATIVE_AI_API_KEY"])
        // Blank DeepSeek must not leak an empty env var.
        assertFalse(env.containsKey("DEEPSEEK_API_KEY"))
        assertFalse(env.containsKey("ANTHROPIC_API_KEY"))
    }

    @Test
    fun `provider block maps built-ins to openai-compatible ids`() {
        val block = ProviderConfigSync.providerBlock(
            mapOf(
                VaultKeys.ANTHROPIC_API_KEY to "sk-ant",
                VaultKeys.OPENROUTER_API_KEY to "or-key",
                VaultKeys.GEMINI_API_KEY to "g-key",
            ),
        )
        val providers = block.jsonObject
        assertEquals(
            setOf("anthropic", "openrouter", "google"),
            providers.keys,
        )
        val anthropic = providers["anthropic"]!!.jsonObject
        assertEquals(
            "sk-ant",
            anthropic["options"]!!.jsonObject["apiKey"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun `custom endpoint requires base url and keeps key optional`() {
        val baseOnly = ProviderConfigSync.providerBlock(
            mapOf(VaultKeys.CUSTOM_OPENAI_BASE_URL to "http://10.0.0.2:8080/v1"),
        )
        val custom = baseOnly.jsonObject[ProviderConfigSync.CUSTOM_PROVIDER_ID]!!.jsonObject
        assertEquals(
            "@ai-sdk/openai-compatible",
            custom["npm"]!!.jsonPrimitive.content,
        )
        val options = custom["options"]!!.jsonObject
        assertEquals("http://10.0.0.2:8080/v1", options["baseURL"]!!.jsonPrimitive.content)
        assertFalse(options.containsKey("apiKey"))

        // Key without base URL is useless — no block at all.
        val keyOnly = ProviderConfigSync.providerBlock(
            mapOf(VaultKeys.CUSTOM_OPENAI_API_KEY to "ck"),
        )
        assertFalse(keyOnly.jsonObject.containsKey(ProviderConfigSync.CUSTOM_PROVIDER_ID))

        val both = ProviderConfigSync.providerBlock(
            mapOf(
                VaultKeys.CUSTOM_OPENAI_BASE_URL to "http://h:1/v1",
                VaultKeys.CUSTOM_OPENAI_API_KEY to "ck",
            ),
        )
        val bothOptions = both.jsonObject[ProviderConfigSync.CUSTOM_PROVIDER_ID]!!
            .jsonObject["options"]!!.jsonObject
        assertEquals("ck", bothOptions["apiKey"]!!.jsonPrimitive.content)
    }

    @Test
    fun `empty vault produces nothing to merge`() {
        assertFalse(ProviderConfigSync.hasEntries(ProviderConfigSync.providerBlock(emptyMap())))
    }

    @Test
    fun `merge payload wraps the block under provider`() {
        val block = ProviderConfigSync.providerBlock(mapOf(VaultKeys.OPENAI_API_KEY to "k"))
        val payload: JsonObject = json.parseToJsonElement(
            ProviderConfigSync.mergePayload(block),
        ).jsonObject
        assertTrue(payload.containsKey("provider"))
        assertTrue(payload["provider"]!!.jsonObject.containsKey("openai"))
    }

    @Test
    fun `merge script deep-merges provider and guards corrupt files`() {
        val script = ProviderConfigSync.mergeScript()
        // jq right-wins object deep-merge: siblings survive, our leaves upsert.
        assertTrue(script.contains(".[0].provider = ((.[0].provider // {}) * (.[1].provider // {}))"))
        // Corrupt user config is reported, never overwritten.
        assertTrue(script.contains(ProviderConfigSync.CORRUPT_MARKER))
        assertTrue(script.contains("jq -e ."))
        // Atomic write via temp file + mv.
        assertTrue(script.contains("mv \"\$tmp\" \"\$f\""))
        assertTrue(script.contains(ProviderConfigSync.MERGED_MARKER))
        // No host storage references (jail).
        assertFalse(script.contains("/sdcard"))
        assertFalse(script.contains("/storage/emulated"))
    }
}
