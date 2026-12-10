package ai.kubedroid.core.design.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTokensTest {

    @Test
    fun oledCanvas_isTrueBlack() {
        assertEquals(Color(0xFF000000), KdOledBlack)
        assertEquals(Color.Black, KdOledBlack)
        // Packed value: Color(0xFF000000) is `argb.toULong() shl 32` (see androidx Color.kt).
        assertEquals(0xFF00000000000000UL, KdOledBlack.value)
    }

    @Test
    fun softCanvas_isNotOledBlack() {
        assertNotEquals(KdOledBlack, KdSoftBackground)
        assertNotEquals(KdOledBlack, KdSoftSurface)
    }

    @Test
    fun brandAccent_isSignalMint() {
        assertEquals(Color(0xFF00E5A0), KdMint)
        assertEquals(Color(0xFFFFB300), KdAmber)
        assertEquals(Color(0xFFFF5C5C), KdError)
    }

    @Test
    fun palette_hasNoPurple() {
        val palette = listOf(
            KdOledBlack, KdSoftBackground, KdSoftSurface,
            KdMint, KdOnMint, KdMintContainer, KdOnMintContainer,
            KdAmber, KdOnAmber, KdAmberContainer, KdOnAmberContainer,
            KdSky, KdOnSky, KdSkyContainer, KdOnSkyContainer,
            KdError, KdOnError, KdErrorContainer, KdOnErrorContainer,
            KdOnSurface, KdOnSurfaceVariant, KdOutline, KdOutlineVariant,
            KdContainerLowest, KdContainerLow, KdContainer,
            KdContainerHigh, KdContainerHighest,
        )
        for (color in palette) {
            val red = (color.red * 255).toInt()
            val green = (color.green * 255).toInt()
            val blue = (color.blue * 255).toInt()
            val isPurple = blue > red + 24 && blue > green + 24 && red > green + 8
            assertTrue(
                "palette contains a purple tone: #${red.toHex()}${green.toHex()}${blue.toHex()}",
                !isPurple,
            )
        }
    }

    @Test
    fun tokens_areDistinctWhereTheyMustBe() {
        assertNotEquals(KdMint, KdAmber)
        assertNotEquals(KdMint, KdError)
        assertNotEquals(KdAmber, KdError)
        assertNotEquals(KdOnSurface, KdOnSurfaceVariant)
    }

    private fun Int.toHex(): String = String.format("%02X", this)
}
