package dev.nazatric.kubedroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalColorSchemesTest {
    @Test
    fun darkAndLightPalettesHaveSixteenColorsAndReadableDefaultText() {
        listOf(TerminalColorSchemes.dark, TerminalColorSchemes.light).forEach { scheme ->
            assertEquals(16, scheme.ansiColors.size)
            assertTrue(contrastRatio(scheme.foreground, scheme.background) >= 4.5)
        }
        assertEquals(0xFFF1F5F9.toInt(), TerminalColorSchemes.dark.foreground)
        assertEquals(0xFF0D0F12.toInt(), TerminalColorSchemes.dark.background)
        assertEquals(0xFF0F172A.toInt(), TerminalColorSchemes.light.foreground)
        assertEquals(0xFFF6F7F9.toInt(), TerminalColorSchemes.light.background)
        assertEquals(TerminalColorSchemes.light, TerminalColorSchemes.forTheme(false))
    }
}
