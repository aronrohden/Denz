package dk.rohden.denz.home.ui

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import dk.rohden.denz.R
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.Finish
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.string
import dk.rohden.denz.workout.ui.WorkoutFlowBase
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.time.Duration

private const val TIMEOUT_MILLIS = 5_000L
private const val PRESS = "Barbell Bench press"
private const val FLY = "Dumbbell Chest fly"

/** The card of the live workout on Home, over real storage. */
internal class HomeActiveWorkoutTest : WorkoutFlowBase() {
    private fun seed() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        data.addChestExercise("fly", "Chest fly", equipment = "dumbbell")
        data.useWeightUnit(WeightUnit.KG)
    }

    /** A quick workout with [exercises], left on its own screen. */
    private fun startWorkout(vararg exercises: WorkoutExercise) {
        seed()
        showPlan()
        openHome()
        awaitText(string(R.string.workout_start_empty))
        rule.onNodeWithText(string(R.string.workout_start_empty)).performClick()
        awaitText(string(R.string.workout_no_exercises))
        rule.runOnIdle { exercises.forEach { workouts.store.apply(AddExercise(it)) } }
        if (exercises.isNotEmpty()) awaitExercise(PRESS)
        awaitStored { workouts.restInfo.info.value.size == exercises.size }
    }

    /** The press done and the fly current at its second set of three. */
    private fun startSecondSetOfThree() {
        startWorkout(restEntry("press", 90.0), restEntry("fly", 90.0, 90.0, 90.0, position = 1))
        log("press-1")
        log("fly-1")
        workouts.rest.skip()
    }

    private fun log(setId: String) {
        rule.runOnIdle { workouts.store.apply(CompleteSet(setId, SetValues(reps = 8, weightKg = 60.0))) }
        data.awaitWrites()
    }

    private fun openHome() = rule.navigationItem(R.string.home_title).performClick()

    private fun minimise() {
        rule.onNodeWithContentDescription(string(R.string.workout_minimise)).performClick()
        awaitTag(ACTIVE_WORKOUT_CARD_TAG)
    }

    private fun onCard(matcher: SemanticsMatcher) = matcher and hasAnyAncestor(hasTestTag(ACTIVE_WORKOUT_CARD_TAG))

    private fun card(text: String): SemanticsNodeInteraction {
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.onAllNodes(onCard(hasText(text)), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        return rule.onNode(onCard(hasText(text)), useUnmergedTree = true)
    }

    private fun resume() = rule.onNode(onCard(hasText(string(R.string.home_active_resume)) and hasClickAction()))

    private fun pass(time: Duration) {
        clock.advance(time)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    private fun assertNoCard() {
        rule.onNodeWithTag(ACTIVE_WORKOUT_CARD_TAG).assertDoesNotExist()
    }

    @Test
    fun theCardShowsTheNameTheCountingTimeTheProgressTheCurrentSetAndResume() {
        startSecondSetOfThree()
        minimise()

        pass(Duration.ofMinutes(32))

        card(string(R.string.workout_quick_name)).assertIsDisplayed()
        card("32:00").assertIsDisplayed()
        pass(Duration.ofSeconds(1))
        card("32:01").assertIsDisplayed()
        rule.onNodeWithTag("progress_segment_0_COMPLETED", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("progress_segment_1_CURRENT", useUnmergedTree = true).assertExists()
        card(string(R.string.home_active_set, FLY, 2, 3)).assertIsDisplayed()
        resume().assertIsDisplayed()
        rule.onNodeWithText(string(R.string.workout_start_empty)).assertDoesNotExist()
    }

    @Test
    fun theRunningRestCountsDownOnTheCardAndGoesWhenItEnds() {
        startWorkout(restEntry("press", 90.0, 90.0))
        awaitText(string(R.string.workout_first_time))
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        awaitStored { workouts.rest.state.value != null }
        minimise()

        pass(Duration.ofSeconds(30))

        card(string(R.string.workout_rest_slot, "1:00")).assertIsDisplayed()
        pass(Duration.ofSeconds(1))
        card(string(R.string.workout_rest_slot, "0:59")).assertIsDisplayed()

        clock.advance(Duration.ofSeconds(60))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(90))
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.onAllNodes(restOnCard(), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun withoutARunningRestTheCardShowsNoRestTime() {
        startWorkout(restEntry("press", 90.0, 90.0))
        minimise()

        card(string(R.string.home_active_set, PRESS, 1, 2)).assertIsDisplayed()
        rule.onNode(restOnCard(), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun resumeOpensTheWorkoutScreenAtTheCurrentSetAndLoggingItMovesTheCardOn() {
        startSecondSetOfThree()
        minimise()
        card(string(R.string.home_active_set, FLY, 2, 3))

        resume().performClick()

        awaitWorkoutScreen()
        awaitExercise(FLY)
        awaitText(string(R.string.workout_set_done))
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        awaitStored { storedSets().first { it.id == "fly-2" }.values.reps != null }
        minimise()
        card(string(R.string.home_active_set, FLY, 3, 3)).assertIsDisplayed()
    }

    @Test
    fun tappingTheCardOpensTheWorkoutScreen() {
        startWorkout(restEntry("press", 90.0))
        minimise()
        card(string(R.string.workout_quick_name))

        rule.onNodeWithTag(ACTIVE_WORKOUT_CARD_TAG).performClick()

        awaitWorkoutScreen()
    }

    @Test
    fun withNothingPendingTheCardSaysAllExercisesAreDoneAndStillOffersResume() {
        startWorkout(restEntry("press", 90.0))
        log("press-1")
        minimise()

        card(string(R.string.home_active_all_done)).assertIsDisplayed()
        resume().assertIsDisplayed()
    }

    @Test
    fun aWorkoutWithoutExercisesSaysSoAndStillOffersResume() {
        startWorkout()
        minimise()

        card(string(R.string.home_card_no_exercises)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.home_active_all_done)).assertDoesNotExist()
        resume().assertIsDisplayed()
    }

    @Test
    fun theCardIsGoneOnceTheWorkoutIsFinished() {
        startWorkout(restEntry("press", 90.0))
        log("press-1")
        minimise()
        card(string(R.string.home_active_all_done))

        rule.runOnIdle { workouts.store.apply(Finish(data.clock.instant())) }

        awaitText(string(R.string.workout_start_empty))
        assertNoCard()
    }

    @Test
    fun withoutALiveWorkoutThereIsNoCard() {
        seed()
        showPlan()

        openHome()

        awaitText(string(R.string.workout_start_empty))
        assertNoCard()
    }

    @Test
    fun aWorkoutRunningOnAnotherInstallOnlyHasNoCard() {
        seed()
        val now = data.clock.instant()
        val elsewhere =
            Workout(
                id = "elsewhere",
                occurrence = null,
                programId = null,
                name = "Push",
                programName = null,
                phaseName = null,
                dayLabel = null,
                startedAt = now,
                zoneId = "UTC",
                state = WorkoutState.Known.ACTIVE,
                lastActivityAt = now,
                ownerInstallId = "tablet",
                exercises = listOf(restEntry("press", 90.0)),
            )
        check(workouts.await { workouts.writer.insert(elsewhere, workouts.writer.nextSequence()).await() })
        showPlan()

        openHome()

        awaitText(string(R.string.workout_start_empty))
        assertThat(checkNotNull(workouts.stored("elsewhere")).log.state).isEqualTo("active")
        assertNoCard()
    }

    @Test
    fun theElapsedTimeIsSpokenInWholeMinutesAndIsNoLiveRegion() {
        startWorkout(restEntry("press", 90.0))
        minimise()
        pass(Duration.ofMinutes(2))
        val spoken = card("02:00").fetchSemanticsNode().config

        pass(Duration.ofSeconds(30))

        val later = card("02:30").fetchSemanticsNode().config
        assertThat(later[SemanticsProperties.ContentDescription])
            .isEqualTo(spoken[SemanticsProperties.ContentDescription])
        assertThat(later[SemanticsProperties.ContentDescription].single()).isEqualTo("2 minutes elapsed")
        assertThat(SemanticsProperties.LiveRegion in later).isFalse()
    }

    private fun restOnCard() = onCard(hasText("Rest ", substring = true))
}
