package dk.rohden.denz.domain.workout

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import org.junit.Test

class VolumeAndSessionTest {
    private fun completed(
        id: String,
        reps: Int,
        weight: Double? = null,
        kind: SetKind = SetKind.Known.WORKING,
    ) = workoutSet(
        id,
        status = SetStatus.Known.COMPLETED,
        kind = kind,
        values = SetValues(reps = reps, weightKg = weight),
    )

    private fun volume(
        convention: WeightConvention,
        bodyweight: Double?,
        vararg sets: WorkoutSet,
    ) = VolumeRules.volume(
        activeWorkout(workoutExercise("a", 0, *sets).copy(convention = convention)),
    ) { bodyweight }

    @Test
    fun eachConventionLoadsTheEnteredWeightItsOwnWay() {
        val set = completed("s", 10, 20.0)
        val expected =
            mapOf(
                WeightConvention.Known.TOTAL_INCL_BAR to 200.0,
                WeightConvention.Known.SINGLE to 200.0,
                WeightConvention.Known.STACK to 200.0,
                WeightConvention.Known.PER_HAND to 400.0,
                WeightConvention.Known.BODYWEIGHT to 800.0,
                WeightConvention.Known.WEIGHTED to 1_000.0,
                WeightConvention.Known.ASSISTED to 600.0,
            )

        expected.forEach { (convention, kilograms) ->
            assertThat(volume(convention, 80.0, set), convention.code).isEqualTo(Volume(kilograms))
        }
    }

    @Test
    fun withoutABodyweightItsSetsCountAsRepsAndAssistanceNeverGoesBelowZero() {
        val set = completed("s", 10, 20.0)

        listOf(WeightConvention.Known.WEIGHTED, WeightConvention.Known.ASSISTED).forEach {
            assertThat(volume(it, null, set)).isEqualTo(Volume(bodyweightReps = 10))
        }
        assertThat(volume(WeightConvention.Known.ASSISTED, 15.0, set)).isEqualTo(Volume())
    }

    @Test
    fun warmupsCountWhileSkippedSetsInvalidValuesAndOtherTrackingTypesDoNot() {
        val warmup = completed("w", 5, 20.0, SetKind.Known.WARMUP)
        val skipped = workoutSet("s", status = SetStatus.Known.SKIPPED, values = SetValues(reps = 8, weightKg = 60.0))
        val invalid = completed("i", 5_000, 60.0)
        val timed =
            workoutExercise("b", 1, completed("t", 8, 60.0)).copy(trackingType = TrackingType.Known.WEIGHT_DISTANCE)
        val workout = activeWorkout(workoutExercise("a", 0, warmup, skipped, invalid), timed)

        assertThat(VolumeRules.volume(workout) { null }).isEqualTo(Volume(kilograms = 100.0))
    }

    @Test
    fun aSessionHoldsTheCompletedSetsOfTheExercisesThatHaveOne() {
        val warmup = completed("w", 5, 20.0, SetKind.Known.WARMUP)
        val skipped = workoutSet("s", 2, status = SetStatus.Known.SKIPPED)
        val workout =
            activeWorkout(
                workoutExercise("a", 0, warmup, completed("c", 12, 20.0), skipped),
                workoutExercise("plank", 1, workoutSet("p", status = SetStatus.Known.SKIPPED)),
                workoutExercise("b", 2, completed("d", 15)).copy(convention = WeightConvention.Known.BODYWEIGHT),
            ).copy(name = "Hotel gym")
        var id = 0

        val program = checkNotNull(SessionFromWorkout.program(workout) { "new${id++}" })

        val blocks =
            program.phases
                .single()
                .days
                .single()
                .sessions
                .single()
                .blocks
        assertThat(program.name).isEqualTo("Hotel gym")
        assertThat(blocks.map { it.exerciseId }).containsExactly("exercise-a", "exercise-b")
        assertThat(blocks[0].sets.map { Triple(it.kind, it.reps, it.weightKg) })
            .containsExactly(Triple(SetKind.Known.WARMUP, 5, 20.0), Triple(SetKind.Known.WORKING, 12, 20.0))
        assertThat(blocks[1].sets.map { it.reps to it.weightKg }).containsExactly(15 to null)
        assertThat(blocks.flatMap { it.sets }.map { it.cooldownSeconds }).containsExactly(null, null, null)
    }

    @Test
    fun aWorkoutWithNothingCompletedMakesNoSession() {
        val workout = activeWorkout(workoutExercise("a", 0, workoutSet("p", status = SetStatus.Known.SKIPPED)))

        assertThat(SessionFromWorkout.program(workout) { "id" }).isNull()
    }

    @Test
    fun aSyncedWorkoutOverTheLimitsMakesASessionWithinThemAndAReviewCountWithinTheirs() {
        val exercises =
            List(41) { entry ->
                val sets = List(if (entry == 0) 51 else 1) { completed("$entry-$it", 8, 60.0).copy(position = it) }
                workoutExercise("$entry", entry, *sets.toTypedArray())
            }
        val pending = List(41) { workoutExercise("$it", it, workoutSet("p$it")) }
        var id = 0

        val program = checkNotNull(SessionFromWorkout.program(activeWorkout(*exercises.toTypedArray())) { "${id++}" })
        val finished = AutoFinish(WORKOUT_START, AutoFinishReason.Known.INACTIVITY)

        val blocks =
            program.phases
                .single()
                .days
                .single()
                .sessions
                .single()
                .blocks
        assertThat(blocks.size).isEqualTo(40)
        assertThat(blocks.first().sets.size).isEqualTo(50)
        assertThat(finished.apply(activeWorkout(*pending.toTypedArray()), WORKOUT_START).reviewCount).isEqualTo(40)
    }

    @Test
    fun aSetAddedToAFinishedWorkoutIsDoneOnlyWithEveryValue() {
        val finished = activeWorkout().copy(state = WorkoutState.Known.COMPLETED, finishedAt = WORKOUT_START)
        val full = workoutExercise("a", 0, completed("c", 8, 60.0))
        val empty = workoutExercise("b", 1, workoutSet("p", status = SetStatus.Known.SKIPPED))

        assertThat(AddSet.logged(finished, full, "new").status).isEqualTo(SetStatus.Known.COMPLETED)
        assertThat(AddSet.logged(finished, full, "new").completedAt).isEqualTo(WORKOUT_START)
        assertThat(AddSet.logged(finished, empty, "new").status).isEqualTo(SetStatus.Known.SKIPPED)
        assertThat(AddSet.logged(activeWorkout(), full, "new").status).isEqualTo(SetStatus.Known.PENDING)
    }
}
