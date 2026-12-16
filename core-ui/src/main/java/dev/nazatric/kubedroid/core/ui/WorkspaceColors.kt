package dev.nazatric.kubedroid.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme

data class WorkspaceColors(
    val canvas: Color,
    val surfaceLow: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val borderSubtle: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val onAccent: Color,
    val success: Color,
    val danger: Color,
    val info: Color,
)

object WorkspacePalettes {
    val Dark = WorkspaceColors(
        canvas = Color(0xFF0D0F12), surfaceLow = Color(0xFF14171C),
        surface = Color(0xFF1A1E24), surfaceRaised = Color(0xFF222730),
        borderSubtle = Color(0xFF2A303B), borderStrong = Color(0xFF3B4352),
        textPrimary = Color(0xFFF1F5F9), textSecondary = Color(0xFF94A3B8),
        textMuted = Color(0xFF64748B), accent = Color(0xFFF59E0B),
        onAccent = Color(0xFF111317), success = Color(0xFF22C55E),
        danger = Color(0xFFEF4444), info = Color(0xFF38BDF8),
    )

    val Light = WorkspaceColors(
        canvas = Color(0xFFF6F7F9), surfaceLow = Color(0xFFFFFFFF),
        surface = Color(0xFFFFFFFF), surfaceRaised = Color(0xFFECEFF4),
        borderSubtle = Color(0xFFD8DEE8), borderStrong = Color(0xFF94A3B8),
        textPrimary = Color(0xFF0F172A), textSecondary = Color(0xFF475569),
        textMuted = Color(0xFF64748B), accent = Color(0xFFD97706),
        onAccent = Color(0xFF111317), success = Color(0xFF15803D),
        danger = Color(0xFFDC2626), info = Color(0xFF0284C7),
    )
}

val LocalWorkspaceColors = staticCompositionLocalOf { WorkspacePalettes.Dark }

object WorkspaceTheme {
    val colors: WorkspaceColors
        @Composable get() = LocalWorkspaceColors.current

    @Composable
    operator fun invoke(darkTheme: Boolean = true, content: @Composable () -> Unit) {
        val colors = if (darkTheme) WorkspacePalettes.Dark else WorkspacePalettes.Light
        val materialColors = if (darkTheme) {
            darkColorScheme(
                primary = colors.accent,
                onPrimary = colors.onAccent,
                background = colors.canvas,
                surface = colors.surface,
                onBackground = colors.textPrimary,
                onSurface = colors.textPrimary,
                error = colors.danger,
            )
        } else {
            lightColorScheme(
                primary = colors.accent,
                onPrimary = colors.onAccent,
                background = colors.canvas,
                surface = colors.surface,
                onBackground = colors.textPrimary,
                onSurface = colors.textPrimary,
                error = colors.danger,
            )
        }

        CompositionLocalProvider(LocalWorkspaceColors provides colors) {
            MaterialTheme(colorScheme = materialColors, typography = WorkspaceTypography, content = content)
        }
    }
}

val WorkspaceThemeColors: WorkspaceColors
    @Composable get() = WorkspaceTheme.colors
