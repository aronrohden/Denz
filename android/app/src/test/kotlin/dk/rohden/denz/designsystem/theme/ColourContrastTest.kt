package dk.rohden.denz.designsystem.theme

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEmpty
import assertk.assertions.single
import org.junit.Test

class ColourContrastTest {
    @Test
    fun everyTextPairMeetsBodyTextContrastInTheLightAndDarkSchemes() {
        val violations =
            textContrastViolations("light", DenzLightColorScheme) +
                textContrastViolations("dark", DenzDarkColorScheme)

        assertThat(violations).isEmpty()
    }

    @Test
    fun everyNonTextPairMeetsUiComponentContrastInTheLightAndDarkSchemes() {
        val violations =
            nonTextContrastViolations("light", DenzLightColorScheme) +
                nonTextContrastViolations("dark", DenzDarkColorScheme)

        assertThat(violations).isEmpty()
    }

    @Test
    fun aColourChangeThatBreaksAPairIsReportedWithThePairAndTheScheme() {
        val regressed = DenzLightColorScheme.copy(outline = Mist)

        val violations = nonTextContrastViolations("light", regressed)

        assertThat(violations).single().contains("light scheme: outline on surface")
    }
}
