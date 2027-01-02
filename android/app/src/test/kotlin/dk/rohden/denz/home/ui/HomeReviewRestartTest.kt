package dk.rohden.denz.home.ui

import androidx.lifecycle.SavedStateHandle
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.testing.FakeHomeSchedule
import dk.rohden.denz.testing.FakeHomeStores
import dk.rohden.denz.workout.ui.WorkoutFlowBase
import org.junit.Test
import java.time.Duration

internal class HomeReviewRestartTest : WorkoutFlowBase() {
    @Test
    fun aDismissedNoteStaysAwayAfterARestart() {
        data.seed()
        autoFinished("older", "Push", Duration.ofDays(2))
        autoFinished("newer", "Pull", Duration.ofDays(1))
        val viewModel = viewModel()
        awaitStored { viewModel.notes() == listOf("Pull", "Push") }

        viewModel.reviews.markReviewed("newer")
        awaitStored { !stored("newer").reviewPending }
        workouts.endProcess()

        val restarted = viewModel()
        awaitStored { restarted.notes().isNotEmpty() }
        assertThat(restarted.notes()).containsExactly("Push")
        assertThat(stored("newer").reviewPending).isFalse()
        assertThat(stored("older").reviewPending).isTrue()
    }

    private fun HomeViewModel.notes() =
        (uiState.value.current as? CurrentState.Loaded)?.reviewNotes.orEmpty().map {
            it.name
        }

    private fun stored(id: String) = checkNotNull(workouts.stored(id)).toWorkout()

    private fun viewModel() =
        HomeViewModel(
            FakeHomeStores(welcomeHandled = true),
            data.scope,
            homeWorkouts(),
            FakeHomeSchedule(),
            SavedStateHandle(),
            observationScope = data.scope,
        )

    private fun autoFinished(
        id: String,
        name: String,
        ago: Duration,
    ) {
        val startedAt = data.clock.instant() - ago
        val workout =
            Workout(
                id = id,
                occurrence = null,
                programId = null,
                name = name,
                programName = null,
                phaseName = null,
                dayLabel = null,
                startedAt = startedAt,
                zoneId = "UTC",
                state = WorkoutState.Known.AUTO_FINISHED,
                finishedAt = startedAt,
                reviewPending = true,
                reviewCount = 2,
                lastActivityAt = startedAt,
                ownerInstallId = "phone",
                exercises = emptyList(),
            )
        check(workouts.await { workouts.writer.insert(workout, workouts.writer.nextSequence()).await() })
    }
}
