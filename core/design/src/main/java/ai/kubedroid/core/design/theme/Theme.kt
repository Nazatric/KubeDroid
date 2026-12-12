package ai.kubedroid.core.design.theme

import android.os.Build
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * KubeDroid theme: dark-only, OLED-first.
 *
 * @param oledDark when true the canvas is true #000000 (default brand mode).
 * @param dynamicColor opt-in Material You wallpaper palette (Android 12+).
 */
@Composable
fun KubeDroidTheme(
    oledDark: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val dynamic = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(context)
    } else {
        null
    }
    val colorScheme = resolveKdColorScheme(oledDark, dynamic)

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        typography = KdTypography,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}

/**
 * Pure scheme resolution (unit-tested): the dynamic Material You palette
 * only tints accents/containers — when [oledDark] is on, the canvas slots
 * are forced back to true `#000000` AFTER the dynamic scheme is computed,
 * so enabling Dynamic color can never turn the OLED black olive.
 */
internal fun resolveKdColorScheme(oledDark: Boolean, dynamic: ColorScheme?): ColorScheme {
    val base = dynamic ?: kubedroidColorScheme(oledDark)
    if (!oledDark) return base
    return base.copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceContainerLowest = Color.Black,
    )
}

private fun kubedroidColorScheme(oledDark: Boolean): ColorScheme {
    val background = if (oledDark) KdOledBlack else KdSoftBackground
    val surface = if (oledDark) KdOledBlack else KdSoftSurface
    return darkColorScheme(
        primary = KdMint,
        onPrimary = KdOnMint,
        primaryContainer = KdMintContainer,
        onPrimaryContainer = KdOnMintContainer,
        secondary = KdAmber,
        onSecondary = KdOnAmber,
        secondaryContainer = KdAmberContainer,
        onSecondaryContainer = KdOnAmberContainer,
        tertiary = KdSky,
        onTertiary = KdOnSky,
        tertiaryContainer = KdSkyContainer,
        onTertiaryContainer = KdOnSkyContainer,
        error = KdError,
        onError = KdOnError,
        errorContainer = KdErrorContainer,
        onErrorContainer = KdOnErrorContainer,
        background = background,
        onBackground = KdOnSurface,
        surface = surface,
        onSurface = KdOnSurface,
        surfaceVariant = KdContainerHigh,
        onSurfaceVariant = KdOnSurfaceVariant,
        outline = KdOutline,
        outlineVariant = KdOutlineVariant,
        surfaceContainerLowest = if (oledDark) KdContainerLowest else KdSoftBackground,
        surfaceContainerLow = if (oledDark) KdContainerLowest else KdContainerLow,
        surfaceContainer = if (oledDark) KdContainerLow else KdContainer,
        surfaceContainerHigh = if (oledDark) KdContainer else KdContainerHigh,
        surfaceContainerHighest = if (oledDark) KdContainerHigh else KdContainerHighest,
        scrim = Color.Black,
        surfaceTint = KdMint,
    )
}
