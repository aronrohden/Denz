package dk.rohden.denz.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Test

class DenzColorSchemeRolesTest {
    @Test
    fun lightSchemeHoldsTheExactBrandingRoleValues() {
        val expected =
            mapOf(
                "primary" to 0xFF606342,
                "onPrimary" to 0xFFEDF4F5,
                "primaryContainer" to 0xFFB8CDC0,
                "onPrimaryContainer" to 0xFF353A26,
                "secondary" to 0xFF5A6B52,
                "onSecondary" to 0xFFFFFFFF,
                "secondaryContainer" to 0xFF99A88B,
                "onSecondaryContainer" to 0xFF353A26,
                "tertiary" to 0xFF6B5F3C,
                "onTertiary" to 0xFFEDF4F5,
                "tertiaryContainer" to 0xFFE9DFBF,
                "onTertiaryContainer" to 0xFF2A2410,
                "background" to 0xFFEDF4F5,
                "surface" to 0xFFEDF4F5,
                "surfaceContainerLowest" to 0xFFFFFFFF,
                "surfaceContainerLow" to 0xFFE8EFEE,
                "surfaceContainer" to 0xFFE3EAE8,
                "surfaceContainerHigh" to 0xFFDFE8E4,
                "surfaceContainerHighest" to 0xFFDBE6E0,
                "onSurface" to 0xFF353A26,
                "onBackground" to 0xFF353A26,
                "onSurfaceVariant" to 0xFF44483A,
                "outline" to 0xFF8C7F58,
                "outlineVariant" to 0xFFB8CDC0,
                "inverseSurface" to 0xFF353A26,
                "inverseOnSurface" to 0xFFEDF4F5,
                "inversePrimary" to 0xFFB8CDC0,
                "error" to 0xFFB3261E,
                "onError" to 0xFFFFFFFF,
            ).mapValues { Color(it.value) }

        assertThat(DenzLightColorScheme.roles().filterKeys { it in expected }).isEqualTo(expected)
    }

    @Test
    fun darkSchemeHoldsTheExactBrandingRoleValues() {
        val expected =
            mapOf(
                "background" to 0xFF1A1D12,
                "surface" to 0xFF1A1D12,
                "surfaceContainerLow" to 0xFF1F2217,
                "surfaceContainer" to 0xFF23261A,
                "surfaceContainerHigh" to 0xFF2B2F20,
                "surfaceContainerHighest" to 0xFF353A26,
                "onSurface" to 0xFFEDF4F5,
                "onBackground" to 0xFFEDF4F5,
                "onSurfaceVariant" to 0xFFC3C8B6,
                "primary" to 0xFFB8CDC0,
                "onPrimary" to 0xFF353A26,
                "primaryContainer" to 0xFF606342,
                "onPrimaryContainer" to 0xFFEDF4F5,
                "secondary" to 0xFF99A88B,
                "onSecondary" to 0xFF353A26,
                "tertiary" to 0xFFC9B98A,
                "onTertiary" to 0xFF353A26,
                "tertiaryContainer" to 0xFF5A4F2C,
                "onTertiaryContainer" to 0xFFECE0BC,
                "outline" to 0xFF8A8C6A,
                "outlineVariant" to 0xFF606342,
                "inverseSurface" to 0xFFEDF4F5,
                "inverseOnSurface" to 0xFF353A26,
                "error" to 0xFFF2B8B5,
                "onError" to 0xFF601410,
            ).mapValues { Color(it.value) }

        assertThat(DenzDarkColorScheme.roles().filterKeys { it in expected }).isEqualTo(expected)
    }

    @Test
    fun lightSchemeHoldsTheRecordedSeedGeneratedRolesForUnlistedRoles() {
        val expected =
            mapOf(
                "surfaceVariant" to 0xFFE5E3D5,
                "surfaceDim" to 0xFFDDDAD5,
                "surfaceBright" to 0xFFFCF9F4,
                "errorContainer" to 0xFFF9DEDC,
                "onErrorContainer" to 0xFF410E0B,
                "scrim" to 0xFF000000,
                "surfaceTint" to 0xFF484B2C,
                "primaryFixed" to 0xFFE3E6BC,
                "primaryFixedDim" to 0xFFC7C9A1,
                "onPrimaryFixed" to 0xFF1B1D04,
                "onPrimaryFixedVariant" to 0xFF46492A,
                "secondaryFixed" to 0xFFE4E4D0,
                "secondaryFixedDim" to 0xFFC8C8B4,
                "onSecondaryFixed" to 0xFF1B1C10,
                "onSecondaryFixedVariant" to 0xFF474839,
                "tertiaryFixed" to 0xFFF4DBF6,
                "tertiaryFixedDim" to 0xFFD7BFDA,
                "onTertiaryFixed" to 0xFF251629,
                "onTertiaryFixedVariant" to 0xFF524157,
            ).mapValues { Color(it.value) }

        assertThat(DenzLightColorScheme.roles().filterKeys { it in expected }).isEqualTo(expected)
    }

