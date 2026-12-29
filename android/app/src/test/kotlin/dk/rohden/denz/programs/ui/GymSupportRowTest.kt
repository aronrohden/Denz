package dk.rohden.denz.programs.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.recovery.ui.CONFLICT_LIST_SHEET_TAG
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class GymSupportRowTest {
    @get:Rule
    val rule = createComposeRule()

    private val gyms = (1..20).map { GymItem("gym-$it", "Gym $it", missing = emptyList()) }

    @After
    fun resetFontScale() {
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test
    fun theWarningCountIsShownAndOpensTheConflictsAlsoWithMoreGymsThanFit() {
        show()

        overflow().assertIsDisplayed()
        rule.onNodeWithText("62 recovery warnings").assertIsDisplayed().performClick()

        rule.onNodeWithTag(CONFLICT_LIST_SHEET_TAG).assertIsDisplayed()
    }

    @Test
    fun aWarningCountThatDoesNotFitAtDoubleFontScaleOpensTheConflictsFromTheListOfAll() {
        RuntimeEnvironment.setFontScale(2f)
        show()

        overflow().performClick()
        rule.onNodeWithText("All indicators").assertIsDisplayed()
        rule
            .onNode(hasText("62 recovery warnings") and hasText("Recovery warning") and hasClickAction())
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        rule.onNodeWithTag(CONFLICT_LIST_SHEET_TAG).assertIsDisplayed()
        rule.onNodeWithText("All indicators").assertDoesNotExist()
    }

    // The row also measures the widest such pill, without showing it.
    private fun overflow(): SemanticsNodeInteraction {
        val pills = rule.onAllNodes(hasContentDescription("more indicators", substring = true))
        return pills[pills.fetchSemanticsNodes().indices.first { pills[it].isDisplayed() }]
    }

    private fun show() =
        rule.setContent {
            DenzTheme {
                Box(Modifier.width(363.dp)) { GymSupportRow(gyms = gyms, recoveryCount = 62) }
            }
        }
}
