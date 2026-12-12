package ai.kubedroid.feature.workspace

import ai.kubedroid.core.agentbridge.AuthSource
import ai.kubedroid.core.agentbridge.ConfiguredProviderCatalog
import ai.kubedroid.core.agentbridge.EngineId
import ai.kubedroid.core.agentbridge.FreeModelCatalog
import ai.kubedroid.core.agentbridge.ModelRef
import ai.kubedroid.core.data.InMemorySecretVault
import ai.kubedroid.core.data.VaultKeys
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1.3 contract: the Models picker NEVER shows "This engine reported no
 * models" when a key is configured — the curated Gemini group lands
 * even with an empty live list, live entries beat curated duplicates,
 * and every API-key model carries its `… (API)` header.
 */
class ModelMergeTest {

    private fun model(
        provider: String,
        id: String,
        engine: EngineId = EngineId.OPENCODE,
        authSource: AuthSource = AuthSource.FREE,
        groupLabel: String? = null,
    ) = ModelRef(
        provider = provider,
        id = id,
        displayName = id,
        isFree = authSource == AuthSource.FREE,
        contextWindow = null,
        reasoning = false,
        engine = engine,
        authSource = authSource,
        groupLabel = groupLabel,
    )

    @Test
    fun `configured gemini key shows its group even with an empty live list`() = runBlocking {
        val vault = InMemorySecretVault()
        vault.set(VaultKeys.GEMINI_API_KEY, "test-key")
        val curated = ConfiguredProviderCatalog.forVault(vault)
        val merged = mergeModelLists(emptyList(), emptyList(), curated)
        assertTrue("curated models must reach the picker", merged.isNotEmpty())
        val gemini = merged.filter { it.provider == "google" }
        assertTrue(gemini.isNotEmpty())
        for (item in gemini) {
            assertEquals(AuthSource.API_KEY, item.authSource)
            assertEquals(EngineId.OPENCODE, item.engine)
            assertEquals("Gemini (API)", item.groupLabel)
        }
    }

    @Test
    fun `live entries win over curated duplicates and free stays first`() {
        val live = listOf(model("google", "gemini-2.5-flash", authSource = AuthSource.API_KEY))
        val curated = listOf(
            model(
                "google",
                "gemini-2.5-flash",
                authSource = AuthSource.API_KEY,
                groupLabel = "Gemini (API)",
            ),
            model("deepseek", "deepseek-chat", authSource = AuthSource.API_KEY),
        )
        val free = listOf(
            model(FreeModelCatalog.PROVIDER, "z/flint", authSource = AuthSource.FREE),
        )
        val merged = mergeModelLists(live, free, curated)
        assertEquals(
            "duplicate provider/id must collapse to one row",
            1,
            merged.count { it.provider == "google" && it.id == "gemini-2.5-flash" },
        )
        assertEquals(FreeModelCatalog.PROVIDER, merged.first().provider)
        val deepseek = merged.first { it.provider == "deepseek" }
        assertEquals("DeepSeek (API)", deepseek.groupLabel)
    }

    @Test
    fun `auth source survives the merge and account models keep their engine`() {
        val claude = model(
            "anthropic",
            "sonnet",
            engine = EngineId.CLAUDE_CODE,
            authSource = AuthSource.ACCOUNT,
        )
        val merged = mergeModelLists(listOf(claude), emptyList(), emptyList())
        val out = merged.first { it.provider == "anthropic" }
        assertEquals(EngineId.CLAUDE_CODE, out.engine)
        assertEquals(AuthSource.ACCOUNT, out.authSource)
        assertEquals(null, out.groupLabel) // accounts keep the raw provider header
    }
}
