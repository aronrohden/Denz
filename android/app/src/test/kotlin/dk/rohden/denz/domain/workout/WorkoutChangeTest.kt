package dk.rohden.denz.domain.workout

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import org.junit.Test

/** The changes of a running workout: equipment, exercises and sets. */
class WorkoutChangeTest {
    private val later = WORKOUT_START.plusSeconds(60)

    private var nextId = 0

    private fun press(vararg sets: WorkoutSet) = activeWorkout(workoutExercise("a", 0, *sets))

    @Test
    fun otherEquipmentDropsWhatWasEnteredAndAnUndoBringsItBack() {
        val before = press(workoutSet("a1", 0, values = SetValues(weightKg = 62.5)), workoutSet("a2", 1))
        val switch = SwitchOption("a", "dumbbells", WeightConvention.Known.PER_HAND)

        val switched = switch.apply(before, later)

        assertThat(switched.exercise("a")?.optionId).isEqualTo("dumbbells")
        assertThat(switched.exercise("a")?.showsTargets).isEqualTo(false)
        assertThat(switched.set("a1")?.values).isEqualTo(SetValues())
        assertThat(switched.set("a1")?.targets).isEqualTo(before.set("a1")?.targets)
        assertThat(switch.inverse(before).apply(switched, later).exercises).isEqualTo(before.exercises)
    }

    @Test
    fun equipmentAndExerciseStayOnceASetIsCompleted() {
        val before = press(workoutSet("a1", 0, SetStatus.Known.COMPLETED), workoutSet("a2", 1))
        val replacement =
            ReplaceExercise.replacement(
                before.exercises.single(),
                "other",
                "other-option",
                TrackingType.Known.REPS_WEIGHT,
                WeightConvention.Known.ASSISTED,
                90.0,
            )

        assertThat(SwitchOption("a", "dumbbells", WeightConvention.Known.PER_HAND).apply(before, later))
            .isEqualTo(before)
        assertThat(ReplaceExercise(replacement).apply(before, later)).isEqualTo(before)
    }

    @Test
    fun aReplacementKeepsTheNumberAndKindsOfSetsWithoutTargets() {
        val before =
            press(workoutSet("w", 0, kind = SetKind.Known.WARMUP), workoutSet("a1", 1), workoutSet("a2", 2))

        val after =
            ReplaceExercise(
                ReplaceExercise.replacement(
                    before.exercises.single(),
                    "pull-up",
                    "assisted",
                    TrackingType.Known.REPS_WEIGHT,
                    WeightConvention.Known.ASSISTED,
                    90.0,
                ),
            ).apply(before, later)

        val replaced = after.exercises.single()
        assertThat(replaced.exerciseId).isEqualTo("pull-up")
        assertThat(replaced.blockId).isEqualTo(null)
        assertThat(replaced.sets.map { it.kind })
            .containsExactly(SetKind.Known.WARMUP, SetKind.Known.WORKING, SetKind.Known.WORKING)
        assertThat(replaced.sets.map { it.targets }.toSet()).isEqualTo(setOf(SetValues()))
        assertThat(replaced.sets.map { it.cooldownSeconds }.toSet()).isEqualTo(setOf(90.0))
    }

    @Test
    fun anAddedExerciseComesLastWithThreeEmptyWorkingSets() {
        val before = activeWorkout(workoutExercise("a", 0), workoutExercise("b", 4))

        val added =
            AddExercise.added(
                before,
                "face-pull",
                "cable",
                TrackingType.Known.REPS_WEIGHT,
                WeightConvention.Known.STACK,
                90.0,
            ) { "new-${nextId++}" }
        val after = AddExercise(added).apply(before, later)

        assertThat(after.exercises.map { it.id }).containsExactly("a", "b", added.id)
        assertThat(added.position).isEqualTo(5)
        assertThat(added.sets.map { it.kind to it.status }.toSet()).isEqualTo(
            setOf(SetKind.Known.WORKING to SetStatus.Known.PENDING),
        )
        assertThat(added.sets.size).isEqualTo(3)
        assertThat(added.sets.map { it.values to it.targets }.toSet()).isEqualTo(setOf(SetValues() to SetValues()))
    }

    @Test
    fun aSetAfterACompletedOneStartsFromWhatWasLogged() {
        val logged = SetValues(reps = 8, weightKg = 62.5)
        val entry =
            workoutExercise("a", 0, workoutSet("a1", 0, SetStatus.Known.COMPLETED, values = logged))

        val added = AddSet.following(entry, "a2")

        assertThat(added.values).isEqualTo(logged)
        assertThat(added.targets).isEqualTo(SetValues())
        assertThat(added.position).isEqualTo(1)
        assertThat(added.status).isEqualTo(SetStatus.Known.PENDING)
    }

    @Test
    fun aSetAfterAPendingOneShowsTheSameAsThatOne() {
        val entry = workoutExercise("a", 0, workoutSet("a1", 0))
        val added = AddSet.following(entry, "a2")

        val prefill = PrefillRules.prefill(entry.copy(sets = entry.sets + added))

        assertThat(prefill["a2"]).isEqualTo(prefill["a1"])
    }

    @Test
    fun aSkippedSetLeavesTheExercisePartialAndReopeningMakesItCurrentAgain() {
        var workout =
            activeWorkout(
                workoutExercise("a", 0, workoutSet("a1", 0), workoutSet("a2", 1), workoutSet("a3", 2)),
                workoutExercise("b", 1, workoutSet("b1", 0)),
            )
        workout = SkipSet(setOf("a3")).apply(workout, later)
        workout = CompleteSet("a1", SetValues(reps = 8, weightKg = 60.0)).apply(workout, later)
        workout = CompleteSet("a2", SetValues(reps = 8, weightKg = 60.0)).apply(workout, later)

        assertThat(StatusRules.exercise(checkNotNull(workout.exercise("a")), workout.currentExerciseId))
            .isEqualTo(ExerciseStatus.PARTIAL)
        assertThat(workout.currentExerciseId).isEqualTo("b")

        val reopened = ReopenSet(setOf("a3")).apply(workout, later)

        assertThat(reopened.currentExerciseId).isEqualTo("a")
        assertThat(CurrentRules.currentSet(reopened)?.id).isEqualTo("a3")
    }
}
