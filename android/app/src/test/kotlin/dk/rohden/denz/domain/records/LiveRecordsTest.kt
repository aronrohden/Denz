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
            .records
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

    private fun beaten(
        vararg sets: WorkoutSet,
        timeline: RecordTimeline = history,
    ) = LiveRecords
        .evaluate(mapOf(key to timeline), activeWorkout(workoutExercise("press", 0, *sets)))
        .getValue(key)
        .beaten
        .mapValues { (_, events) -> events.map { it.type } }

    private val heaviestAndEstimate = listOf(RecordType.HEAVIEST, RecordType.E1RM)

    @Test
    fun bothSetsOfTwoRecordsInOneWorkoutBeatTheRecordAtTheirTime() {
        assertThat(beaten(done("one", 82.5), done("two", 85.0).copy(position = 1)))
            .isEqualTo(mapOf("one" to heaviestAndEstimate, "two" to heaviestAndEstimate))
    }

    @Test
    fun theBeatenTypesAreInTheOrderTheyAreNamedIn() {
        val moreReps = done("one", 80.0).copy(values = SetValues(7, 80.0))

        assertThat(beaten(moreReps))
            .isEqualTo(mapOf("one" to listOf(RecordType.E1RM, RecordType.REPS_AT_WEIGHT)))
    }

    @Test
    fun tiesAndWarmUpsBeatNothing() {
        assertThat(beaten(done("tie", 80.0), done("warm", 85.0, SetKind.Known.WARMUP))).isEmpty()
    }

    @Test
    fun theFirstWorkoutBeatsNothing() {
        val never = RecordTimeline.fold(key, emptyList(), stack)

        assertThat(beaten(done("one", 16.0), done("two", 20.0).copy(position = 1), timeline = never)).isEmpty()
    }

    @Test
    fun aWorkoutStoredAsFinishedForAMomentDoesNotCountTwice() {
        val workout = activeWorkout(workoutExercise("press", 0, done("one", 85.0)))
        val stored =
            recordSet(0, 5, 85.0, convention = stack.convention)
                .copy(workoutId = workout.id, startedAt = workout.startedAt)
        val timeline =
            RecordTimeline.fold(key, listOf(recordSet(-7, 5, 80.0, convention = stack.convention), stored), stack)

        assertThat(beaten(done("one", 85.0), timeline = timeline)).isEqualTo(mapOf("one" to heaviestAndEstimate))
    }

    @Test
    fun aSetNoLongerDoneBeatsNothing() {
        assertThat(beaten(done("one", 85.0, status = SetStatus.Known.PENDING))).isEmpty()
    }
}
