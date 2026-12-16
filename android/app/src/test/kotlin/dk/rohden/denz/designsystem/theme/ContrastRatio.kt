package dk.rohden.denz.designsystem.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.pow

internal fun contrastRatio(
    first: Color,
    second: Color,
): Double {
    val lighter = maxOf(first.luminance(), second.luminance())
    val darker = minOf(first.luminance(), second.luminance())
    return (lighter + 0.05) / (darker + 0.05)
}

private fun Color.luminance(): Double =
    0.2126 * red.linearised() + 0.7152 * green.linearised() + 0.0722 * blue.linearised()

private fun Float.linearised(): Double = if (this <= 0.03928f) this / 12.92 else ((this + 0.055) / 1.055).pow(2.4)
