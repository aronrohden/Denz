package dk.rohden.denz.home.ui

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.R
import dk.rohden.denz.data.workout.PendingReview
import dk.rohden.denz.designsystem.PROGRESS_STRIP_TAG
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.testing.FakeHomeWorkouts
import dk.rohden.denz.testing.NoWorkoutActions
import dk.rohden.denz.testing.TestHomeRoute
import dk.rohden.denz.testing.assertIsCutAfterLines
import dk.rohden.denz.testing.liveWorkout
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import dk.rohden.denz.testing.string
import dk.rohden.denz.testing.tallWorkoutContent
import dk.rohden.denz.testing.workoutRow
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** The review notes and the card's progress strip, from what the ViewModel is told. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HomeReviewNoteTest {
    private val scope = newTestScope()
    private val workouts = FakeHomeWorkouts()
    private val openedLogs = mutableListOf<String>()

    @get:Rule
    val rule = createComposeRule()

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun eachNoteNamesItsWorkoutAndCountNewestFirstWithReviewAndDismiss() {
        workouts.reviews.value = listOf(PendingReview("new", "Pull", 2), PendingReview("old", "Push", 1))

        showHome()

        val newer = rule.onNodeWithText("Pull").assertIsDisplayed().fetchSemanticsNode()
        val older = rule.onNodeWithText("Push").assertIsDisplayed().fetchSemanticsNode()
        assertThat(newer.boundsInRoot.top).isLessThan(older.boundsInRoot.top)
        rule.onNodeWithText("Auto-finished: 2 exercises marked skipped – review").assertIsDisplayed()
        rule.onNodeWithText("Auto-finished: 1 exercise marked skipped – review").assertIsDisplayed()
        assertThat(actions(R.string.workout_auto_finished_review_action)).isEqualTo(2)
        assertThat(actions(R.string.workout_auto_finished_dismiss)).isEqualTo(2)
    }

    @Test
    fun anOverLongWorkoutNameIsCut() {
        val name = "Upper body strength and conditioning ".repeat(10)
        workouts.reviews.value = listOf(PendingReview("long", name, 1))

        showHome()

        rule.onNodeWithText(name, useUnmergedTree = true).assertIsCutAfterLines(3)
    }

    @Test
    fun reviewOpensTheLogAndTakesTheNoteAway() {
        workouts.reviews.value = listOf(PendingReview("push", "Push", 2))
        showHome()

        rule.onNodeWithText(string(R.string.workout_auto_finished_review_action)).performClick()

        assertThat(workouts.reviewed).containsExactly("push")
        assertThat(openedLogs).containsExactly("push")
        rule.onNodeWithText("Push").assertDoesNotExist()
    }

    @Test
    fun dismissTakesTheNoteAwayWithoutOpeningTheLog() {
        workouts.reviews.value = listOf(PendingReview("push", "Push", 2))
        showHome()

        rule.onNodeWithText(string(R.string.workout_auto_finished_dismiss)).performClick()

        assertThat(workouts.reviewed).containsExactly("push")
        assertThat(openedLogs).isEmpty()
        rule.onNodeWithText("Push").assertDoesNotExist()
    }

    @Test
    fun aDismissThatCannotBeStoredShowsTheNoteAgainWithAMessage() {
        workouts.reviews.value = listOf(PendingReview("push", "Push", 2))
        showHome()
        rule.onNodeWithText(string(R.string.workout_auto_finished_dismiss)).performClick()

        rule.runOnIdle { workouts.reviewWrite.complete(false) }

        rule.onNodeWithText("Push").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.workout_write_failed)).assertIsDisplayed()
    }

    @Test
    fun aCardThatAppearsAboveTheTopOfTheListIsShown() {
        workouts.reviews.value = tallWorkoutContent()
        showHome()
        rule.onNodeWithText(workoutRow(0)).assertIsDisplayed()

        workouts.snapshot.value = liveWorkout()
        workouts.live.value = true

        rule.onNodeWithTag(ACTIVE_WORKOUT_CARD_TAG).assertIsDisplayed()
    }

    @Test
    fun theStripShowsEveryExercisesStatusAndSaysThemWithTheCurrentOne() {
        val statuses =
            listOf(
                ExerciseStatus.COMPLETED,
                ExerciseStatus.PARTIAL,
                ExerciseStatus.SKIPPED,
                ExerciseStatus.CURRENT,
                ExerciseStatus.PENDING,
            )
        val workout =
            ActiveWorkoutModel("live", "Push", Instant.EPOCH, statuses, ActiveExercise("Cable Row", 2, 3))

        rule.setContent { DenzTheme { ActiveWorkoutCard(workout, NoWorkoutActions) } }

        statuses.forEachIndexed { index, status ->
            rule.onNodeWithTag("progress_segment_${index}_${status.name}", useUnmergedTree = true).assertExists()
        }
        rule
            .onNodeWithTag(PROGRESS_STRIP_TAG)
            .assert(
                hasContentDescription("Completed: 1, partial: 1, skipped: 1, pending: 1. Current: Cable Row"),
            )
    }

    private fun actions(label: Int) = rule.onAllNodesWithText(string(label)).fetchSemanticsNodes().size

    private fun showHome() {
        val viewModel = newHomeViewModel(scope = scope, workouts = workouts)
        rule.setContent {
            DenzTheme { TestHomeRoute(viewModel, onOpenWorkout = {}, onOpenLog = { openedLogs += it }) }
        }
    }
}
