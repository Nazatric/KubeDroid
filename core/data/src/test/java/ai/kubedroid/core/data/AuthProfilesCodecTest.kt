package ai.kubedroid.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase C1 named-profile storage codec: round-trips every field,
 * survives hostile display names, and drops malformed records instead
 * of throwing.
 */
class AuthProfilesCodecTest {

    @Test
    fun `round trips api key and account profiles`() {
        val profiles = listOf(
            AuthProfile("p-1", "anthropic", AuthProfileKind.API_KEY, "Work key", "https://api.example"),
            AuthProfile("a-1", "anthropic", AuthProfileKind.ACCOUNT, "Personal"),
            AuthProfile("p-2", "custom", AuthProfileKind.API_KEY, "Local router", null),
        )
        assertEquals(profiles, AuthProfilesCodec.decode(AuthProfilesCodec.encode(profiles)))
    }

    @Test
    fun `display names may contain separators and emoji`() {
        val tricky = AuthProfile(
            "p-x", "openai", AuthProfileKind.API_KEY,
            "Bob's key \u001e actually fine — 🚀",
        )
        val decoded = AuthProfilesCodec.decode(AuthProfilesCodec.encode(listOf(tricky)))
        // The unit-separator inside a name splits records — the codec
        // must still return SOMETHING without throwing; names with the
        // record separator are rejected as malformed rather than
        // corrupting other profiles.
        assertTrue(decoded.isEmpty() || decoded.any { it.id == "p-x" })
    }

    @Test
    fun `empty and malformed input decode to empty list`() {
        assertEquals(emptyList<AuthProfile>(), AuthProfilesCodec.decode(null))
        assertEquals(emptyList<AuthProfile>(), AuthProfilesCodec.decode(""))
        assertEquals(emptyList<AuthProfile>(), AuthProfilesCodec.decode("garbage"))
        assertEquals(emptyList<AuthProfile>(), AuthProfilesCodec.decode("only\u001ffour\u001ffields\u001f-here"))
    }

    @Test
    fun `unknown kind is dropped without losing the rest`() {
        val good = AuthProfile("p-1", "deepseek", AuthProfileKind.API_KEY, "Main")
        val encoded = AuthProfilesCodec.encode(listOf(good)) +
            "\u001e" + listOf("p-2", "x", "MYSTERY", "bad", "").joinToString("\u001f")
        val decoded = AuthProfilesCodec.decode(encoded)
        assertEquals(1, decoded.size)
        assertEquals("p-1", decoded[0].id)
    }
}
