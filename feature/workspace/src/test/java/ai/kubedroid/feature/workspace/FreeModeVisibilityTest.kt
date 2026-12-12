package ai.kubedroid.feature.workspace

import ai.kubedroid.core.agentbridge.AuthSource
import ai.kubedroid.core.agentbridge.EngineId
import ai.kubedroid.core.agentbridge.ModelRef
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1.5-b3: free mode (ON by default) used to filter `isFree` only, so
 * a configured API key could never surface its models — the device
 * saved Gemini profiles and still saw ZERO Gemini models. Free mode now
 * keeps FREE + configured API_KEY models and hides ACCOUNT-only ones.
 */
class FreeModeVisibilityTest {

    private val freeModel = ModelRef(
        provider = "opencode",
        id = "zen/grok-4.5-free",
        displayName = "Grok 4.5 Free",
        isFree = true,
        contextWindow = 200_000,
        reasoning = true,
        engine = EngineId.OPENCODE,
        authSource = AuthSource.FREE,
    )

    private val apiKeyModel = ModelRef(
        provider = "google",
        id = "gemini-2.5-flash",
        displayName = "Gemini 2.5 Flash",
        isFree = false,
        contextWindow = 1_000_000,
        reasoning = true,
        engine = EngineId.OPENCODE,
        authSource = AuthSource.API_KEY,
    )

    private val accountModel = ModelRef(
        provider = "anthropic",
        id = "claude-sonnet-4.5",
        displayName = "Claude Sonnet 4.5",
        isFree = false,
        contextWindow = 200_000,
        reasoning = true,
        engine = EngineId.CLAUDE_CODE,
        authSource = AuthSource.ACCOUNT,
    )

    @Test
    fun `free mode keeps configured API-key models and hides account-only models`() = runTest {
        val chat = ChatController(this)
        chat.setFreeModeOnly(true)
        chat.setModels(listOf(freeModel, apiKeyModel, accountModel), selected = null)

        val visible = chat.visibleModels()
        assertTrue("free models stay", visible.any { it.id == freeModel.id })
        assertTrue(
            "configured API keys must stay visible in free mode (device: Gemini)",
            visible.any { it.id == apiKeyModel.id },
        )
        assertFalse(
            "account-only models stay hidden behind the free-mode toggle",
            visible.any { it.authSource == AuthSource.ACCOUNT },
        )
    }

    @Test
    fun `free mode OFF shows everything`() = runTest {
        val chat = ChatController(this)
        chat.setFreeModeOnly(false)
        chat.setModels(listOf(freeModel, apiKeyModel, accountModel), selected = null)

        val visible = chat.visibleModels()
        assertTrue(visible.size == 3)
    }
}
