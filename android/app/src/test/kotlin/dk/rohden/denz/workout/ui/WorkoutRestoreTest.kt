package dk.rohden.denz.workout.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.domain.workout.EditNote
import dk.rohden.denz.domain.workout.EditValues
import dk.rohden.denz.domain.workout.NoteTarget
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.navigation.PlanRoute
import dk.rohden.denz.testing.string
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.robolectric.annotation.Config
import java.time.Duration

private const val TIMEOUT_MILLIS = 5_000L
private const val SLOW_READ_MILLIS = 1_500L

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
        // The rest keeps running, and comes back with the screen.
        awaitTag(REST_PANEL_TAG)
        rule.onNode(hasSetTextAction() and hasText("Weight (lb)")).performTextReplacement("62.5")

        endAndReopen()

        awaitExercise("Barbell Bench press")
        awaitTag(REST_PANEL_TAG)
        rule.onNode(hasSetTextAction() and hasText("62.5")).performScrollTo().assertIsDisplayed()
        awaitStored { storedSets().getOrNull(1)?.values?.weightKg != null }
        assertThat(statuses())
            .isEqualTo(listOf(SetStatus.Known.COMPLETED, SetStatus.Known.PENDING, SetStatus.Known.PENDING))
    }

    /** A quick workout with a rest of 2:00 running after its first set. */
    private fun startTwoMinuteRest() {
        startFromHome()
        rule.runOnIdle { workouts.store.apply(EditValues("added-0", SetValues(reps = 8, weightKg = 60.0))) }
        awaitStored {
            workouts.restInfo.info.value
                .isNotEmpty() && isEnabled(string(R.string.workout_set_done))
        }
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        awaitTag(REST_PANEL_TAG)
        rule.onNodeWithText(string(R.string.workout_rest_extend)).performClick()
        rule.waitForIdle()
    }

    private fun shown(text: String) = rule.onNodeWithText(text, useUnmergedTree = true)

    private fun pass(seconds: Long) {
        clock.advance(Duration.ofSeconds(seconds))
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    @Test
    fun aRestIsOnTheMiniBarAndTheWorkoutScreenAfterTheProcessEnded() {
        restoration = StateRestorationTester(rule)
        startTwoMinuteRest()
        rule.runOnIdle { navController.navigate(PlanRoute) }
        awaitTag(MINI_WORKOUT_BAR_TAG)

        workouts.endProcess()
        clock.advance(Duration.ofSeconds(45))
        checkNotNull(restoration).emulateSavedInstanceStateRestore()

        awaitText("Rest 1:15")
        rule.onNodeWithTag(MINI_WORKOUT_BAR_TAG).performClick()
        awaitTag(REST_PANEL_TAG)
        shown("1:15").assertIsDisplayed()
    }

    @Test
    fun aRestThatEndedWhileTheProcessWasGoneIsNotOnTheRestoredScreen() {
        restoration = StateRestorationTester(rule)
        startTwoMinuteRest()

        workouts.endProcess()
        clock.advance(Duration.ofMinutes(5))
        checkNotNull(restoration).emulateSavedInstanceStateRestore()
        awaitWorkoutScreen()
        awaitExercise("Barbell Bench press")

        awaitStored {
            runBlocking {
                workouts.deviceState.data
                    .first()
                    .asMap()
                    .isEmpty()
            }
        }
        rule.onNodeWithTag(REST_PANEL_TAG).assertDoesNotExist()
        assertThat(isEnabled(string(R.string.workout_set_done))).isTrue()
    }

    @Test
    fun aClockMovedBackShowsNoMoreThanTheWholeRest() {
        startTwoMinuteRest()

        pass(-3_600)

        shown("2:00").assertIsDisplayed()
    }

    @Test
    fun comingBackFromTheBackgroundShowsTheTimeThatIsLeft() {
        startTwoMinuteRest()
        rule.runOnIdle { workouts.process.leaveFront() }

        clock.advance(Duration.ofSeconds(90))
        rule.runOnIdle { workouts.process.comeToFront() }
        pass(0)

        shown("0:30").assertIsDisplayed()
    }

    @Test
    fun aScreenRestoredBeforeTheStoredRestIsReadStillShowsItsPanel() {
        restoration = StateRestorationTester(rule)
        startTwoMinuteRest()

        workouts.endProcess(whileGone = { workouts.deviceState.beforeNextRead = { delay(SLOW_READ_MILLIS) } })
        checkNotNull(restoration).emulateSavedInstanceStateRestore()
        awaitWorkoutScreen()

        awaitStored { workouts.rest.state.value != null }
        awaitExercise("Barbell Bench press")
        awaitTag(REST_PANEL_TAG)
        shown("2:00").assertIsDisplayed()
    }

    // A screen small enough that the sets reach far below the panel.
    @Test
    @Config(qualifiers = "w320dp-h470dp")
    fun aScreenScrolledAwayFromARunningRestIsNotScrolledBackToIt() {
        restoration = StateRestorationTester(rule)
        startTwoMinuteRest()
        rule.onNodeWithTag(WORKOUT_CONTENT_TAG).performScrollToIndex(8)
        rule.waitForIdle()
        val before = scrolled()
        assertThat(before).isGreaterThan(0f)

        endAndReopen()

        awaitTag(WORKOUT_CONTENT_TAG)
        awaitStored { workouts.rest.state.value != null && scrolled() > 0f }
        assertThat(scrolled()).isEqualTo(before)
    }

    // What is read after a restored screen is first laid out appears above the scroll position, as this note does.
    @Test
    @Config(qualifiers = "w320dp-h470dp")
    fun aRowThatAppearsAboveTheScrollPositionDoesNotMoveIt() {
        startTwoMinuteRest()
        rule.onNodeWithTag(WORKOUT_CONTENT_TAG).performScrollToIndex(8)
        rule.waitForIdle()
        val before = scrolled()

        rule.runOnIdle {
            val entry = checkNotNull(workouts.store.workout.value).exercises.first()
            workouts.store.apply(EditNote(NoteTarget.Exercise(entry.id), "Slow down"))
        }
        rule.waitForIdle()

        assertThat(scrolled()).isEqualTo(before)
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
