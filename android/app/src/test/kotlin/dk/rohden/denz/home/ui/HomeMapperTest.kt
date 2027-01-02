package dk.rohden.denz.home.ui

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import assertk.assertions.isNull
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.testing.homeExercise
import dk.rohden.denz.testing.liveWorkout
import dk.rohden.denz.testing.snapshotExercise
import org.junit.Test

class HomeMapperTest {
    @Test
    fun theCardShowsTheNameStartStatusesAndTheCurrentExerciseAtItsWorkingSet() {
        val workout = liveWorkout()

        val card = HomeMapper.activeWorkout(workout, listOf(homeExercise("row", "Cable Row")))

        assertThat(card.name).isEqualTo("Push")
        assertThat(card.startedAt).isEqualTo(workout.startedAt)
        assertThat(card.statuses).containsExactly(ExerciseStatus.COMPLETED, ExerciseStatus.CURRENT)
        assertThat(card.exercise).isEqualTo(ActiveExercise("Cable Row", setNumber = 2, workingSets = 3))
        assertThat(card.rest).isNull()
    }

    @Test
    fun duringAWarmUpThereIsNoSetNumberAndWarmUpsAreNotCounted() {
        val entry =
            snapshotExercise("row", ExerciseStatus.CURRENT, SetKind.Known.WARMUP, SetKind.Known.WORKING)
        val workout = liveWorkout(entry, currentSetId = "row-0")

        val card = HomeMapper.activeWorkout(workout, listOf(homeExercise("row", "Cable Row")))

        assertThat(card.exercise).isEqualTo(ActiveExercise("Cable Row", setNumber = null, workingSets = 1))
    }

    @Test
    fun anExerciseThatIsGoneHasNoName() {
        val card = HomeMapper.activeWorkout(liveWorkout(), emptyList())

        assertThat(card.exercise).isEqualTo(ActiveExercise(null, setNumber = 2, workingSets = 3))
    }

    @Test
    fun withNothingPendingThereIsNoCurrentExercise() {
        val workout = liveWorkout().copy(currentExerciseId = null, currentSetId = null)

        assertThat(HomeMapper.activeWorkout(workout, emptyList()).exercise).isNull()
    }

    @Test
    fun aWorkoutWithoutExercisesIsToldApartFromOneWithNothingPending() {
        val done = liveWorkout().copy(currentExerciseId = null, currentSetId = null)

        val empty = HomeMapper.activeWorkout(done.copy(exercises = emptyList()), emptyList())

        assertThat(empty.statuses).isEmpty()
        assertThat(empty.exercise).isNull()
        val nothingPending = HomeMapper.activeWorkout(done, emptyList())
        assertThat(nothingPending.statuses).isNotEmpty()
        assertThat(nothingPending.exercise).isNull()
    }
}
