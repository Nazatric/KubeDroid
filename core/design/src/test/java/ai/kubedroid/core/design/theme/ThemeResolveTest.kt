package ai.kubedroid.core.design.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ThemeResolveTest {

    @Test
    fun `oled plus dynamic color keeps the canvas true black`() {
        // Device report: enabling Dynamic color while Pure OLED black was on
        // turned #000000 into dark olive — the dynamic scheme replaced the
        // canvas instead of only tinting accents.
        val dynamic = darkColorScheme(primary = Color(0xFF6650A4), background = Color(0xFF13140C))
        val resolved = resolveKdColorScheme(oledDark = true, dynamic = dynamic)

        assertEquals(Color.Black, resolved.background)
        assertEquals(Color.Black, resolved.surface)
        assertEquals(Color.Black, resolved.surfaceContainerLowest)
        // Accents stay dynamic — only the canvas slots are forced.
        assertEquals(Color(0xFF6650A4), resolved.primary)
        assertNotEquals(Color(0xFF13140C), resolved.background)
    }

    @Test
    fun `dynamic color without oled keeps the dynamic canvas`() {
        val dynamic = darkColorScheme(background = Color(0xFF1B1B1F))
        val resolved = resolveKdColorScheme(oledDark = false, dynamic = dynamic)
        assertEquals(Color(0xFF1B1B1F), resolved.background)
    }

    @Test
    fun `oled without dynamic is true black`() {
        val resolved = resolveKdColorScheme(oledDark = true, dynamic = null)
        assertEquals(Color.Black, resolved.background)
        assertEquals(Color.Black, resolved.surface)
    }
}
