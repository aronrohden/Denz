package dk.rohden.denz.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class DenzSemanticColorsTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    @Config(qualifiers = "notnight")
    fun personalRecordIsGoldInTheLightTheme() {
        assertThat(showSemanticColors().personalRecord).isEqualTo(Color(0xFF8A6A1F))
    }

    @Test
    @Config(qualifiers = "night")
    fun personalRecordIsGoldInTheDarkTheme() {
        assertThat(showSemanticColors().personalRecord).isEqualTo(Color(0xFFD9B45A))
    }

    @Test
    @Config(qualifiers = "notnight")
    fun progressGoalAchievedAndMissedFollowTheLightSchemeRoles() {
        val colors = showSemanticColors()

        assertThat(colors.progressFill).isEqualTo(DenzLightColorScheme.primary)
        assertThat(colors.progressTrack).isEqualTo(DenzLightColorScheme.surfaceContainerHighest)
        assertThat(colors.goalAchieved).isEqualTo(DenzLightColorScheme.secondary)
        assertThat(colors.missed).isEqualTo(DenzLightColorScheme.error)
    }

    @Test
    @Config(qualifiers = "night")
    fun progressGoalAchievedAndMissedFollowTheDarkSchemeRoles() {
        val colors = showSemanticColors()

        assertThat(colors.progressFill).isEqualTo(DenzDarkColorScheme.primary)
        assertThat(colors.progressTrack).isEqualTo(DenzDarkColorScheme.surfaceContainerHighest)
        assertThat(colors.goalAchieved).isEqualTo(DenzDarkColorScheme.secondary)
        assertThat(colors.missed).isEqualTo(DenzDarkColorScheme.error)
    }

    @Test
    fun everyMeaningColourIsVisibleAsAnIconOnItsSurfaceInBothSchemes() {
        val schemes =
            mapOf(
                "light" to (DenzLightColorScheme to LightSemanticColors),
                "dark" to (DenzDarkColorScheme to DarkSemanticColors),
            )

        val violations =
            schemes.flatMap { (name, pair) ->
                val (scheme, colors) = pair
                listOf(
                    "progressFill on progressTrack" to contrastRatio(colors.progressFill, colors.progressTrack),
                    "personalRecord on surface" to contrastRatio(colors.personalRecord, scheme.surface),
                    "goalAchieved on surface" to contrastRatio(colors.goalAchieved, scheme.surface),
                    "missed on surface" to contrastRatio(colors.missed, scheme.surface),
                ).filter { it.second < 3.0 }.map { "$name scheme: ${it.first} is %.2f:1".format(it.second) }
            }

        assertThat(violations).isEmpty()
    }

    private fun showSemanticColors(): DenzSemanticColors {
        lateinit var colors: DenzSemanticColors
        rule.setContent { DenzTheme { colors = DenzTheme.semanticColors } }
        rule.waitForIdle()
        return colors
    }
}
