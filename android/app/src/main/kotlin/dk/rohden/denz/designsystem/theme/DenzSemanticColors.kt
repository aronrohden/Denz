package dk.rohden.denz.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class DenzSemanticColors(
    val progressFill: Color,
    val progressTrack: Color,
    val personalRecord: Color,
    val goalAchieved: Color,
    val missed: Color,
)

internal fun semanticColorsFor(
    colorScheme: ColorScheme,
    personalRecord: Color,
) = DenzSemanticColors(
    progressFill = colorScheme.primary,
    progressTrack = colorScheme.surfaceContainerHighest,
    personalRecord = personalRecord,
    goalAchieved = colorScheme.secondary,
    missed = colorScheme.error,
)

internal val LightSemanticColors = semanticColorsFor(DenzLightColorScheme, personalRecord = LightPersonalRecordGold)

internal val DarkSemanticColors = semanticColorsFor(DenzDarkColorScheme, personalRecord = DarkPersonalRecordGold)

// Design D5 reaches the semantic colours through a composition local, like MaterialTheme does for its own.
@Suppress("CompositionLocalAllowlist")
internal val LocalDenzSemanticColors = staticCompositionLocalOf { LightSemanticColors }
