package ai.kubedroid.core.design.theme

import androidx.compose.ui.graphics.Color

/*
 * KubeDroid brand tokens (see .unslop-anything/chart.md).
 * Signal Mint means "live/ready", amber means "attention", red means "failed".
 * There is no purple anywhere in this palette.
 */

// Canvas
val KdOledBlack = Color(0xFF000000)
val KdSoftBackground = Color(0xFF0A0A0B)
val KdSoftSurface = Color(0xFF101013)

// Primary — Signal Mint
val KdMint = Color(0xFF00E5A0)
val KdOnMint = Color(0xFF001A12)
val KdMintContainer = Color(0xFF003D2B)
val KdOnMintContainer = Color(0xFF6FF7CE)

// Secondary — Amber
val KdAmber = Color(0xFFFFB300)
val KdOnAmber = Color(0xFF241A00)
val KdAmberContainer = Color(0xFF3D2E00)
val KdOnAmberContainer = Color(0xFFFFDF9A)

// Tertiary — soft sky, used sparingly for informational state
val KdSky = Color(0xFF8AB4FF)
val KdOnSky = Color(0xFF001B3F)
val KdSkyContainer = Color(0xFF00295C)
val KdOnSkyContainer = Color(0xFFD6E3FF)

// Error
val KdError = Color(0xFFFF5C5C)
val KdOnError = Color(0xFF3F0004)
val KdErrorContainer = Color(0xFF5F0006)
val KdOnErrorContainer = Color(0xFFFFDAD9)

// Content on dark canvas
val KdOnSurface = Color(0xFFE3E3E3)
val KdOnSurfaceVariant = Color(0xFFB9BABF)
val KdOutline = Color(0xFF5A5C60)
val KdOutlineVariant = Color(0xFF2E3033)

// Surface containers (shared by OLED and soft modes; OLED keeps the base pure black)
val KdContainerLowest = Color(0xFF000000)
val KdContainerLow = Color(0xFF0F0F11)
val KdContainer = Color(0xFF141416)
val KdContainerHigh = Color(0xFF1E1F22)
val KdContainerHighest = Color(0xFF282A2E)