    @Test
    fun darkSchemeHoldsTheRecordedSeedGeneratedRolesForUnlistedRoles() {
        val expected =
            mapOf(
                "secondaryContainer" to 0xFF474839,
                "onSecondaryContainer" to 0xFFE4E4D0,
                "inversePrimary" to 0xFF5E6140,
                "surfaceVariant" to 0xFF47473E,
                "surfaceDim" to 0xFF141311,
                "surfaceBright" to 0xFF3A3936,
                "surfaceContainerLowest" to 0xFF0E0E0C,
                "errorContainer" to 0xFF8C1D18,
                "onErrorContainer" to 0xFFF9DEDC,
                "scrim" to 0xFF000000,
                "surfaceTint" to 0xFFC7C9A1,
                "primaryFixed" to 0xFFE3E6BC,
                "primaryFixedDim" to 0xFFC7C9A1,
                "onPrimaryFixed" to 0xFF1B1D04,
                "onPrimaryFixedVariant" to 0xFF46492A,
                "secondaryFixed" to 0xFFE4E4D0,
                "secondaryFixedDim" to 0xFFC8C8B4,
                "onSecondaryFixed" to 0xFF1B1C10,
                "onSecondaryFixedVariant" to 0xFF474839,
                "tertiaryFixed" to 0xFFF4DBF6,
                "tertiaryFixedDim" to 0xFFD7BFDA,
                "onTertiaryFixed" to 0xFF251629,
                "onTertiaryFixedVariant" to 0xFF524157,
            ).mapValues { Color(it.value) }

        assertThat(DenzDarkColorScheme.roles().filterKeys { it in expected }).isEqualTo(expected)
    }
}

internal fun ColorScheme.roles(): Map<String, Color> =
    mapOf(
        "primary" to primary,
        "onPrimary" to onPrimary,
        "primaryContainer" to primaryContainer,
        "onPrimaryContainer" to onPrimaryContainer,
        "secondary" to secondary,
        "onSecondary" to onSecondary,
        "secondaryContainer" to secondaryContainer,
        "onSecondaryContainer" to onSecondaryContainer,
        "tertiary" to tertiary,
        "onTertiary" to onTertiary,
        "tertiaryContainer" to tertiaryContainer,
        "onTertiaryContainer" to onTertiaryContainer,
        "background" to background,
        "onBackground" to onBackground,
        "surface" to surface,
        "onSurface" to onSurface,
        "surfaceVariant" to surfaceVariant,
        "onSurfaceVariant" to onSurfaceVariant,
        "surfaceDim" to surfaceDim,
        "surfaceBright" to surfaceBright,
        "surfaceContainerLowest" to surfaceContainerLowest,
        "surfaceContainerLow" to surfaceContainerLow,
        "surfaceContainer" to surfaceContainer,
        "surfaceContainerHigh" to surfaceContainerHigh,
        "surfaceContainerHighest" to surfaceContainerHighest,
        "outline" to outline,
        "outlineVariant" to outlineVariant,
        "inverseSurface" to inverseSurface,
        "inverseOnSurface" to inverseOnSurface,
        "inversePrimary" to inversePrimary,
        "error" to error,
        "onError" to onError,
        "errorContainer" to errorContainer,
        "onErrorContainer" to onErrorContainer,
        "scrim" to scrim,
        "surfaceTint" to surfaceTint,
        "primaryFixed" to primaryFixed,
        "primaryFixedDim" to primaryFixedDim,
        "onPrimaryFixed" to onPrimaryFixed,
        "onPrimaryFixedVariant" to onPrimaryFixedVariant,
        "secondaryFixed" to secondaryFixed,
        "secondaryFixedDim" to secondaryFixedDim,
        "onSecondaryFixed" to onSecondaryFixed,
        "onSecondaryFixedVariant" to onSecondaryFixedVariant,
        "tertiaryFixed" to tertiaryFixed,
        "tertiaryFixedDim" to tertiaryFixedDim,
        "onTertiaryFixed" to onTertiaryFixed,
        "onTertiaryFixedVariant" to onTertiaryFixedVariant,
    )
