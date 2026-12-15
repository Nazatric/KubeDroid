package ai.kubedroid.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNavTest {

    @Test
    fun subPagesOpenFromHubBackReturnsToHub() {
        val openAgents = SettingsNavState().open(SettingsRoute.AGENTS)
        assertEquals(SettingsRoute.AGENTS, openAgents.route)
        assertTrue(openAgents.onSubPage)
        assertEquals(SettingsRoute.HUB, openAgents.back().route)

        // Deep pages are reachable too (7-page settings, Part 2).
        SettingsRoute.entries
            .filter { it != SettingsRoute.HUB }
            .forEach { target ->
                val nav = SettingsNavState().open(target)
                assertEquals("open($target) must work", target, nav.route)
                assertEquals("back from $target", SettingsRoute.HUB, nav.back().route)
            }
    }

    @Test
    fun nestedOpensAreIgnored() {
        val nested = SettingsNavState()
            .open(SettingsRoute.APKS)
            .open(SettingsRoute.ABOUT)
        assertEquals(SettingsRoute.APKS, nested.route)
        assertEquals(SettingsRoute.HUB, nested.back().route)
    }

    @Test
    fun hubIsTheRootBackFromItIsANoOp() {
        val hub = SettingsNavState()
        assertEquals(SettingsRoute.HUB, hub.route)
        assertFalse(hub.onSubPage)
        assertEquals(SettingsRoute.HUB, hub.back().route)
    }

    @Test
    fun deadProvidersPageIsGoneSevenSubPagesRemain() {
        assertFalse(
            "Providers & Auth must stay deleted (Part 2)",
            SettingsRoute.entries.any { it.name == "PROVIDERS" },
        )
        val subPages = SettingsRoute.entries.filter { it != SettingsRoute.HUB }
        assertTrue(
            "expected 7 sub-pages, got " + subPages.size,
            subPages.size >= 7,
        )
        // The two pages the device report asked to ADD by name.
        assertTrue(SettingsRoute.entries.any { it.name == "AGENTS" })
        assertTrue(SettingsRoute.entries.any { it.name == "GITHUB" })
    }
}
