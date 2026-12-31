package dk.rohden.denz.domain.workout

import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.program.SetKind
import org.junit.Test

class StatusRulesTest {
    private fun rows(vararg statuses: SetStatus.Known) =
        workoutExercise("rows", 0, *statuses.mapIndexed { i, status -> workoutSet("s$i", i, status) }.toTypedArray())

    private val pending = SetStatus.Known.PENDING
    private val completed = SetStatus.Known.COMPLETED
    private val skipped = SetStatus.Known.SKIPPED

    @Test
    fun setsArePendingCurrentCompletedOrSkipped() {
        assertThat(StatusRules.set(workoutSet("a"), "b")).isEqualTo(SetProgress.PENDING)
        assertThat(StatusRules.set(workoutSet("a"), "a")).isEqualTo(SetProgress.CURRENT)
        assertThat(StatusRules.set(workoutSet("a", status = completed), "a")).isEqualTo(SetProgress.COMPLETED)
        assertThat(StatusRules.set(workoutSet("a", status = skipped), "a")).isEqualTo(SetProgress.SKIPPED)
    }

    @Test
    fun twoCompletedAndOneSkippedIsPartial() {
        val exercise = rows(completed, completed, skipped)

        assertThat(StatusRules.exercise(exercise, "other")).isEqualTo(ExerciseStatus.PARTIAL)
    }

    @Test
    fun anExerciseLeftWithPendingSetsIsPartialAndKeepsThem() {
        val exercise = rows(completed, pending, pending)

        assertThat(StatusRules.exercise(exercise, "curls")).isEqualTo(ExerciseStatus.PARTIAL)
        assertThat(exercise.sets.count { it.status == pending }).isEqualTo(2)
    }

    @Test
    fun theOtherExerciseStatuses() {
        assertThat(StatusRules.exercise(rows(completed, pending), "rows")).isEqualTo(ExerciseStatus.CURRENT)
        assertThat(StatusRules.exercise(rows(completed, completed), "x")).isEqualTo(ExerciseStatus.COMPLETED)
        assertThat(StatusRules.exercise(rows(skipped, skipped), "x")).isEqualTo(ExerciseStatus.SKIPPED)
        assertThat(StatusRules.exercise(rows(pending, pending), "x")).isEqualTo(ExerciseStatus.PENDING)
        assertThat(StatusRules.exercise(rows(skipped, pending), "x")).isEqualTo(ExerciseStatus.PENDING)
    }

    @Test
    fun skippedWarmUpsDoNotKeepAnExerciseFromBeingCompleted() {
        val exercise =
            workoutExercise(
                "squat",
                0,
                workoutSet("w1", 0, skipped, SetKind.Known.WARMUP),
                workoutSet("w2", 1, skipped, SetKind.Known.WARMUP),
                workoutSet("a", 2, completed),
                workoutSet("b", 3, completed),
            )

        assertThat(StatusRules.exercise(exercise, "x")).isEqualTo(ExerciseStatus.COMPLETED)
    }
}
