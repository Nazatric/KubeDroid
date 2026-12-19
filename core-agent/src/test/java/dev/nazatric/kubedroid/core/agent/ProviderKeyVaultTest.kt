package dev.nazatric.kubedroid.core.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderKeyVaultTest {
    private class MemoryStore : AtomicSecretStore {
        var bytes: ByteArray? = null
        override fun read() = bytes?.copyOf()
        override fun writeAtomically(value: ByteArray) { bytes = value.copyOf() }
    }

    private class TestCipher : TokenCipher {
        override fun encrypt(plaintext: ByteArray) = plaintext.map { (it.toInt() xor 0x5a).toByte() }.toByteArray()
        override fun decrypt(ciphertext: ByteArray) = encrypt(ciphertext)
    }

    @Test fun storesEncryptedCredentialsAndOnlyExposesMaskedStatus() {
        val store = MemoryStore()
        val vault = ProviderKeyVault(store, TestCipher())
        vault.set(AiProvider.OPENAI, "sk-secret-1234", "https://api.example.test")

        assertFalse(store.bytes!!.toString(Charsets.UTF_8).contains("sk-secret-1234"))
        assertEquals("sk-secret-1234", vault.get(AiProvider.OPENAI)?.apiKey)
        assertEquals("••••1234", vault.allStatuses().first { it.provider == AiProvider.OPENAI }.maskedHint)
        assertEquals("sk-[REDACTED]", vault.redact("sk-sk-secret-1234"))
        assertEquals("sk-secret-1234", vault.environment()["OPENAI_API_KEY"])
    }

    @Test fun providerEnvironmentIncludesExpectedCliAliasesAndBaseUrls() {
        val vault = ProviderKeyVault(MemoryStore(), TestCipher())
        vault.set(AiProvider.GEMINI, "gem-secret", "https://generativelanguage.example.test")
        val env = vault.environment()
        assertEquals("gem-secret", env["GEMINI_API_KEY"])
        assertEquals("gem-secret", env["GOOGLE_API_KEY"])
        assertEquals("https://generativelanguage.example.test", env["GEMINI_BASE_URL"])
        assertEquals("https://generativelanguage.example.test", env["GOOGLE_API_BASE_URL"])
    }

    @Test fun encryptedRecordCanBeLoadedByANewVaultInstance() {
        val store = MemoryStore()
        ProviderKeyVault(store, TestCipher()).set(AiProvider.ANTHROPIC, "anthropic-secret")
        val restored = ProviderKeyVault(store, TestCipher())
        assertEquals("anthropic-secret", restored.get(AiProvider.ANTHROPIC)?.apiKey)
    }

    @Test fun removingCredentialClearsStatusAndEnvironment() {
        val vault = ProviderKeyVault(MemoryStore(), TestCipher())
        vault.set(AiProvider.GEMINI, "gem-secret")
        vault.remove(AiProvider.GEMINI)
        assertNull(vault.get(AiProvider.GEMINI))
        assertFalse(vault.environment().containsKey("GEMINI_API_KEY"))
        assertFalse(vault.allStatuses().first { it.provider == AiProvider.GEMINI }.configured)
    }

    @Test fun rejectsEmptyAndLineBreakKeys() {
        val vault = ProviderKeyVault(MemoryStore(), TestCipher())
        assertFalse(runCatching { vault.set(AiProvider.OPENAI, "  ") }.isSuccess)
        assertFalse(runCatching { vault.set(AiProvider.OPENAI, "secret\nvalue") }.isSuccess)
        assertTrue(vault.allStatuses().none { it.configured })
    }
}
