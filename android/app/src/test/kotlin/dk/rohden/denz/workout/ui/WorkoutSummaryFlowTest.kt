package dk.rohden.denz.workout.ui

import android.view.HapticFeedbackConstants
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.toRoute
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.workout.toLogEntity
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.AutoFinish
import dk.rohden.denz.domain.workout.AutoFinishReason
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.activeWorkout
import dk.rohden.denz.navigation.LogDetailRoute
import dk.rohden.denz.navigation.WorkoutRoute
import dk.rohden.denz.navigation.WorkoutSummaryRoute
import dk.rohden.denz.navigation.countInBackStack
import dk.rohden.denz.testing.storeFinishedWorkout
import dk.rohden.denz.testing.string
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.time.Duration

private const val TIMEOUT_MILLIS = 5_000L

/** From finishing a workout through its summary and back, over the app and real storage. */
internal class WorkoutSummaryFlowTest : WorkoutFlowBase() {
    private fun startPush(): String {
        workouts.startStrength()
        startPushFromPlan()
        return checkNotNull(workouts.store.workout.value).id
    }

    private fun completeEverySet() {
        repeat(3) { done ->
            awaitShown(string(R.string.workout_set_done)).performClick()
            rule.waitUntil(TIMEOUT_MILLIS) { statuses().count { it == SetStatus.Known.COMPLETED } == done + 1 }
        }
        awaitText(string(R.string.workout_finish_workout))
        rule.onNodeWithText(string(R.string.workout_finish_workout)).performClick()
        awaitSummary()
    }

    private fun finish() {
        rule.onNodeWithContentDescription(string(R.string.workout_finish)).performClick()
        awaitSummary()
    }

    private fun awaitSummary() {
        awaitDestination<WorkoutSummaryRoute>()
        awaitText(string(R.string.summary_sets))
    }

    private fun done() {
        rule.onNodeWithText(string(R.string.action_done)).performClick()
        awaitText(string(R.string.calendar_status_done))
    }

    private fun stored(id: String) = checkNotNull(workouts.stored(id)).toWorkout()

    @Test
    fun finishingWithEverythingDoneCompletesItAndOpensItsSummary() {
        val id = startPush()

        completeEverySet()

        awaitText("Push")
        awaitStored { workouts.stored(id)?.log?.state == "completed" }
        assertThat(rule.runOnIdle { navController.countInBackStack<WorkoutRoute>() }).isEqualTo(0)
        awaitText("Push finished")
    }

    @Test
    fun undoOnTheSummaryReopensTheWorkoutWithItsSetsAsTheyWere() {
        val id = startPush()
        awaitShown(string(R.string.workout_set_done)).performClick()
        awaitStored { statuses().first() == SetStatus.Known.COMPLETED }
        val before = storedSets()
        finish()

        rule.onNodeWithText(string(R.string.action_undo)).performClick()

        awaitWorkoutScreen()
        awaitStored { workouts.stored(id)?.log?.state == "active" }
        assertThat(storedSets()).isEqualTo(before)
        assertThat(rule.runOnIdle { navController.countInBackStack<WorkoutSummaryRoute>() }).isEqualTo(0)
    }

    @Test
    fun finishingAgainAfterUndoOpensOneSummaryAndDoneReturnsToTheCalendar() {
        startPush()
        finish()
        rule.onNodeWithText(string(R.string.action_undo)).performClick()
        awaitWorkoutScreen()
        awaitExercise("Barbell Bench press")

        finish()

        assertThat(rule.runOnIdle { navController.countInBackStack<WorkoutSummaryRoute>() }).isEqualTo(1)
        done()
        assertThat(rule.runOnIdle { navController.countInBackStack<WorkoutSummaryRoute>() }).isEqualTo(0)
    }

    @Test
    fun editLogOpensTheLogAndUndoThereAlsoClosesTheSummaryBelow() {
        startPush()
        finish()

        openLogFromSummary()
        awaitText("Set 1")
        rule.onNodeWithText(string(R.string.action_undo)).performClick()

        awaitWorkoutScreen()
        assertThat(rule.runOnIdle { navController.countInBackStack<WorkoutSummaryRoute>() }).isEqualTo(0)
        assertThat(rule.runOnIdle { navController.countInBackStack<LogDetailRoute>() }).isEqualTo(0)
    }

