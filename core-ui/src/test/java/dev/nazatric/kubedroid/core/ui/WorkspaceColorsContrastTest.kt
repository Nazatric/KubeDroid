package dev.nazatric.kubedroid.core.ui

import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceColorsContrastTest {
    @Test
    fun darkThemeTextMeetsWcagAa() = assertPaletteMeetsAa(WorkspacePalettes.Dark)

    @Test
    fun lightThemeTextMeetsWcagAa() = assertPaletteMeetsAa(WorkspacePalettes.Light)

    private fun assertPaletteMeetsAa(colors: WorkspaceColors) {
        listOf(colors.canvas, colors.surface).forEach { background ->
            assertTrue("Primary text contrast was too low", contrastRatio(colors.textPrimary, background) >= 4.5)
            assertTrue("Secondary text contrast was too low", contrastRatio(colors.textSecondary, background) >= 4.5)
        }
        assertTrue("Accent label contrast was too low", contrastRatio(colors.onAccent, colors.accent) >= 4.5)
    }
}
