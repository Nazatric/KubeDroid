package ai.kubedroid.core.agentbridge

import ai.kubedroid.core.data.SecretVault
import ai.kubedroid.core.data.VaultKeys

/**
 * P1.3: bundled fallback models for the API-key providers. The live
 * `opencode /provider` endpoint (after a key-triggered restart) is the
 * authoritative list; this catalog guarantees the Models sheet always
 * shows a `Gemini (API)`-style group for every configured key — even
 * while the serve is still booting or the endpoint is unreachable.
 * Ids are the providers' stable public model ids; duplicates of live
 * models (same provider + id) are dropped at merge time.
 */
object ConfiguredProviderCatalog {

    private data class Spec(
        val vaultKey: String,
        val provider: String,
        val groupLabel: String,
        val models: List<ModelRef>,
    )

    private fun apiModel(
        provider: String,
        id: String,
        displayName: String,
        reasoning: Boolean,
        groupLabel: String,
    ) = ModelRef(
        provider = provider,
        id = id,
        displayName = displayName,
        isFree = false,
        contextWindow = null,
        reasoning = reasoning,
        engine = EngineId.OPENCODE,
        authSource = AuthSource.API_KEY,
        groupLabel = groupLabel,
    )

    private val SPECS = listOf(
        Spec(
            vaultKey = VaultKeys.GEMINI_API_KEY,
            provider = "google",
            groupLabel = "Gemini (API)",
            models = listOf(
                apiModel("google", "gemini-2.5-flash", "Gemini 2.5 Flash", true, "Gemini (API)"),
                apiModel("google", "gemini-2.5-pro", "Gemini 2.5 Pro", true, "Gemini (API)"),
            ),
        ),
        Spec(
            vaultKey = VaultKeys.DEEPSEEK_API_KEY,
            provider = "deepseek",
            groupLabel = "DeepSeek (API)",
            models = listOf(
                apiModel("deepseek", "deepseek-chat", "DeepSeek Chat", false, "DeepSeek (API)"),
                apiModel("deepseek", "deepseek-reasoner", "DeepSeek Reasoner", true, "DeepSeek (API)"),
            ),
        ),
        Spec(
            vaultKey = VaultKeys.OPENAI_API_KEY,
            provider = "openai",
            groupLabel = "OpenAI (API)",
            models = listOf(
                apiModel("openai", "gpt-4o", "GPT-4o", false, "OpenAI (API)"),
                apiModel("openai", "gpt-4o-mini", "GPT-4o mini", false, "OpenAI (API)"),
            ),
        ),
    )

    /** Curated models for every provider whose API key is configured. */
    suspend fun forVault(vault: SecretVault): List<ModelRef> =
        SPECS.filter { spec -> vault.get(spec.vaultKey)?.isNotBlank() == true }
            .flatMap { it.models }

    /** Picker header for API-key models: `Gemini (API)` etc. */
    fun groupLabelFor(model: ModelRef): String = when (model.provider) {
        "google" -> "Gemini (API)"
        "deepseek" -> "DeepSeek (API)"
        "openai" -> "OpenAI (API)"
        "openrouter" -> "OpenRouter (API)"
        "anthropic" -> "Anthropic (API)"
        else -> model.provider.replaceFirstChar { it.uppercase() }
    }
}
