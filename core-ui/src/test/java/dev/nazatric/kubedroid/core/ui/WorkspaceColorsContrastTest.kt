package dev.nazatric.kubedroid.core.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceColorsContrastTest {
    @Test
    fun textAndAccentPairsMeetWcagAa() {
        listOf(GraphiteTungsten, PaperSlate).forEach { palette ->
            listOf(palette.canvas, palette.surface).forEach { background ->
                assertContrast(palette.textPrimary, background)
                assertContrast(palette.textSecondary, background)
            }
            assertContrast(palette.onAccent, palette.accent)
        }
    }

    private fun assertContrast(foreground: Color, background: Color) {
        val brighter = maxOf(luminance(foreground), luminance(background))
        val darker = minOf(luminance(foreground), luminance(background))
        val ratio = (brighter + 0.05) / (darker + 0.05)
        assertTrue("Contrast ratio $ratio is below 4.5", ratio >= 4.5)
    }

    private fun luminance(color: Color): Double {
        fun linear(channel: Float): Double {
            val value = channel.toDouble()
            return if (value <= 0.04045) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)
    }
}
