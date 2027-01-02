package dk.rohden.denz.workout.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.AutoFinish
import dk.rohden.denz.domain.workout.AutoFinishReason
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.navigation.LogDetailRoute
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.string
import org.junit.Test

private const val TIMEOUT_MILLIS = 5_000L

/** Workouts that finished themselves, and ones running on another install. */
internal class WorkoutReviewFlowTest : WorkoutFlowBase() {
    private fun note(exercises: Int) =
        ApplicationProvider
            .getApplicationContext<Context>()
            .resources
            .getQuantityString(R.plurals.workout_auto_finished_review, exercises, exercises)

    private fun autoFinish() {
        rule.runOnIdle { workouts.store.apply(AutoFinish(data.clock.instant(), AutoFinishReason.Known.INACTIVITY)) }
        data.awaitWrites()
    }

    private fun stored(id: String): Workout = checkNotNull(workouts.stored(id)).toWorkout()

    private fun openHome() {
        rule.navigationItem(R.string.home_title).performClick()
        awaitText(string(R.string.workout_start_empty))
    }

    private fun openLog(id: String) {
        rule.runOnIdle { navController.navigate(LogDetailRoute(id)) }
        awaitDestination<LogDetailRoute>()
    }

    private fun autoFinishedPush(): String {
        workouts.startStrength()
        startPushFromPlan()
        val id = checkNotNull(workouts.store.workout.value).id
        autoFinish()
        openHome()
        return id
    }

    @Test
    fun homeShowsTheReviewNoteWhichOpensTheLogAndIsThenReviewed() {
        val id = autoFinishedPush()
        awaitText(note(2))

        rule.onNodeWithText(string(R.string.workout_auto_finished_review_action)).performScrollTo().performClick()

        awaitDestination<LogDetailRoute>()
        awaitStored { !stored(id).reviewPending }
        rule.waitUntil(TIMEOUT_MILLIS) { !isShown(note(2)) }
    }

    @Test
    fun dismissingTheNoteOnHomeMarksItReviewed() {
        val id = autoFinishedPush()
        awaitText(note(2))

        rule.onNodeWithText(string(R.string.workout_auto_finished_dismiss)).performScrollTo().performClick()

        awaitStored { !stored(id).reviewPending }
        rule.waitUntil(TIMEOUT_MILLIS) { !isShown(note(2)) }
    }

    @Test
    fun theLogOfAnAutoFinishedWorkoutShowsTheNoteUntilItIsDismissed() {
        val id = autoFinishedPush()
        openLog(id)
        awaitText(note(2))
        assertThat(stored(id).reviewPending).isTrue()

        rule.onNodeWithText(string(R.string.workout_auto_finished_dismiss)).performClick()

        awaitStored { !stored(id).reviewPending }
        rule.waitUntil(TIMEOUT_MILLIS) { !isShown(note(2)) }
    }

    @Test
    fun nothingSkippedMeansNoNote() {
        workouts.startStrength()
        startPushFromPlan()
        val id = checkNotNull(workouts.store.workout.value).id
        rule.runOnIdle {
            storedSets().forEach { workouts.store.apply(CompleteSet(it.id, SetValues(reps = 8, weightKg = 60.0))) }
        }
        autoFinish()

        openHome()

        assertThat(stored(id).reviewCount).isEqualTo(0)
        assertThat(isShown(string(R.string.workout_auto_finished_dismiss))).isFalse()
    }

    @Test
    fun theMiniBarGoesWhenTheWorkoutAutoFinishes() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        startQuickWithSets(2)
        rule.runOnIdle { backDispatcher.onBackPressed() }
        awaitTag(MINI_WORKOUT_BAR_TAG)

        autoFinish()

        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.onAllNodesWithTag(MINI_WORKOUT_BAR_TAG).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun continueHereOpensTheWorkoutScreenWithWhatIsLogged() {
        val id = runningElsewhere()
        showPlan()
        openLog(id)
        awaitText(string(R.string.workout_in_progress))

        rule.onNodeWithText(string(R.string.workout_continue_here)).performClick()

        awaitWorkoutScreen()
        awaitExercise("Barbell Bench press")
        assertThat(
            workouts.store.workout.value
                ?.id,
        ).isEqualTo(id)
        awaitStored { stored(id).ownerInstallId == workouts.await { workouts.installId.get() } }
    }

    @Test
    fun continueHereIsNotOfferedWhileThisDeviceHasItsOwnWorkout() {
        val id = runningElsewhere()
        showPlan()
        openHome()
        rule.onNodeWithText(string(R.string.workout_start_empty)).performClick()
        awaitWorkoutScreen()

        openLog(id)

        awaitText(string(R.string.workout_in_progress))
        rule.onNodeWithText(string(R.string.workout_in_progress)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.workout_continue_here)).assertDoesNotExist()
    }

    private fun isShown(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /** A workout with its first set logged, running on a tablet. */
    private fun runningElsewhere(): String {
        data.seed()
        data.addChestExercise("press", "Bench press")
        val now = data.clock.instant()
        val workout =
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
                exercises =
                    listOf(
                        WorkoutExercise(
                            id = "entry",
                            position = 0,
                            exerciseId = "press",
                            optionId = "press-option",
                            plannedOptionId = null,
                            blockId = null,
                            trackingType = TrackingType.Known.REPS_WEIGHT,
                            convention = WeightConvention.Known.TOTAL_INCL_BAR,
                            sets =
                                listOf(
                                    WorkoutSet(
                                        "done",
                                        0,
                                        SetKind.Known.WORKING,
                                        status = SetStatus.Known.COMPLETED,
                                        values = SetValues(reps = 8, weightKg = 60.0),
                                    ),
                                    WorkoutSet("open", 1, SetKind.Known.WORKING),
                                ),
                        ),
                    ),
            )
        check(workouts.await { workouts.writer.insert(workout, workouts.writer.nextSequence()).await() })
        return workout.id
    }
}
