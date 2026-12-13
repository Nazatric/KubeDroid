package ai.kubedroid.feature.settings

import ai.kubedroid.core.data.InMemorySecretVault
import ai.kubedroid.core.data.ProviderKeyEvents
import ai.kubedroid.core.data.VaultKeys
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1.6 device contract (video_2.mp4 00:28–00:38): after a successful
 * key save the badge must NEVER revert to `Not set` when the dialog
 * closes. The badge is a single StateFlow whose only writer reads the
 * vault — close-time refresh re-reads the saved key and keeps
 * `Configured`; a genuine delete is the only way back to `Not set`.
 */
class ProviderBadgeStateTest {

    private val gemini = ProviderBadgeOption(VaultKeys.GEMINI_API_KEY)

    @Test
    fun `save then close-dialog refresh keeps the badge configured`() = runTest {
        val vault = InMemorySecretVault()
        val badges = ProviderBadgeState(vault, listOf(gemini))
        badges.start(backgroundScope)
        advanceUntilIdle() // collector subscribed + initial read

        // Not set before any save.
        assertFalse(badges.configured.first()[VaultKeys.GEMINI_API_KEY] == true)

        // The dialog's save path: write the key, then fire keysChanged.
        vault.set(VaultKeys.GEMINI_API_KEY, "device-key-123")
        ProviderKeyEvents.keysChanged()
        // Live path: wait (virtual time) for the event collector to turn
        // the emission into a fresh vault read — a plain advanceUntilIdle
        // did not reliably flush the SharedFlow handoff on CI.
        val live = withTimeoutOrNull(5_000L) {
            badges.configured.first { it[VaultKeys.GEMINI_API_KEY] == true }
        }
        assertEquals(
            "live keysChanged refresh must flip the badge",
            mapOf(VaultKeys.GEMINI_API_KEY to true),
            live,
        )

        // Dialog close → the screen refreshes from the vault again.
        // This is the exact step that used to flip the row back.
        badges.refresh()
        assertEquals(
            "badge must never revert to Not set after a landed save",
            mapOf(VaultKeys.GEMINI_API_KEY to true),
            badges.configured.value,
        )
    }

    @Test
    fun `an explicit clear is the only path back to not set`() = runTest {
        val vault = InMemorySecretVault()
        val badges = ProviderBadgeState(vault, listOf(gemini))
        badges.start(backgroundScope)
        advanceUntilIdle()

        vault.set(VaultKeys.GEMINI_API_KEY, "k")
        badges.refresh()
        assertTrue(badges.configured.first()[VaultKeys.GEMINI_API_KEY] == true)

        vault.delete(VaultKeys.GEMINI_API_KEY)
        badges.refresh()
        assertFalse(badges.configured.first()[VaultKeys.GEMINI_API_KEY] == true)
    }

    @Test
    fun `custom endpoint badge tracks base url not api key`() = runTest {
        val vault = InMemorySecretVault()
        val custom = ProviderBadgeOption(
            ai.kubedroid.core.data.VaultKeys.CUSTOM_OPENAI_API_KEY,
            custom = true,
        )
        val badges = ProviderBadgeState(vault, listOf(custom))
        badges.refresh()
        assertFalse(badges.configured.first()[custom.key] == true)

        vault.set(ai.kubedroid.core.data.VaultKeys.CUSTOM_OPENAI_BASE_URL, "http://llm")
        badges.refresh()
        assertTrue(badges.configured.first()[custom.key] == true)
    }
}
