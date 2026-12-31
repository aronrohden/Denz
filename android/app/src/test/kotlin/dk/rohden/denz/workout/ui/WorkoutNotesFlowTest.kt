package dk.rohden.denz.workout.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.navigation.LogDetailRoute
import dk.rohden.denz.testing.string
import org.junit.Test
import org.robolectric.annotation.Config

private const val TIMEOUT_MILLIS = 5_000L

/** Writing notes in a running workout, over real storage. */
internal class WorkoutNotesFlowTest : WorkoutFlowBase() {
    private fun type(text: String) {
        val field = hasSetTextAction() and hasText(string(R.string.program_notes))
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(field).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(field).performTextReplacement(text)
        rule.waitForIdle()
    }

    private fun closeSheet() {
        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .performSemanticsAction(SemanticsActions.Dismiss)
        rule.waitForIdle()
    }

    private fun workout() = checkNotNull(workouts.store.workout.value)

    @Test
    @Config(qualifiers = "w411dp-h1100dp")
    fun aNoteOnACompletedSetShowsOnItInTheWorkoutAndInTheLogDetail() {
        workouts.startStrength()
        startPushFromPlan()
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        awaitStored { statuses().first().code == "completed" }

        rule.onNodeWithText("Set 1", useUnmergedTree = true).performTouchInput { longClick() }
        rule.onNodeWithText(string(R.string.workout_skip_set)).assertDoesNotExist()
        rule.onNode(hasText(string(R.string.workout_add_note)) and hasAnyAncestor(isPopup())).performClick()
        type("knee felt off")
        closeSheet()

        awaitText("knee felt off")
        assertThat(
            storedSets().first().note,
        ).isEqualTo("knee felt off")
        rule.onNodeWithText(string(R.string.workout_finish_workout)).assertDoesNotExist()
        rule.onNodeWithContentDescription(string(R.string.workout_finish)).performClick()
        awaitDestination<LogDetailRoute>()
        awaitText("knee felt off")
    }

    @Test
    @Config(qualifiers = "w411dp-h1100dp")
    fun thePlanNoteIsReadOnlyAndTheOtherNotesAreWrittenFromTheCardAndTheMenu() {
        workouts.startStrength()
        startPushFromPlan()

        awaitText("Slow")
        rule.onNodeWithText("Slow").performClick()
        rule.onNode(hasSetTextAction() and hasText(string(R.string.program_notes))).assertDoesNotExist()

        rule.onNodeWithText(string(R.string.workout_add_machine_note)).performScrollTo().performClick()
        rule.onNodeWithText("Machine settings at My gym").assertIsDisplayed()
        type("m".repeat(201))
        rule.onNodeWithText("Use at most 200 characters").assertIsDisplayed()
        type("seat 4")
        closeSheet()
        awaitText("seat 4")
        rule.onNodeWithText(string(R.string.workout_add_machine_note)).assertDoesNotExist()

        rule.onNodeWithText(string(R.string.workout_add_note)).performScrollTo().performClick()
        type("elbows in")
        type("n".repeat(1_001))
        rule.onNodeWithText("Use at most 1000 characters").assertExists()
        closeSheet()
        awaitText("elbows in")
        assertThat(workout().exercises.first().note).isEqualTo("elbows in")

        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        rule.onNodeWithText(string(R.string.workout_note)).performClick()
        type("good day")
        closeSheet()
        awaitStored { workout().note == "good day" }
    }
}
