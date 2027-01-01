package dk.rohden.denz.workout.ui

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.navigation.LogDetailRoute
import dk.rohden.denz.navigation.PlanGraph
import dk.rohden.denz.navigation.WorkoutSummaryRoute
import dk.rohden.denz.testing.string
import org.junit.Test

private const val TIMEOUT_MILLIS = 5_000L

/** From the calendar to the log of a workout and back, over the app and real storage. */
internal class WorkoutLogFlowTest : WorkoutFlowBase() {
    private val session get() = string(R.string.calendar_session_heading, "Strength", "Push")

    private fun showCalendar() {
        rule.runOnIdle { navController.navigate(PlanGraph) }
        awaitText(session)
    }

    @Test
    fun theCalendarOpensTheLogOfAPerformedWorkoutWhichIsEditedThere() {
        workouts.startStrength()
        startPushFromPlan()
        val id = checkNotNull(workouts.store.workout.value).id
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        rule.onNodeWithContentDescription(string(R.string.workout_finish)).performClick()
        awaitDestination<WorkoutSummaryRoute>()
        rule.onNodeWithText(string(R.string.action_done)).performClick()
        awaitText(string(R.string.calendar_status_done))

        rule.onNodeWithText(session).performClick()

        awaitDestination<LogDetailRoute>()
        awaitText("Set 1")
        rule.onAllNodesWithText("Set 1")[0].performScrollTo().performClick()
        rule.onNode(hasSetTextAction() and hasText("Reps")).performScrollTo().performTextReplacement("6")
        awaitStored {
            checkNotNull(workouts.stored(id))
                .toWorkout()
                .exercises
                .first()
                .sets
                .first()
                .values
                .reps == 6
        }
    }

    @Test
    fun theCalendarOpensTheWorkoutScreenOfTheActiveWorkout() {
        workouts.startStrength()
        startPushFromPlan()
        rule.runOnIdle { backDispatcher.onBackPressed() }
        showCalendar()

        rule.onNodeWithText(session).performClick()

        awaitWorkoutScreen()
    }

    @Test
    fun aPastWorkoutIsDiscardedFromItsLogAndBroughtBackByUndo() {
        workouts.startStrength()
        startPushFromPlan()
        val id = checkNotNull(workouts.store.workout.value).id
        rule.onNodeWithContentDescription(string(R.string.workout_finish)).performClick()
        openLogFromSummary()

        awaitText("Set 1")
        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        rule.onNodeWithText(string(R.string.workout_discard)).performClick()

        awaitText("Push discarded")
        awaitStored { workouts.stored(id)?.log?.deletedAt != null }
        rule.onNodeWithText(string(R.string.action_undo)).performClick()

        awaitStored { workouts.stored(id)?.log?.deletedAt == null }
        assertThat(workouts.stored(id)?.log?.state).isEqualTo("completed")
    }
}
