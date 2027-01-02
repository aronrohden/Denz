package dk.rohden.denz.home.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.FakeHomeWorkouts
import dk.rohden.denz.testing.TALL_CONTENT_ROWS
import dk.rohden.denz.testing.TallWorkoutContent
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import dk.rohden.denz.testing.scrollCurrentViewToEnd
import dk.rohden.denz.testing.string
import dk.rohden.denz.testing.workoutRow
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HomePinnedActionTest {
    private val scope = newTestScope()
    private val workouts = FakeHomeWorkouts()
    private val opened = mutableListOf<String>()

    @get:Rule
    val rule = createComposeRule()

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun tappingStartEmptyWorkoutStartsAQuickWorkoutAndOpensIt() {
        showHome()

        startEmpty().performClick()
        rule.waitForIdle()

        assertThat(workouts.quickStarts).isEqualTo(1)
        assertThat(opened).containsExactly("quick-1")
    }

    @Test
    fun itStaysAtTheBottomAndTheLastContentScrollsClearOfIt() {
        showHome()

        rule.scrollCurrentViewToEnd()

        val last = rule.onNodeWithText(workoutRow(TALL_CONTENT_ROWS - 1)).assertIsDisplayed()

        val action = startEmpty().assertIsDisplayed().fetchSemanticsNode()
        assertThat(last.fetchSemanticsNode().boundsInRoot.bottom).isLessThanOrEqualTo(action.boundsInRoot.top)
    }

    @Test
    fun itIsShownOnTheProgressViewToo() {
        showHome()

        rule.onNode(isSelectable() and hasText(string(R.string.home_view_progress))).performClick()

        startEmpty().assertIsDisplayed().assertIsEnabled()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun itIsShownWithBothViewsSideBySide() {
        showHome()

        startEmpty().assertIsDisplayed().assertIsEnabled()
    }

    @Test
    fun itIsHiddenOnBothViewsWhileAWorkoutIsLive() {
        workouts.live.value = true
        showHome()
        startEmpty().assertDoesNotExist()

        rule.onNode(isSelectable() and hasText(string(R.string.home_view_progress))).performClick()

        startEmpty().assertDoesNotExist()
    }

    @Test
    fun itsPlaceStaysEmptyUntilItIsKnownThatNoWorkoutIsLiveAndNothingAboveMovesThen() {
        workouts.live.value = null
        showHome()
        startEmpty().assertDoesNotExist()
        val firstRow = rule.onNodeWithText(workoutRow(0)).fetchSemanticsNode().boundsInRoot
        val viewBounds = currentViewBounds()

        workouts.live.value = false

        startEmpty().assertIsDisplayed()
        assertThat(rule.onNodeWithText(workoutRow(0)).fetchSemanticsNode().boundsInRoot).isEqualTo(firstRow)
        assertThat(currentViewBounds()).isEqualTo(viewBounds)
    }

    private fun currentViewBounds() =
        rule.onNodeWithText(workoutRow(0)).fetchSemanticsNode().let { row ->
            generateSequence(row) { it.parent }
                .first { SemanticsProperties.VerticalScrollAxisRange in it.config }
                .boundsInRoot
        }

    private fun startEmpty() = rule.onNodeWithText(string(R.string.workout_start_empty))

    private fun showHome() {
        val viewModel = newHomeViewModel(scope = scope, workouts = workouts)
        rule.setContent {
            DenzTheme {
                HomeRoute(viewModel, onOpenWorkout = { opened += it }, workoutEntry = { TallWorkoutContent() })
            }
        }
    }
}
