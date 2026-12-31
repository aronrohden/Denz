package dk.rohden.denz.domain.workout

import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.program.SetKind
import org.junit.Test

class PrefillRulesTest {
    private val target = SetValues(reps = 8, weightKg = 60.0)

    private fun set(
        id: String,
        position: Int,
        status: SetStatus = SetStatus.Known.PENDING,
        values: SetValues = SetValues(),
        targets: SetValues = target,
        kind: SetKind = SetKind.Known.WORKING,
    ) = workoutSet(id, position, status, kind, values).copy(targets = targets)

    private fun completed(
        id: String,
        position: Int,
        values: SetValues,
    ) = set(id, position, SetStatus.Known.COMPLETED, values)

    private fun exercise(vararg sets: WorkoutSet) = workoutExercise("press", 0, *sets)

    @Test
    fun aPendingSetShowsItsTarget() {
        assertThat(PrefillRules.prefill(exercise(set("a", 0))).getValue("a")).isEqualTo(target)
    }

    @Test
    fun aChangedWeightCarriesToEveryLaterSet() {
        val heavier = target.copy(weightKg = 62.5)

        val prefill = PrefillRules.prefill(exercise(completed("a", 0, heavier), set("b", 1), set("c", 2)))

        assertThat(prefill.getValue("b")).isEqualTo(heavier)
        assertThat(prefill.getValue("c")).isEqualTo(heavier)
    }

    @Test
    fun aCarriedWeightStaysAfterTheNextSetIsDoneUnchangedUntilChangedAgain() {
        val heavier = target.copy(weightKg = 62.5)

        val kept = PrefillRules.prefill(exercise(completed("a", 0, heavier), completed("b", 1, heavier), set("c", 2)))
        val back = PrefillRules.prefill(exercise(completed("a", 0, heavier), completed("b", 1, target), set("c", 2)))

        assertThat(kept.getValue("c")).isEqualTo(heavier)
        assertThat(back.getValue("c")).isEqualTo(target)
    }

    @Test
    fun aSetDoneAsPlannedDoesNotCarry() {
        val pyramid = set("b", 1, targets = SetValues(reps = 6, weightKg = 70.0))

        val prefill = PrefillRules.prefill(exercise(completed("a", 0, target), pyramid))

        assertThat(prefill.getValue("b")).isEqualTo(SetValues(reps = 6, weightKg = 70.0))
    }

    @Test
    fun whatWasEnteredOnTheSetComesFirstFieldByField() {
        val entered = set("b", 1, values = SetValues(reps = 10))

        val prefill = PrefillRules.prefill(exercise(completed("a", 0, target.copy(weightKg = 62.5)), entered))

        assertThat(prefill.getValue("b")).isEqualTo(SetValues(reps = 10, weightKg = 62.5))
    }

    @Test
    fun withoutATargetTheLastResultOfTheSamePositionIsShown() {
        val history = listOf(SetValues(reps = 8, weightKg = 70.0), SetValues(reps = 6, weightKg = 70.0))
        val added = exercise(*Array(3) { set("s$it", it, targets = SetValues()) })

        val prefill = PrefillRules.prefill(added, history)

        assertThat(prefill.getValue("s1")).isEqualTo(SetValues(reps = 6, weightKg = 70.0))
        // With fewer sets last time, the last one.
        assertThat(prefill.getValue("s2")).isEqualTo(SetValues(reps = 6, weightKg = 70.0))
    }

    @Test
    fun withNoSourceTheValuesAreEmpty() {
        val added = exercise(set("a", 0, targets = SetValues()))

        assertThat(PrefillRules.prefill(added).getValue("a")).isEqualTo(SetValues())
    }

    @Test
    fun aWarmUpNeverTakesWorkingValuesOrTheLastResult() {
        val warmups =
            exercise(
                set("w1", 0, SetStatus.Known.COMPLETED, SetValues(5, 40.0), SetValues(5, 40.0), SetKind.Known.WARMUP),
                set("w2", 1, targets = SetValues(), kind = SetKind.Known.WARMUP),
                completed("a", 2, SetValues(reps = 5, weightKg = 100.0)),
                set("w3", 3, targets = SetValues(5, 40.0), kind = SetKind.Known.WARMUP),
                set("b", 4),
            )

        val prefill = PrefillRules.prefill(warmups, history = listOf(SetValues(5, 90.0)))

        assertThat(prefill.getValue("w2")).isEqualTo(SetValues())
        assertThat(prefill.getValue("w3")).isEqualTo(SetValues(5, 40.0))
        assertThat(prefill.getValue("b")).isEqualTo(SetValues(5, 100.0))
    }

    @Test
    fun aFirstTimeSwapStartsEmptyAndAFirstTimePlannedExerciseKeepsItsTargets() {
        val planned = exercise(set("a", 0))
        val swapped = planned.copy(optionId = "dumbbell")

        assertThat(PrefillRules.prefill(planned, firstTime = true).getValue("a")).isEqualTo(target)
        assertThat(PrefillRules.prefill(swapped, listOf(target), firstTime = true).getValue("a"))
            .isEqualTo(SetValues())
    }

    @Test
    fun aValueOutOfRangeCountsAsAbsent() {
        val hostile = exercise(set("a", 0, targets = SetValues(reps = 100_000, weightKg = 60.0)))

        assertThat(PrefillRules.prefill(hostile).getValue("a")).isEqualTo(SetValues(weightKg = 60.0))
    }
}
