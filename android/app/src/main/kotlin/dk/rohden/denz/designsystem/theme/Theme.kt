package dk.rohden.denz.designsystem.theme

import android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
import android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color

internal val DenzLightColorScheme =
    lightColorScheme(
        primary = Fjord,
        onPrimary = Mist,
        primaryContainer = Organza,
        onPrimaryContainer = Kelp,
        inversePrimary = Organza,
        secondary = LightSecondary,
        onSecondary = Color.White,
        secondaryContainer = Zucchini,
        onSecondaryContainer = Kelp,
        tertiary = LightTertiary,
        onTertiary = Mist,
        tertiaryContainer = LightTertiaryContainer,
        onTertiaryContainer = LightOnTertiaryContainer,
        background = Mist,
        onBackground = Kelp,
        surface = Mist,
        onSurface = Kelp,
        surfaceVariant = LightSurfaceVariant,
        onSurfaceVariant = LightOnSurfaceVariant,
        inverseSurface = Kelp,
        inverseOnSurface = Mist,
        error = StandardLightError,
        onError = Color.White,
        errorContainer = BaselineLightErrorContainer,
        onErrorContainer = BaselineLightOnErrorContainer,
        surfaceTint = LightSurfaceTint,
        primaryFixed = PrimaryFixed,
        primaryFixedDim = PrimaryFixedDim,
        onPrimaryFixed = OnPrimaryFixed,
        onPrimaryFixedVariant = OnPrimaryFixedVariant,
        secondaryFixed = SecondaryFixed,
        secondaryFixedDim = SecondaryFixedDim,
        onSecondaryFixed = OnSecondaryFixed,
        onSecondaryFixedVariant = OnSecondaryFixedVariant,
        tertiaryFixed = TertiaryFixed,
        tertiaryFixedDim = TertiaryFixedDim,
        onTertiaryFixed = OnTertiaryFixed,
        onTertiaryFixedVariant = OnTertiaryFixedVariant,
        surfaceDim = LightSurfaceDim,
        surfaceBright = LightSurfaceBright,
        outline = Clay,
        outlineVariant = Organza,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = LightSurfaceContainerLow,
        surfaceContainer = LightSurfaceContainer,
        surfaceContainerHigh = LightSurfaceContainerHigh,
        surfaceContainerHighest = LightSurfaceContainerHighest,
    )
internal val DenzDarkColorScheme =
    darkColorScheme(
        primary = Organza,
        onPrimary = Kelp,
        primaryContainer = Fjord,
        onPrimaryContainer = Mist,
        secondary = Zucchini,
        onSecondary = Kelp,
        secondaryContainer = DarkSecondaryContainer,
        onSecondaryContainer = DarkOnSecondaryContainer,
        tertiary = DarkTertiary,
        onTertiary = Kelp,
        tertiaryContainer = DarkTertiaryContainer,
        onTertiaryContainer = DarkOnTertiaryContainer,
        background = DarkSurface,
        onBackground = Mist,
        surface = DarkSurface,
        onSurface = Mist,
        surfaceVariant = DarkSurfaceVariant,
        onSurfaceVariant = DarkOnSurfaceVariant,
        inverseSurface = Mist,
        inverseOnSurface = Kelp,
        error = StandardDarkError,
        onError = StandardDarkOnError,
        errorContainer = BaselineDarkErrorContainer,
        onErrorContainer = BaselineDarkOnErrorContainer,
        inversePrimary = DarkInversePrimary,
        surfaceTint = DarkSurfaceTint,
        primaryFixed = PrimaryFixed,
        primaryFixedDim = PrimaryFixedDim,
        onPrimaryFixed = OnPrimaryFixed,
        onPrimaryFixedVariant = OnPrimaryFixedVariant,
        secondaryFixed = SecondaryFixed,
        secondaryFixedDim = SecondaryFixedDim,
        onSecondaryFixed = OnSecondaryFixed,
        onSecondaryFixedVariant = OnSecondaryFixedVariant,
        tertiaryFixed = TertiaryFixed,
        tertiaryFixedDim = TertiaryFixedDim,
        onTertiaryFixed = OnTertiaryFixed,
        onTertiaryFixedVariant = OnTertiaryFixedVariant,
        surfaceDim = DarkSurfaceDim,
        surfaceBright = DarkSurfaceBright,
        surfaceContainerLowest = DarkSurfaceContainerLowest,
        outline = DarkOutline,
        outlineVariant = Fjord,
        surfaceContainerLow = DarkSurfaceContainerLow,
        surfaceContainer = DarkSurfaceContainer,
        surfaceContainerHigh = DarkSurfaceContainerHigh,
        surfaceContainerHighest = Kelp,
    )

@Composable
fun DenzTheme(content: @Composable () -> Unit) {
    val darkTheme = isSystemInDarkTheme()
    val colorScheme = if (darkTheme) DenzDarkColorScheme else DenzLightColorScheme
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors
    SystemBarIconStyle(darkTheme)
    CompositionLocalProvider(LocalDenzSemanticColors provides semanticColors) {
        MaterialTheme(colorScheme = colorScheme, typography = DenzTypography, shapes = DenzShapes, content = content)
    }
}

object DenzTheme {
    val semanticColors: DenzSemanticColors
        @Composable @ReadOnlyComposable
        get() = LocalDenzSemanticColors.current
}

@Composable
private fun SystemBarIconStyle(darkTheme: Boolean) {
    val window = LocalActivity.current?.window ?: return
    SideEffect {
        val lightAppearance =
            if (darkTheme) {
                0
            } else {
                APPEARANCE_LIGHT_STATUS_BARS or APPEARANCE_LIGHT_NAVIGATION_BARS
            }
        val lightAppearanceMask = APPEARANCE_LIGHT_STATUS_BARS or APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(lightAppearance, lightAppearanceMask)
    }
}