    @Test
    fun systemBackClosesTheSummaryAndReturnsToTheCalendar() {
        startPush()
        finish()

        rule.runOnIdle { backDispatcher.onBackPressed() }

        awaitText(string(R.string.calendar_status_done))
        assertThat(rule.runOnIdle { navController.countInBackStack<WorkoutSummaryRoute>() }).isEqualTo(0)
    }

    @Test
    fun anAutoFinishOpensNoSummary() {
        val id = startPush()

        rule.runOnIdle { workouts.store.apply(AutoFinish(data.clock.instant(), AutoFinishReason.Known.INACTIVITY)) }

        awaitStored { workouts.stored(id)?.log?.state == "auto_finished" }
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.waitForIdle()
            navController.currentDestination?.route?.contains("WorkoutRoute") == false
        }
        assertThat(rule.runOnIdle { navController.countInBackStack<WorkoutSummaryRoute>() }).isEqualTo(0)
    }

    private fun summaryOfAnAutoFinishedPush(): String {
        val id = startPush()
        rule.runOnIdle { workouts.store.apply(AutoFinish(data.clock.instant(), AutoFinishReason.Known.INACTIVITY)) }
        data.awaitWrites()
        rule.waitForIdle()
        rule.runOnIdle { navController.navigate(WorkoutSummaryRoute(id, fromFinish = false)) }
        awaitSummary()
        return id
    }

    private fun isShown(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun pressDone(values: SetValues) =
        WorkoutExercise(
            id = "earlier-press",
            position = 0,
            exerciseId = "press",
            optionId = "press-option",
            plannedOptionId = null,
            blockId = null,
            trackingType = TrackingType.Known.REPS_WEIGHT,
            convention = WeightConvention.Known.TOTAL_INCL_BAR,
            sets = listOf(WorkoutSet("earlier-set", 0, SetKind.Known.WORKING, SetStatus.Known.COMPLETED, values)),
        )

    private val note get() = "Auto-finished: 2 exercises marked skipped – review"

    @Test
    fun reviewOnTheSummaryOpensTheLogAndIsThenReviewed() {
        val id = summaryOfAnAutoFinishedPush()

        awaitText(note)
        rule.onNodeWithText("Review").performClick()

        awaitDestination<LogDetailRoute>()
        awaitStored { !stored(id).reviewPending }
    }

    @Test
    fun editLogLeavesTheReviewPending() {
        val id = summaryOfAnAutoFinishedPush()
        awaitText(note)

        openLogFromSummary()
        data.awaitWrites()

        assertThat(stored(id).reviewPending).isTrue()
    }

    @Test
    fun dismissingTheNoteMarksItReviewedAndKeepsTheSummary() {
        val id = summaryOfAnAutoFinishedPush()
        awaitText(note)

        rule.onNodeWithText(string(R.string.workout_auto_finished_dismiss)).performClick()

        awaitStored { !stored(id).reviewPending }
        rule.waitUntil(TIMEOUT_MILLIS) { !isShown(note) }
        assertThat(rule.runOnIdle { navController.countInBackStack<WorkoutSummaryRoute>() }).isEqualTo(1)
        assertThat(isShown(string(R.string.workout_auto_finished_dismiss))).isFalse()
    }

    @Test
    fun aFinishCelebratesTheNewPbOnceAndNotAgainBackFromTheLog() {
        startPushAfterALighterPress()
        awaitShown("New PB", substring = true)
        markHaptic()

        finish()

        rule.waitUntil(TIMEOUT_MILLIS) { haptic() == HapticFeedbackConstants.CONFIRM }
        openLogFromSummary()
        markHaptic()
        rule.runOnIdle { backDispatcher.onBackPressed() }
        awaitSummary()
        awaitText("1 new PB")
        rule.waitForIdle()
        assertThat(haptic()).isEqualTo(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun startPushAfterALighterPress() {
        workouts.startStrength()
        data.storeFinishedWorkout(
            "earlier",
            data.clock.instant().minus(Duration.ofDays(7)),
            pressDone(SetValues(reps = 8, weightKg = 20.0)),
        )
        startPushFromPlan()
        awaitShown(string(R.string.workout_set_done)).performClick()
        awaitStored { statuses().first() == SetStatus.Known.COMPLETED }
    }

    private fun openSummaryFromLog() {
        rule.onNodeWithContentDescription(string(R.string.log_summary)).performClick()
        awaitSummary()
    }

    private fun shownSummary() = rule.runOnIdle { checkNotNull(navController.currentBackStackEntry) }

    private inline fun <reified T : Any> count() = rule.runOnIdle { navController.countInBackStack<T>() }

    @Test
    fun aPastSummaryOpensFromTheLogWithoutACelebrationAndItsLogIsNotStacked() {
        startPushAfterALighterPress()
        finish()
        done()
        rule.onNodeWithText(string(R.string.calendar_session_heading, "Strength", "Push")).performClick()
        awaitDestination<LogDetailRoute>()
        awaitText("Set 1")
        markHaptic()

        openSummaryFromLog()

        awaitText("1 new PB")
        rule.waitForIdle()
        assertThat(haptic()).isEqualTo(HapticFeedbackConstants.LONG_PRESS)
        assertThat(shownSummary().toRoute<WorkoutSummaryRoute>().fromFinish).isFalse()

        rule.onNodeWithText(string(R.string.summary_edit_log)).performClick()

        awaitDestination<LogDetailRoute>()
        assertThat(count<LogDetailRoute>()).isEqualTo(1)
        assertThat(count<WorkoutSummaryRoute>()).isEqualTo(0)
    }

    @Test
    fun summaryInTheLogOpenedFromASummaryReturnsToItAndDoneShowsTheCalendar() {
        startPushAfterALighterPress()
        finish()
        val summary = shownSummary().id
        openLogFromSummary()
        awaitText("Set 1")
        markHaptic()

        openSummaryFromLog()

        assertThat(shownSummary().id).isEqualTo(summary)
        assertThat(count<WorkoutSummaryRoute>()).isEqualTo(1)
        assertThat(count<LogDetailRoute>()).isEqualTo(0)
        awaitText("1 new PB")
        rule.waitForIdle()
        assertThat(haptic()).isEqualTo(HapticFeedbackConstants.LONG_PRESS)
        done()
    }

    @Test
    fun theLogOfAWorkoutInProgressOnAnotherDeviceHasNoSummaryAction() {
        val workout = activeWorkout(pressDone(SetValues(reps = 8, weightKg = 20.0))).copy(ownerInstallId = "tablet")
        runBlocking {
            data.database.workoutDao().insert(workout.toLogEntity(workout.startedAt))
        }

        showPlan()

        rule.runOnIdle { navController.navigate(LogDetailRoute(workout.id)) }

        awaitDestination<LogDetailRoute>()
        awaitShown(string(R.string.workout_continue_here))
        rule.onNodeWithContentDescription(string(R.string.log_summary)).assertDoesNotExist()
    }

    private fun haptic() = shadowOf(view).lastHapticFeedbackPerformed()

    /** Another haptic than the celebration's, to tell whether that one comes after it. */
    private fun markHaptic() {
        rule.runOnIdle { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
    }

    // Nothing of the fixture reaches a network or an account.
    @Test
    fun offlineAndSignedOutTheSummaryShowsVictoriesStatsAndVolume() {
        workouts.startStrength()
        data.storeFinishedWorkout(
            "earlier",
            data.clock.instant().minus(Duration.ofDays(7)),
            pressDone(SetValues(reps = 8, weightKg = 20.0)),
        )
        startPushFromPlan()

        completeEverySet()

        awaitText("1 new PB")
        awaitText("Exercises")
        awaitText("2/2")
        awaitText("3/3")
        awaitShown("Volume", substring = true)
    }
}
