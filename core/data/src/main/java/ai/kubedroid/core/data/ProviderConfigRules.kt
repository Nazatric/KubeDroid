package ai.kubedroid.core.data

/**
 * P1.5-b3 — single source of truth for "is this provider configured".
 * The Settings row badge AND the gate test read these SAME rules, so a
 * test that proves `isConfigured == true` proves the visible badge.
 */
object ProviderConfigRules {
    /** Custom endpoint = base URL present; every other provider = key present. */
    suspend fun isConfigured(vault: SecretVault, key: String, custom: Boolean = false): Boolean =
        if (custom) {
            vault.get(VaultKeys.CUSTOM_OPENAI_BASE_URL) != null
        } else {
            vault.get(key) != null
        }
}
