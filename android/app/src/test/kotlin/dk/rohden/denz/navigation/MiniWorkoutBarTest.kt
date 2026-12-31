package dk.rohden.denz.navigation

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.string
import dk.rohden.denz.workout.ui.MINI_WORKOUT_BAR_TAG
import dk.rohden.denz.workout.ui.MiniBarExercise
import dk.rohden.denz.workout.ui.MiniBarUiState
import dk.rohden.denz.workout.ui.MiniWorkoutBar
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val CONTENT_TAG = "content"
private const val ROWS = 60

/** Where the mini workout bar sits in the navigation scaffold, and what it shows. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class MiniWorkoutBarTest {
    @get:Rule
    val rule = createComposeRule()

    private var seconds = 0L

    private fun show(exercise: MiniBarExercise? = MiniBarExercise("Cable Row", 2, 3)) {
        val workout = MiniBarUiState("workout", "Push", 0, exercise)
        rule.setContent {
            DenzTheme {
                DenzNavigationScaffold(
                    selected = TopLevelDestination.Plan,
                    onSelect = {},
                    bottomAccessory = { MiniWorkoutBar(workout, elapsedSeconds = { seconds }, onOpen = {}) },
                ) {
                    DenzScaffold(title = stringResource(R.string.plan_title)) { padding ->
                        LazyColumn(Modifier.testTag(CONTENT_TAG), contentPadding = padding) {
                            items(ROWS) { Text(string(R.string.placeholder_row, it)) }
                        }
                    }
                }
            }
        }
    }

    private fun bar() = rule.onNodeWithTag(MINI_WORKOUT_BAR_TAG)

    private fun lastRow() = rule.onNodeWithText(string(R.string.placeholder_row, ROWS - 1))

    @Test
    fun itShowsTheExerciseWithItsProgressAndTheElapsedTimeAsItPasses() {
        show()

        rule.onNodeWithText("Push", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Cable Row 2/3", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("00:00", useUnmergedTree = true).assertIsDisplayed()
        bar().assertHeightIsAtLeast(56.dp)

        seconds = 3_725
        rule.mainClock.advanceTimeBy(1_000)

        rule.onNodeWithText("1:02:05", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun aWarmUpIsNamedInsteadOfASetNumber() {
        show(MiniBarExercise("Cable Row", null, 3))

        rule.onNodeWithText("Cable Row · Warm-up", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun onAPhoneItSitsAboveTheNavigationBarAndTheLastItemScrollsClearOfIt() {
        show()

        rule.onNodeWithTag(CONTENT_TAG).performScrollToIndex(ROWS - 1)
        rule.waitForIdle()

        val bar = bar().getBoundsInRoot()
        assertThat(bar.bottom).isLessThanOrEqualTo(rule.navigationItem(R.string.plan_title).getBoundsInRoot().top)
        assertThat(lastRow().assertIsDisplayed().getBoundsInRoot().bottom).isLessThanOrEqualTo(bar.top)
    }

    @Test
    fun itStaysAtTheBottomEdgeWhenTheBottomBarHidesOnScroll() {
        show()

        rule.onNodeWithTag(CONTENT_TAG).performTouchInput { swipeUp() }

        rule.navigationItem(R.string.plan_title).assertIsNotDisplayed()
        bar().assertIsDisplayed()
        assertThat(bar().getBoundsInRoot().bottom).isEqualTo(rule.onRoot().getBoundsInRoot().bottom)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun onATabletItSitsAtTheBottomOfTheContentBesideTheRail() {
        show()

        rule.onNodeWithTag(CONTENT_TAG).performScrollToIndex(ROWS - 1)
        rule.waitForIdle()

        val bar = bar().assertIsDisplayed().getBoundsInRoot()
        assertThat(bar.left).isGreaterThanOrEqualTo(rule.navigationItem(R.string.plan_title).getBoundsInRoot().right)
        assertThat(bar.bottom).isEqualTo(rule.onRoot().getBoundsInRoot().bottom)
        assertThat(lastRow().assertIsDisplayed().getBoundsInRoot().bottom).isLessThanOrEqualTo(bar.top)
    }
}
