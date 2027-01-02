package dk.rohden.denz.designsystem.bodymap

import assertk.assertThat
import assertk.assertions.isGreaterThanOrEqualTo
import dk.rohden.denz.designsystem.theme.DenzDarkColorScheme
import dk.rohden.denz.designsystem.theme.DenzLightColorScheme
import dk.rohden.denz.designsystem.theme.contrastRatio
import org.junit.Test

private const val NON_TEXT_MINIMUM = 3.0

class BodyMapContrastTest {
    @Test
    fun theFillsAndOutlinesOfTheBodyMapAndTheChipsMeetTheNonTextContrast() {
        listOf(DenzLightColorScheme, DenzDarkColorScheme).forEach { colors ->
            listOf(
                // A strong region, and the outline of a light one, against the neutral body.
                "primary on surfaceContainerHighest" to (colors.primary to colors.surfaceContainerHighest),
                // The outline of a light region against its fill, which also sets it apart from a strong one.
                "primary on primaryContainer" to (colors.primary to colors.primaryContainer),
                // The edge of the body and the outline of a light chip on a card.
                "outline on surfaceContainerHighest" to (colors.outline to colors.surfaceContainerHighest),
            ).forEach { (name, pair) ->
                assertThat(contrastRatio(pair.first, pair.second), name).isGreaterThanOrEqualTo(NON_TEXT_MINIMUM)
            }
        }
    }

    @Test
    fun theHatchOfAMediumRegionMeetsTheNonTextContrastAgainstItsFillAndTheBody() {
        listOf(DenzLightColorScheme, DenzDarkColorScheme).forEach { colors ->
            listOf(colors.primaryContainer, colors.surfaceContainerHighest).forEach {
                assertThat(contrastRatio(colors.primary, it)).isGreaterThanOrEqualTo(NON_TEXT_MINIMUM)
            }
        }
    }
}
