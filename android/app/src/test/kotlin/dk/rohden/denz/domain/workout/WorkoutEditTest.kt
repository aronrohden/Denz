package dk.rohden.denz.domain.workout

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import org.junit.Test
import kotlin.random.Random

class WorkoutEditTest {
    private val later = WORKOUT_START.plusSeconds(60)

    private fun twoExercises() =
        activeWorkout(
            workoutExercise("a", 0, workoutSet("a1", 0), workoutSet("a2", 1)),
            workoutExercise("b", 1, workoutSet("b1", 0)),
        )

    @Test
    fun completingTheLastPendingSetMovesThePointerAndWrapsToEarlierExercises() {
        var workout = twoExercises().copy(currentExerciseId = "b")

        workout = CompleteSet("b1", SetValues(reps = 8, weightKg = 60.0)).apply(workout, later)

        assertThat(workout.currentExerciseId).isEqualTo("a")
        assertThat(workout.set("b1")?.status).isEqualTo(SetStatus.Known.COMPLETED)
        assertThat(workout.set("b1")?.completedAt).isEqualTo(later)
        assertThat(workout.lastActivityAt).isEqualTo(later)
        assertThat(CurrentRules.currentSet(workout)?.id).isEqualTo("a1")
    }

    @Test
    fun undoKeepsTheLoggedValuesAndMakesTheSetCurrentAgain() {
        val before = twoExercises()
        val values = SetValues(reps = 8, weightKg = 60.0)
        val complete = CompleteSet("a1", values)

        val undone = complete.inverse(before).apply(complete.apply(before, later), later)

        assertThat(undone.set("a1")?.status).isEqualTo(SetStatus.Known.PENDING)
        assertThat(undone.set("a1")?.values).isEqualTo(values)
        assertThat(CurrentRules.currentSet(undone)?.id).isEqualTo("a1")
    }

    @Test
    fun skippingTheCurrentExerciseMovesOnAndTheInverseReopensItsSets() {
        val before = twoExercises()
        val skip = SkipExercise("a")

        val skipped = skip.apply(before, later)

        assertThat(skipped.exercise("a")?.sets?.map { it.status })
            .isEqualTo(listOf(SetStatus.Known.SKIPPED, SetStatus.Known.SKIPPED))
        assertThat(skipped.currentExerciseId).isEqualTo("b")
        assertThat(skip.inverse(before).apply(skipped, later).copy(lastActivityAt = before.lastActivityAt))
            .isEqualTo(before)
    }

    @Test
    fun doNowSwapsPlacesWithTheCurrentExerciseAndKeepsEverySet() {
        val before = twoExercises()

        val after = DoNow("b").apply(before, later)

        assertThat(after.exercises.map { it.id }).isEqualTo(listOf("b", "a"))
        assertThat(after.currentExerciseId).isEqualTo("b")
        assertThat(after.exercises.flatMap { it.sets }.sortedBy { it.id })
            .isEqualTo(before.exercises.flatMap { it.sets }.sortedBy { it.id })
    }

    @Test
    fun finishSkipsPendingSetsAndAutoFinishCountsTheExercisesToReview() {
        val workout = CompleteSet("b1", SetValues(reps = 8, weightKg = 60.0)).apply(twoExercises(), later)

        val finished = Finish().apply(workout, later)
        val auto = AutoFinish(later, AutoFinishReason.Known.MIDNIGHT).apply(workout, later.plusSeconds(1))

        assertThat(finished.state).isEqualTo(WorkoutState.Known.COMPLETED)
        assertThat(finished.finishedAt).isEqualTo(later)
        assertThat(finished.set("a1")?.status).isEqualTo(SetStatus.Known.SKIPPED)
        assertThat(finished.set("b1")?.status).isEqualTo(SetStatus.Known.COMPLETED)
        assertThat(auto.state).isEqualTo(WorkoutState.Known.AUTO_FINISHED)
        assertThat(auto.finishedAt).isEqualTo(later)
        assertThat(auto.reviewCount).isEqualTo(1)
        assertThat(auto.reviewPending).isEqualTo(true)
    }

