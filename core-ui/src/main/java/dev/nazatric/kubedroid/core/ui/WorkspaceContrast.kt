package dev.nazatric.kubedroid.core.ui

import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

fun contrastRatio(foreground: Color, background: Color): Double {
    val first = foreground.relativeLuminance()
    val second = background.relativeLuminance()
    return (max(first, second) + 0.05) / (min(first, second) + 0.05)
}

private fun Color.relativeLuminance(): Double {
    fun channel(value: Float): Double {
        val normalized = value.toDouble()
        return if (normalized <= 0.04045) normalized / 12.92 else ((normalized + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(red) + 0.7152 * channel(green) + 0.0722 * channel(blue)
}
