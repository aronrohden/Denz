package dk.rohden.denz.domain.records

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.activeWorkout
import dk.rohden.denz.domain.workout.workoutExercise
import dk.rohden.denz.domain.workout.workoutSet
import org.junit.Test

class LiveRecordsTest {
    private val key = RecordKey("exercise-press", "option-press")
    private val stack = setup(convention = WeightConvention.Known.STACK)
    private val history =
        RecordTimeline.fold(
            key,
            listOf(recordSet(-7, 5, 80.0, convention = stack.convention)),
            stack,
        )

    private fun done(
        id: String,
        weightKg: Double,
        kind: SetKind = SetKind.Known.WORKING,
        status: SetStatus = SetStatus.Known.COMPLETED,
    ) = workoutSet(id, status = status, kind = kind, values = SetValues(5, weightKg))

    private fun heaviestWith(vararg sets: WorkoutSet) =
        LiveRecords
            .evaluate(mapOf(key to history), activeWorkout(workoutExercise("press", 0, *sets)))
            .getValue(key)
            .main
            ?.value

    @Test
    fun aSetDoneInThisWorkoutCounts() {
        assertThat(heaviestWith(done("one", 85.0), workoutSet("two", 1))).isEqualTo(heaviest(85.0, 5))
    }

    @Test
    fun warmUpsSkippedPendingAndOutOfRangeSetsDoNotCount() {
        val records =
            heaviestWith(
                done("warm", 120.0, SetKind.Known.WARMUP),
                done("skipped", 200.0, status = SetStatus.Known.SKIPPED),
                done("pending", 150.0, status = SetStatus.Known.PENDING),
                done("hostile", 100_000.0),
            )

        assertThat(records).isEqualTo(heaviest(80.0, 5))
    }

    @Test
    fun anExerciseWithoutATimelineHasNoRecords() {
        val workout = activeWorkout(workoutExercise("press", 0, done("one", 85.0)))

        assertThat(LiveRecords.evaluate(emptyMap(), workout)).isEmpty()
    }
}