    @Test
    fun anEditThatNoLongerFitsChangesNothingAndItsInverseDoesNeither() {
        val done = CompleteSet("a1", SetValues(reps = 8)).apply(twoExercises(), later)
        val again = CompleteSet("a1", SetValues(reps = 1))

        assertThat(again.apply(done, later.plusSeconds(1))).isEqualTo(done)
        assertThat(again.inverse(done)).isEqualTo(NoChange)
    }

    @Test
    fun unknownCodesAndDiscardedWorkoutsAreReadOnly() {
        val unknownState = twoExercises().copy(state = WorkoutState.fromCode("paused"))
        val unknownConvention =
            activeWorkout(
                workoutExercise("a", 0, workoutSet("a1")).copy(convention = WeightConvention.fromCode("new")),
            )
        val unknownStatus = activeWorkout(workoutExercise("a", 0, workoutSet("a1", status = SetStatus.fromCode("new"))))
        val discarded = Discard().apply(twoExercises(), later)
        val edit = EditValues("a1", SetValues(reps = 5))

        listOf(unknownState, unknownConvention, unknownStatus, discarded).forEach {
            assertThat(edit.apply(it, later)).isEqualTo(it)
        }
        assertThat(Restore.apply(discarded, later).discardedAt).isNull()
    }

    @Test
    fun anExerciseWithoutEquipmentIsNotReadOnly() {
        val workout =
            activeWorkout(
                workoutExercise(
                    "a",
                    0,
                    workoutSet("a1"),
                ).copy(convention = WeightConvention.fromCode(WorkoutExercise.NO_CODE)),
            )

        assertThat(EditValues("a1", SetValues(reps = 5)).apply(workout, later).set("a1")?.values)
            .isEqualTo(SetValues(reps = 5))
    }

    @Test
    fun limitsNamesAndValuesAreEnforced() {
        val full =
            activeWorkout(
                workoutExercise("a", 0, *Array(WorkoutRules.MAX_SETS) { workoutSet("s$it", it) }),
            )
        val crowded = activeWorkout(*Array(WorkoutRules.MAX_EXERCISES) { workoutExercise("e$it", it) })

        assertThat(AddSet("a", workoutSet("extra", 99)).apply(full, later)).isEqualTo(full)
        assertThat(AddExercise(workoutExercise("extra", 99)).apply(crowded, later)).isEqualTo(crowded)
        assertThat(Rename("x".repeat(61)).apply(twoExercises(), later).name).isEqualTo("Quick workout")
        assertThat(Rename("  ").apply(twoExercises(), later).name).isEqualTo("Quick workout")
        assertThat(Rename(" Hotel gym ").apply(twoExercises(), later).name).isEqualTo("Hotel gym")
        assertThat(EditValues("a1", SetValues(reps = 0)).apply(twoExercises(), later)).isEqualTo(twoExercises())
        assertThat(EditNote(NoteTarget.WholeWorkout, "n".repeat(1_001)).apply(twoExercises(), later).note).isNull()
        assertThat(WorkoutRules.isValidMachineNote("n".repeat(200))).isEqualTo(true)
        assertThat(WorkoutRules.isValidMachineNote("n".repeat(201))).isEqualTo(false)
    }

    @Test
    fun applyingAnEditAndThenItsInverseRestoresTheWorkout() {
        val seen = mutableSetOf<String>()
        repeat(SEEDS) { seed ->
            val random = Random(seed)
            var workout = randomWorkout(random)
            repeat(STEPS) { step ->
                val edit = randomEdit(random, workout, step)
                val after = edit.apply(workout, later)
                val restored = edit.inverse(workout).apply(after, later.plusSeconds(1))
                if (after != workout) seen += edit::class.simpleName.orEmpty()
                assertThat(restored.copy(lastActivityAt = workout.lastActivityAt), "seed $seed step $step $edit")
                    .isEqualTo(expectedAfterUndo(edit, workout))
                workout = if (after.discardedAt == null) after else Restore.apply(after, later)
            }
        }

        assertThat(seen).isEqualTo(ALL_EDITS)
    }

