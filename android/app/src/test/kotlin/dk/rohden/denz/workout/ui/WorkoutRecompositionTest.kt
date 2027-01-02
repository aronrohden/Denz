package dk.rohden.denz.workout.ui

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.data.workout.toEntity
import dk.rohden.denz.data.workout.toLogEntity
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.domain.workout.activeWorkout
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.string
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.time.Duration

private const val SET_ROW = "dk.rohden.denz.workout.ui.SetRow "

/** A logged set redraws the rows it changes and no others. */
@OptIn(InternalComposeTracingApi::class)
internal class WorkoutRecompositionTest : WorkoutFlowBase() {
    private var tracing = false
    private var composedRows = 0

    @After
    fun stopTracing() {
        tracing = false
    }

    private fun countRows() {
        Composer.setTracer(
            object : CompositionTracer {
                override fun traceEventStart(
                    key: Int,
                    dirty1: Int,
                    dirty2: Int,
                    info: String,
                ) {
                    if (info.startsWith(SET_ROW)) composedRows++
                }

                override fun traceEventEnd() = Unit

                override fun isTraceInProgress() = tracing
            },
        )
        tracing = true
    }

    @Test
    fun aLoggedSetComposesItsRowAndTheNextOneOnly() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        // A record that the logged set ties, so that the PB of the other rows stays as it is.
        performedBefore()
        showPlan()
        rule.navigationItem(R.string.home_title).performClick()
        awaitText(string(R.string.workout_start_empty))
        rule.onNodeWithText(string(R.string.workout_start_empty)).performScrollTo().performClick()
        awaitText(string(R.string.workout_no_exercises))
        rule.runOnIdle { workouts.store.apply(AddExercise(fourSetsWithValues())) }
        awaitExercise("Barbell Bench press")
        awaitShown("PB ", substring = true)
        rule.waitForIdle()

        countRows()
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        awaitText(string(R.string.action_undo))
        rule.waitForIdle()

        assertThat(statuses().count { it == SetStatus.Known.COMPLETED }).isEqualTo(1)
        assertThat(composedRows).isEqualTo(2)
    }

    private fun performedBefore() {
        val startedAt = clock.instant().minus(Duration.ofDays(1))
        val set = WorkoutSet("earlier-set", 0, SetKind.Known.WORKING, SetStatus.Known.COMPLETED, SetValues(8, 60.0))
        val entry = fourSetsWithValues().copy(id = "earlier-entry", sets = listOf(set))
        val workout =
            activeWorkout(entry).copy(id = "earlier", state = WorkoutState.Known.COMPLETED, startedAt = startedAt)
        runBlocking {
            data.database.workoutDao().insert(workout.toLogEntity(startedAt))
            data.database.workoutDao().insertExercises(listOf(entry.toEntity("earlier", startedAt)))
            data.database.workoutDao().insertSets(listOf(set.toEntity("earlier", entry.id, startedAt)))
        }
    }

    private fun fourSetsWithValues() =
        WorkoutExercise(
            id = "added",
            position = 0,
            exerciseId = "press",
            optionId = "press-option",
            plannedOptionId = null,
            blockId = null,
            trackingType = TrackingType.Known.REPS_WEIGHT,
            convention = WeightConvention.Known.TOTAL_INCL_BAR,
            sets =
                List(4) {
                    WorkoutSet("added-$it", it, SetKind.Known.WORKING, values = SetValues(reps = 8, weightKg = 60.0))
                },
        )
}
