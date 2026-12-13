package ai.kubedroid.feature.workspace

import ai.kubedroid.core.design.R as DesignR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * P2 A3 (video_1.mp4 01:37–01:49): the empty-state hero and every
 * provider section/pill must show the REAL official brand mark for the
 * active engine/provider — never a generic placeholder.
 */
class DynamicLogoSelectionTest {

    @Test
    fun `hero logo follows the active engine`() {
        // OpenCode (and blank) keep the official geometric wordmark.
        assertNull(heroIconFor("OpenCode"))
        assertNull(heroIconFor(""))
        // Claude Code switches to the official Claude mark; the title
        // beside it is the engine label itself ("Claude Code").
        assertEquals(DesignR.drawable.brand_claude, heroIconFor("Claude Code"))
        assertEquals(DesignR.drawable.brand_claude, heroIconFor("claude code"))
    }

    @Test
    fun `every configured provider resolves to a real official icon`() {
        val configured = listOf(
            "google" to DesignR.drawable.brand_google,
            "openai" to DesignR.drawable.brand_openai,
            "anthropic" to DesignR.drawable.brand_anthropic,
            "opencode" to DesignR.drawable.brand_opencode,
            "OpenCode Free" to DesignR.drawable.brand_opencode,
            "deepseek" to DesignR.drawable.brand_deepseek,
            "openrouter" to DesignR.drawable.brand_openrouter,
            "gemini" to DesignR.drawable.brand_gemini,
            "claude code" to DesignR.drawable.brand_claude,
        )
        for ((provider, expected) in configured) {
            assertEquals("icon for $provider", expected, providerIconFor(provider))
        }
    }

    @Test
    fun `unknown providers get no icon instead of a fake one`() {
        assertNull(providerIconFor("mystery-vendor"))
        assertNull(providerIconFor(""))
    }

    @Test
    fun `model pill icon helper is available for every live catalog provider`() {
        // LiveModelCatalog emits these provider ids — each must have an
        // honest brand mark (or null, never a wrong one).
        for (provider in listOf("google", "openai", "deepseek", "openrouter", "anthropic", "custom")) {
            if (provider != "custom") {
                assertNotNull("missing icon for $provider", providerIconFor(provider))
            }
        }
    }
}
