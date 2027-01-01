package dk.rohden.denz.workout.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.testing.string
import org.junit.Test
import org.robolectric.annotation.Config

private const val TIMEOUT_MILLIS = 5_000L

/** The workout screen after the process ended: saved state and storage are all that is left. */
internal class WorkoutRestoreTest : WorkoutFlowBase() {
    private fun endAndReopen() {
        workouts.endProcess()
        checkNotNull(restoration).emulateSavedInstanceStateRestore()
        awaitWorkoutScreen()
    }

    private fun scrolled() =
        rule
            .onNodeWithTag(WORKOUT_CONTENT_TAG)
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
            .value()

    @Test
    @Config(qualifiers = "h800dp")
    fun theScreenComesBackWithTheCurrentSetAndWhatWasTyped() {
        restoration = StateRestorationTester(rule)
        workouts.startStrength()
        startPushFromPlan()
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { statuses().first() == SetStatus.Known.COMPLETED }
        // The rest ends here, as it does not outlive the process.
        awaitTag(REST_PANEL_TAG)
        rule.onNodeWithText(string(R.string.workout_rest_skip)).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodesWithTag(REST_PANEL_TAG).fetchSemanticsNodes().isEmpty() }
        rule.waitForIdle()
        rule.onNode(hasSetTextAction() and hasText("Weight (lb)")).performTextReplacement("62.5")

        endAndReopen()

        awaitExercise("Barbell Bench press")
        rule.onNode(hasSetTextAction() and hasText("62.5")).assertIsDisplayed()
        awaitStored { storedSets().getOrNull(1)?.values?.weightKg != null }
        assertThat(statuses())
            .isEqualTo(listOf(SetStatus.Known.COMPLETED, SetStatus.Known.PENDING, SetStatus.Known.PENDING))
    }

    @Test
    @Config(qualifiers = "h800dp")
    fun stoppingTheAppStoresWhatIsStillBeingTyped() {
        workouts.startStrength()
        startPushFromPlan()
        val id = checkNotNull(workouts.store.workout.value).id
        rule.onNode(hasSetTextAction() and hasText("Weight (lb)")).performTextReplacement("62.5")
        assertThat(storedWeight(id)).isNull()

        rule.runOnIdle {
            val activity = view.context as ComponentActivity
            (activity.lifecycle as LifecycleRegistry).handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }

        data.awaitWrites()
        assertThat(storedWeight(id)).isNotNull()
    }

    private fun storedWeight(id: String) =
        checkNotNull(workouts.stored(id))
            .toWorkout()
            .exercises
            .first()
            .sets
            .first()
            .values
            .weightKg

    @Test
    fun theExpandedListIsStillExpanded() {
        restoration = StateRestorationTester(rule)
        startFromHome()
        openList()

        endAndReopen()

        awaitTag(EXERCISE_LIST_TAG)
        listRow("Barbell Bench press").assertIsDisplayed()
    }

    // A screen small enough that the sets reach far below it.
    @Test
    @Config(qualifiers = "w320dp-h470dp")
    fun theScreenIsScrolledToWhereItWas() {
        restoration = StateRestorationTester(rule)
        startFromHome()
        rule.onNodeWithTag(WORKOUT_CONTENT_TAG).performScrollToIndex(6)
        rule.waitForIdle()
        val before = scrolled()
        assertThat(before).isGreaterThan(0f)

        endAndReopen()

        awaitTag(WORKOUT_CONTENT_TAG)
        awaitStored { scrolled() > 0f }
        assertThat(scrolled()).isEqualTo(before)
    }
}
