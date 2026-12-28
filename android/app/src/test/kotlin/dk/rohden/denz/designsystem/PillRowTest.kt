package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isBetween
import assertk.assertions.isEqualTo
import dk.rohden.denz.designsystem.theme.DenzTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class PillRowTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun indicatorsThatDoNotFitAreFollowedByOnePlusNPillWhoseTapListsThemAll() {
        rule.setContent {
            DenzTheme {
                Box(Modifier.width(NARROW_ROW_DP.dp)) { PillRow(indicators(INDICATOR_COUNT)) }
            }
        }

        val indicators = rule.onAllNodesWithContentDescription("Indicator", substring = true)
        val shown = (0 until indicators.fetchSemanticsNodes().size).count { indicators[it].isDisplayed() }
        assertThat(shown).isBetween(1, INDICATOR_COUNT - 1)
        rule.onNodeWithText("+${INDICATOR_COUNT - shown}").assertIsDisplayed().performClick()

        (1..INDICATOR_COUNT).forEach { rule.onNodeWithText("Indicator $it").assertIsDisplayed() }
    }

    @Test
    fun theListOfAllIndicatorsScrollsToTheOnesThatDoNotFitTheScreen() {
        rule.setContent {
            DenzTheme {
                Box(Modifier.width(NARROW_ROW_DP.dp)) { PillRow(indicators(MANY_INDICATORS)) }
            }
        }

        rule
            .onAllNodesWithContentDescription(
                "more",
                substring = true,
            ).filterToOne(!hasText("+$MANY_INDICATORS"))
            .performClick()

        rule.onNodeWithText("Reason $MANY_INDICATORS").performScrollTo().assertIsDisplayed()
    }

    private fun indicators(count: Int) =
        (1..count).map {
            PillSpec(
                meaning = FitnessMeaning.ProgressOnTrack,
                icon = DenzIcons.StatusProgress,
                name = "Indicator $it",
                detail = PillDetail("Indicator $it", "Reason $it"),
            )
        }

    private companion object {
        const val NARROW_ROW_DP = 220
        const val INDICATOR_COUNT = 5
        const val MANY_INDICATORS = 30
    }
}
