package dk.rohden.denz.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

private const val BODY_TEXT_MINIMUM = 4.5
private const val NON_TEXT_MINIMUM = 3.0

private class ContrastPair(
    val name: String,
    val foreground: (ColorScheme) -> Color,
    val background: (ColorScheme) -> Color,
)

private val textPairs =
    listOf(
        ContrastPair("onPrimary on primary", { it.onPrimary }, { it.primary }),
        ContrastPair("onPrimaryContainer on primaryContainer", { it.onPrimaryContainer }, { it.primaryContainer }),
        ContrastPair("onSecondary on secondary", { it.onSecondary }, { it.secondary }),
        ContrastPair(
            "onSecondaryContainer on secondaryContainer",
            { it.onSecondaryContainer },
            { it.secondaryContainer },
        ),
        ContrastPair("onTertiary on tertiary", { it.onTertiary }, { it.tertiary }),
        ContrastPair("onTertiaryContainer on tertiaryContainer", { it.onTertiaryContainer }, { it.tertiaryContainer }),
        ContrastPair("onError on error", { it.onError }, { it.error }),
        ContrastPair("onErrorContainer on errorContainer", { it.onErrorContainer }, { it.errorContainer }),
        ContrastPair("onBackground on background", { it.onBackground }, { it.background }),
        ContrastPair("onSurface on surface", { it.onSurface }, { it.surface }),
        ContrastPair("primary on surface", { it.primary }, { it.surface }),
        ContrastPair("onSurface on surfaceDim", { it.onSurface }, { it.surfaceDim }),
        ContrastPair("onSurface on surfaceBright", { it.onSurface }, { it.surfaceBright }),
        ContrastPair("onSurface on surfaceContainerLowest", { it.onSurface }, { it.surfaceContainerLowest }),
        ContrastPair("onSurface on surfaceContainerLow", { it.onSurface }, { it.surfaceContainerLow }),
        ContrastPair("onSurface on surfaceContainer", { it.onSurface }, { it.surfaceContainer }),
        ContrastPair("onSurface on surfaceContainerHigh", { it.onSurface }, { it.surfaceContainerHigh }),
        ContrastPair("onSurface on surfaceContainerHighest", { it.onSurface }, { it.surfaceContainerHighest }),
        ContrastPair("onSurfaceVariant on surface", { it.onSurfaceVariant }, { it.surface }),
        ContrastPair("onSurfaceVariant on surfaceContainerLow", { it.onSurfaceVariant }, { it.surfaceContainerLow }),
        ContrastPair("error on surface", { it.error }, { it.surface }),
        ContrastPair("error on surfaceContainerLow", { it.error }, { it.surfaceContainerLow }),
        ContrastPair("error on surfaceContainerHigh", { it.error }, { it.surfaceContainerHigh }),
        ContrastPair(
            "onSurfaceVariant on surfaceContainerHighest",
            { it.onSurfaceVariant },
            { it.surfaceContainerHighest },
        ),
        ContrastPair("inverseOnSurface on inverseSurface", { it.inverseOnSurface }, { it.inverseSurface }),
        ContrastPair("onSurfaceVariant on surfaceVariant", { it.onSurfaceVariant }, { it.surfaceVariant }),
        ContrastPair("onPrimaryFixed on primaryFixed", { it.onPrimaryFixed }, { it.primaryFixed }),
        ContrastPair("onPrimaryFixed on primaryFixedDim", { it.onPrimaryFixed }, { it.primaryFixedDim }),
        ContrastPair("onPrimaryFixedVariant on primaryFixed", { it.onPrimaryFixedVariant }, { it.primaryFixed }),
        ContrastPair("onPrimaryFixedVariant on primaryFixedDim", { it.onPrimaryFixedVariant }, { it.primaryFixedDim }),
        ContrastPair("onSecondaryFixed on secondaryFixed", { it.onSecondaryFixed }, { it.secondaryFixed }),
        ContrastPair("onSecondaryFixed on secondaryFixedDim", { it.onSecondaryFixed }, { it.secondaryFixedDim }),
        ContrastPair(
            "onSecondaryFixedVariant on secondaryFixed",
            { it.onSecondaryFixedVariant },
            { it.secondaryFixed },
        ),
        ContrastPair(
            "onSecondaryFixedVariant on secondaryFixedDim",
            { it.onSecondaryFixedVariant },
            { it.secondaryFixedDim },
        ),
        ContrastPair("onTertiaryFixed on tertiaryFixed", { it.onTertiaryFixed }, { it.tertiaryFixed }),
        ContrastPair("onTertiaryFixed on tertiaryFixedDim", { it.onTertiaryFixed }, { it.tertiaryFixedDim }),
        ContrastPair("onTertiaryFixedVariant on tertiaryFixed", { it.onTertiaryFixedVariant }, { it.tertiaryFixed }),
        ContrastPair(
            "onTertiaryFixedVariant on tertiaryFixedDim",
            { it.onTertiaryFixedVariant },
            { it.tertiaryFixedDim },
        ),
    )

private val nonTextPairs =
    listOf(
        ContrastPair("outline on surface", { it.outline }, { it.surface }),
        ContrastPair("primary on surfaceContainerHighest", { it.primary }, { it.surfaceContainerHighest }),
    )

internal fun nonTextContrastViolations(
    schemeName: String,
    scheme: ColorScheme,
): List<String> = violations(schemeName, scheme, nonTextPairs, NON_TEXT_MINIMUM)

internal fun textContrastViolations(
    schemeName: String,
    scheme: ColorScheme,
): List<String> = violations(schemeName, scheme, textPairs, BODY_TEXT_MINIMUM)

private fun violations(
    schemeName: String,
    scheme: ColorScheme,
    pairs: List<ContrastPair>,
    minimum: Double,
): List<String> =
    pairs.mapNotNull { pair ->
        val ratio = contrastRatio(pair.foreground(scheme), pair.background(scheme))
        "$schemeName scheme: ${pair.name} is %.2f:1, needs at least $minimum:1".format(ratio).takeIf { ratio < minimum }
    }
