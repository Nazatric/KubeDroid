package ai.kubedroid.feature.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsNavTest {

    @Test
    fun `sub-pages open from the hub, back returns to hub`() {
        val openAgents = SettingsNavState().open(SettingsRoute.AGENTS)
        assertEquals(SettingsRoute.AGENTS, openAgents.route)
        assertTrue(openAgents.onSubPage)
        assertEquals(SettingsRoute.HUB, openAgents.back().route)

        // Deep pages are reachable too (7-page settings, Part 2).
        SettingsRoute.entries
            .filter { it != SettingsRoute.HUB }
            .forEach { target ->
                val nav = SettingsNavState().open(target)
                assertEquals(target, nav.route, "open($target) must work")
                assertEquals(SettingsRoute.HUB, nav.back().route, "back from $target")
            }
    }

    @Test
    fun `nested opens are ignored`() {
        val nested = SettingsNavState()
            .open(SettingsRoute.APKS)
            .open(SettingsRoute.ABOUT)
        assertEquals(SettingsRoute.APKS, nested.route)
        assertEquals(SettingsRoute.HUB, nested.back().route)
    }

    @Test
    fun `hub is the root, back from it is a no-op`() {
        val hub = SettingsNavState()
        assertEquals(SettingsRoute.HUB, hub.route)
        assertFalse(hub.onSubPage)
        assertEquals(SettingsRoute.HUB, hub.back().route)
    }

    @Test
    fun `dead providers page is gone, seven sub-pages remain`() {
        assertFalse(
            SettingsRoute.entries.any { it.name == "PROVIDERS" },
            "Providers & Auth must stay deleted (Part 2)",
        )
        val subPages = SettingsRoute.entries.filter { it != SettingsRoute.HUB }
        assertTrue(subPages.size >= 7, "expected 7 sub-pages, got ${'$'}{subPages.size}")
        // The two pages the device report asked to ADD by name.
        assertTrue(SettingsRoute.entries.any { it.name == "AGENTS" })
        assertTrue(SettingsRoute.entries.any { it.name == "GITHUB" })
    }
}
