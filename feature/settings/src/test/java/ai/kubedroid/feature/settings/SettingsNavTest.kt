package ai.kubedroid.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Settings sub-route navigation state (device report PART 2): the hub
 * opens exactly one dedicated page, Back always returns to the hub, and
 * nested pushes are ignored — pure logic, no Compose.
 */
class SettingsNavTest {

    @Test
    fun `starts on the hub`() {
        val state = SettingsNavState()
        assertEquals(SettingsRoute.HUB, state.route)
        assertFalse(state.onSubPage)
    }

    @Test
    fun `every page opens from the hub and back returns home`() {
        val pages = SettingsRoute.entries.filter { it != SettingsRoute.HUB }
        assertTrue("expected dedicated pages", pages.size >= 6)
        pages.forEach { page ->
            val opened = SettingsNavState().open(page)
            assertEquals(page, opened.route)
            assertTrue(opened.onSubPage)
            val backed = opened.back()
            assertEquals(SettingsRoute.HUB, backed.route)
            assertFalse(backed.onSubPage)
        }
    }

    @Test
    fun `nested pushes from a sub-page are ignored`() {
        val onProviders = SettingsNavState().open(SettingsRoute.PROVIDERS)
        val nested = onProviders.open(SettingsRoute.ABOUT)
        assertEquals(SettingsRoute.PROVIDERS, nested.route)
    }

    @Test
    fun `back on the hub is a no-op`() {
        val hub = SettingsNavState()
        assertEquals(hub, hub.back())
        assertEquals(SettingsRoute.HUB, hub.back().route)
    }

    @Test
    fun `hub cannot open itself as a sub-page`() {
        val state = SettingsNavState().open(SettingsRoute.HUB)
        assertEquals(SettingsRoute.HUB, state.route)
        assertFalse(state.onSubPage)
    }
}
