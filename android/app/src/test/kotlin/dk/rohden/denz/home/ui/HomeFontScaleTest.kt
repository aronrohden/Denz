package dk.rohden.denz.home.ui

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import assertk.assertThat
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.TopLevelDestination
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.FakeHomeWorkouts
import dk.rohden.denz.testing.FontScaleCase
import dk.rohden.denz.testing.TALL_CONTENT_ROWS
import dk.rohden.denz.testing.TestHomeRoute
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.scrollCurrentViewToEnd
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import dk.rohden.denz.testing.tallWorkoutContent
import dk.rohden.denz.testing.workoutRow
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class HomeFontScaleTest(
    private val case: FontScaleCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theTitleNavigationToggleAndPinnedActionStayReachable() {
        rule.showApp()

        rule.screenTitle(R.string.home_title).assertIsDisplayed()
        TopLevelDestination.entries.forEach { rule.navigationItem(it.label).assertIsDisplayed() }
        // Both views are side by side in an expanded window, without a toggle.
        if (case.widthDp < EXPANDED_WIDTH_DP) {
            listOf(R.string.home_view_current, R.string.home_view_progress).forEach {
                rule.onNodeWithText(string(it)).assertIsDisplayed()
            }
        }
        val pinnedAction = rule.onNodeWithText(string(R.string.workout_start_empty)).assertIsDisplayed()
        assertThat(pinnedAction.bounds().left).isGreaterThanOrEqualTo(0f)
        assertThat(pinnedAction.bounds().right).isLessThanOrEqualTo(rule.onRoot().bounds().right)
        assertThat(pinnedAction.bounds().bottom).isLessThanOrEqualTo(rule.onRoot().bounds().bottom)
    }

    @Test
    fun theContentStaysScrollableToItsLastRowAboveThePinnedAction() {
        val scope = newTestScope()
        val viewModel =
            newHomeViewModel(scope = scope, workouts = FakeHomeWorkouts(reviews = tallWorkoutContent()))
        rule.setContent { DenzTheme { TestHomeRoute(viewModel) } }

        rule.scrollCurrentViewToEnd()

        val lastRow = rule.onNodeWithText(workoutRow(TALL_CONTENT_ROWS - 1)).assertIsDisplayed()

        val pinnedAction = rule.onNodeWithText(string(R.string.workout_start_empty)).assertIsDisplayed()
        assertThat(lastRow.bounds().bottom).isLessThanOrEqualTo(pinnedAction.bounds().top)
        scope.cancel()
    }

    private fun SemanticsNodeInteraction.bounds() = fetchSemanticsNode().boundsInRoot

    companion object {
        private const val EXPANDED_WIDTH_DP = 840

        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<FontScaleCase> = FontScaleCase.all
    }
}
