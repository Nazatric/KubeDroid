package ai.kubedroid.feature.workspace

import ai.kubedroid.core.agentbridge.ConfiguredProviderCatalog
import ai.kubedroid.core.data.AuthProfileStore
import ai.kubedroid.core.data.InMemorySecretVault
import ai.kubedroid.core.data.ProfileStorage
import ai.kubedroid.core.data.ProviderConfigRules
import ai.kubedroid.core.data.ProviderKeyEvents
import ai.kubedroid.core.data.VaultKeys
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * In-memory [ProfileStorage] — no Android in JVM tests (no Robolectric
 * in this repo), so the profile rules are proven against the same
 * interface SharedPreferences implements in production.
 */
private class MemProfileStorage : ProfileStorage {
    private val map = mutableMapOf<String, String>()

    override fun readString(key: String): String? = map[key]

    override fun writeString(key: String, value: String) {
        map[key] = value
    }

    override fun removeKey(key: String) {
        map.remove(key)
    }
}

/**
 * P1.5-b3 GATE 3 (device: `Gemini API key: Not set` despite active
 * profiles `gemini (API key)` / `ooo (API key)` and zero Gemini picker
 * models): saving a named profile MUST
 *  1. write the canonical `GEMINI_API_KEY` vault slot — even when the
 *     dialog saved under the vault-key form `gemini_api_key` (the exact
 *     root cause: the `when` only matched `gemini`),
 *  2. flip the Settings row badge rules (`ProviderConfigRules`), and
 *  3. put `Gemini (API)` models into the ModelMerge output, and
 *  4. emit `keysChanged` so the OpenCode serve restarts with the env.
 */
class GeminiProfilePropagationTest {

    @Test
    fun `vault-key form save still writes the canonical GEMINI slot and flips the badge`() = runTest {
        val vault = InMemorySecretVault()
        val store = AuthProfileStore(MemProfileStorage(), vault)

        // SettingsScreen passes option.key ("gemini_api_key") as provider.
        store.saveApiKey(provider = "gemini_api_key", name = "ooo", key = "AIza-test-key")

        assertEquals(
            "canonical GEMINI_API_KEY slot must be written",
            "AIza-test-key",
            vault.get(VaultKeys.GEMINI_API_KEY),
        )
        assertTrue(
            "row badge rules must report configured",
            ProviderConfigRules.isConfigured(vault, VaultKeys.GEMINI_API_KEY),
        )
    }

    @Test
    fun `named profile yields Gemini (API) models in the ModelMerge output`() = runTest {
        val vault = InMemorySecretVault()
        val store = AuthProfileStore(MemProfileStorage(), vault)
        store.saveApiKey(provider = "gemini", name = "ooo", key = "AIza-test-key")

        val curated = ConfiguredProviderCatalog.forVault(vault)
        assertTrue("catalog must contain Gemini models", curated.isNotEmpty())

        val merged = mergeModelLists(emptyList(), emptyList(), curated)
        assertTrue(
            "ModelMerge must contain Gemini (API): $merged",
            merged.any { it.groupLabel == "Gemini (API)" },
        )
    }

    @Test
    fun `profile mutations emit keysChanged so the serve restarts with the new env`() = runTest {
        val vault = InMemorySecretVault()
        val store = AuthProfileStore(MemProfileStorage(), vault)

        var emissions = 0
        val collector = launch { ProviderKeyEvents.events.collect { emissions++ } }
        testScheduler.advanceUntilIdle() // hot flow: subscribe first

        store.saveApiKey(provider = "gemini", name = "ooo", key = "AIza-test-key")
        testScheduler.advanceUntilIdle()
        assertTrue("saveApiKey must emit keysChanged, got $emissions", emissions >= 1)

        val profile = store.list("gemini").first()
        store.remove(profile.id)
        testScheduler.advanceUntilIdle()
        assertTrue("remove must emit keysChanged too, got $emissions", emissions >= 2)

        collector.cancel()
    }
}
