package dk.rohden.denz.workout.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.masterdata.nameWith
import dk.rohden.denz.data.timer.RestTimerController
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.CurrentRules
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L
private const val MILLIS_PER_SECOND = 1_000L

@Immutable
data class MiniBarExercise(
    /** Null until it is read, and when the exercise is gone. */
    val name: String?,
    /** The number of the current working set; null during a warm-up. */
    val setNumber: Int?,
    val workingSets: Int,
)

@Immutable
data class MiniBarUiState(
    val workoutId: String,
    val name: String,
    val startedAtMillis: Long,
    /** Null when nothing is pending. */
    val exercise: MiniBarExercise? = null,
    /** Null while nobody rests. */
    val rest: RestTimer? = null,
)

/** The active workout as every other screen shows it. */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class MiniBarViewModel
    @Inject
    constructor(
        store: ActiveWorkoutStore,
        exercises: ExerciseRepository,
        private val rest: RestTimerController,
        private val clock: Clock,
    ) : ViewModel() {
        /** Null while there is no active workout. */
        val uiState: StateFlow<MiniBarUiState?> =
            store.workout
                .map { workout -> workout?.let(::summary) }
                .distinctUntilChanged()
                .flatMapLatest { summary ->
                    val entry = summary?.entry ?: return@flatMapLatest flowOf(summary?.state)
                    exercises.observeByIds(setOf(entry.exerciseId)).map { known ->
                        val state = summary.state
                        state.copy(exercise = state.exercise?.copy(name = nameOf(entry, known)))
                    }
                }.combine(rest.state) { state, timer ->
                    state?.copy(rest = timer?.takeIf { it.workoutId == state.workoutId })
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

        fun restMillisLeft(timer: RestTimer): Long = rest.millisLeft(timer)

        fun elapsedSeconds(startedAtMillis: Long): Long =
            ((clock.millis() - startedAtMillis) / MILLIS_PER_SECOND).coerceAtLeast(0)

        private data class Summary(
            val state: MiniBarUiState,
            val entry: WorkoutExercise?,
        )

        private fun summary(workout: Workout): Summary {
            val entry = CurrentRules.currentExercise(workout)
            val working = entry?.sets?.filter { it.kind != SetKind.Known.WARMUP }.orEmpty()
            val index = working.indexOfFirst { it.id == CurrentRules.currentSet(workout)?.id }
            val exercise = entry?.let { MiniBarExercise(null, (index + 1).takeIf { it > 0 }, working.size) }
            val state = MiniBarUiState(workout.id, workout.name, workout.startedAt.toEpochMilli(), exercise)
            // Without its sets, so that only another exercise reads the library again.
            return Summary(state, entry?.copy(sets = emptyList()))
        }

        private fun nameOf(
            entry: WorkoutExercise,
            known: List<Exercise>,
        ): String? = known.firstOrNull()?.nameWith(entry.optionId)?.full
    }