    /** Undo keeps the values that SET DONE logged, so they differ from the ones before it. */
    private fun expectedAfterUndo(
        edit: WorkoutEdit,
        before: Workout,
    ): Workout =
        if (edit is CompleteSet && edit.inverse(before) != NoChange) {
            before.updateSets(setOf(edit.setId)) { it.copy(values = edit.values) }
        } else {
            before
        }

    private fun randomWorkout(random: Random): Workout {
        val exercises =
            List(random.nextInt(1, 4)) { index ->
                val sets =
                    List(random.nextInt(0, 4)) { position ->
                        workoutSet(
                            "e$index-s$position",
                            position,
                            status = SetStatus.Known.entries.random(random),
                            kind = SetKind.Known.entries.random(random),
                        )
                    }.sortedWith(setDisplayOrder)
                workoutExercise("e$index", index, *sets.toTypedArray())
            }
        return activeWorkout(*exercises.toTypedArray())
    }

    private fun randomValues(random: Random) =
        SetValues(reps = random.nextInt(1, 20), weightKg = random.nextInt(0, 100).toDouble())

    private fun randomEdit(
        random: Random,
        workout: Workout,
        step: Int,
    ): WorkoutEdit {
        val entry = workout.exercises.randomOrNull(random)?.id ?: "none"
        val set =
            workout.exercises
                .flatMap { it.sets }
                .randomOrNull(random)
                ?.id ?: "none"
        val values = randomValues(random)
        val order = workout.exercises.map { it.id }.shuffled(random)
        val added = workoutExercise("new$step", workout.exercises.size + step, workoutSet("new$step-s", 0))
        val replaced =
            workout.exercise(entry)?.let {
                ReplaceExercise.replacement(
                    it,
                    "other",
                    "other-option",
                    TrackingType.Known.REPS,
                    WeightConvention.Known.SINGLE,
                    90.0,
                )
            } ?: added
        val edits =
            listOf<() -> WorkoutEdit>(
                { CompleteSet(set, values) },
                { UndoComplete(set) },
                { EditValues(set, values) },
                { SkipSet(setOf(set)) },
                { ReopenSet(setOf(set)) },
                { AddSet(entry, workoutSet("added$step", 100 + step)) },
                { RemoveSet(set) },
                { SkipExercise(entry) },
                { DoNow(entry) },
                { Jump(entry) },
                { Reorder.of(order) },
                { SwitchOption(entry, "option-$step", WeightConvention.Known.PER_HAND) },
                { ReplaceExercise(replaced) },
                { AddExercise(added) },
                { RemoveExercise(entry) },
                { ApplySuggestion(mapOf(set to values)) },
                { EditNote(NoteTarget.OfSet(set), "note $step") },
                { EditNote(NoteTarget.Exercise(entry), "note $step") },
                { SetGym("gym$step", "Gym") },
                { Rename("Name $step") },
                { Finish() },
                { AutoFinish(later, AutoFinishReason.Known.INACTIVITY) },
                { Discard() },
                { ChangeStatus(set, SetStatus.Known.entries.random(random), values) },
                { MarkReviewed(random.nextBoolean()) },
            )
        // A finished workout is taken back often, so that the walk keeps reaching the active-only edits.
        if (workout.state != WorkoutState.Known.ACTIVE && random.nextInt(3) == 0) {
            return Unfinish(
                workout.exercises
                    .flatMap { it.sets }
                    .filter { it.status == SetStatus.Known.SKIPPED }
                    .mapTo(mutableSetOf()) { it.id },
            )
        }
        return edits.random(random)()
    }

    private companion object {
        const val SEEDS = 300
        const val STEPS = 40
        val ALL_EDITS =
            setOf(
                "CompleteSet",
                "UndoComplete",
                "EditValues",
                "SkipSet",
                "ReopenSet",
                "AddSet",
                "RemoveSet",
                "SkipExercise",
                "DoNow",
                "Jump",
                "Reorder",
                "SwitchOption",
                "ReplaceExercise",
                "AddExercise",
                "RemoveExercise",
                "ApplySuggestion",
                "EditNote",
                "SetGym",
                "Rename",
                "Finish",
                "Unfinish",
                "AutoFinish",
                "Discard",
                "MarkReviewed",
                "ChangeStatus",
            )
    }
}
