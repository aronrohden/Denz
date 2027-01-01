package dk.rohden.denz.workout.ui

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.domain.workout.Rename
import dk.rohden.denz.testing.string
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test

private const val SWIPED = "swiped-workout"

/** What the user does on the workout screen forgets that the pinned card was swiped away. */
internal class WorkoutSessionInteractionFlowTest : WorkoutFlowBase() {
    private fun swipeAway() = rule.runOnIdle { runBlocking { workouts.dismissal.dismiss(SWIPED) } }

    private fun dismissed() = runBlocking { workouts.dismissal.workoutId.first() }

    private fun awaitBroughtBack() = awaitStored { dismissed() == null }

    @Test
    fun openingTheWorkoutScreenBringsTheCardBack() {
        swipeAway()

        startFromHome()

        awaitBroughtBack()
    }

    @Test
    fun loggingTheNextSetAndTypingAValueBringTheCardBack() {
        workouts.startStrength()
        startPushFromPlan()
        rule.waitForIdle()
        swipeAway()

        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()

        awaitBroughtBack()

        swipeAway()
        rule.onNode(hasSetTextAction() and hasText("Weight (lb)")).performScrollTo().performTextReplacement("62.5")

        awaitBroughtBack()
    }

    @Test
    fun aChangeMadeInTheBackgroundLeavesTheCardAway() {
        startFromHome()
        rule.waitForIdle()
        swipeAway()

        rule.runOnIdle { workouts.store.apply(Rename("Synced")) }
        awaitText("Synced")
        rule.waitForIdle()

        assertThat(dismissed()).isEqualTo(SWIPED)
    }
}
