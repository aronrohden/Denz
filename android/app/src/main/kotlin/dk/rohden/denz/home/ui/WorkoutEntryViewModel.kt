package dk.rohden.denz.home.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.PendingReview
import dk.rohden.denz.data.workout.WorkoutRepository
import dk.rohden.denz.data.workout.WorkoutStarter
import dk.rohden.denz.domain.workout.CurrentRules
import dk.rohden.denz.domain.workout.WorkoutExercise
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L

/** The active workout as Home offers to resume it. */
@Immutable
data class ResumableWorkout(
    val id: String,
    val name: String,
    /** Null when nothing is pending or the exercise is gone. */
    val currentExercise: String?,
)

@Immutable
data class WorkoutEntryUiState(
    val loaded: Boolean = false,
    val resume: ResumableWorkout? = null,
    /** Set from a start until its workout screen is opened. */
    val startedWorkoutId: String? = null,
    /** Auto-finished workouts whose note is to be reviewed, newest first. */
    val reviews: List<PendingReview> = emptyList(),
)

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutEntryViewModel
    @Inject
    constructor(
        private val store: ActiveWorkoutStore,
        private val starter: WorkoutStarter,
        exercises: ExerciseRepository,
        private val workouts: WorkoutRepository,
    ) : ViewModel() {
        private val startedWorkoutId = MutableStateFlow<String?>(null)
        private val resumable: Flow<ResumableWorkout?> =
            combine(flow { emit(store.ensureLoaded()) }, store.workout) { _, workout -> workout }
                .map { workout -> workout?.let { Triple(it.id, it.name, CurrentRules.currentExercise(it)) } }
                .distinctUntilChanged()
                .flatMapLatest { current ->
                    if (current == null) {
                        flowOf(null)
                    } else {
                        val (id, name, entry) = current
                        currentName(exercises, entry).map { ResumableWorkout(id, name, it) }
                    }
                }

        val uiState: StateFlow<WorkoutEntryUiState> =
            combine(resumable, startedWorkoutId, workouts.observePendingReviews()) { resume, started, reviews ->
                WorkoutEntryUiState(true, resume, started, reviews)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), WorkoutEntryUiState())

        fun startEmpty() {
            viewModelScope.launch { startedWorkoutId.value = starter.startQuick() }
        }

        fun startedWorkoutOpened() {
            startedWorkoutId.value = null
        }

        fun markReviewed(workoutId: String) = workouts.markReviewed(workoutId)

        private fun currentName(
            exercises: ExerciseRepository,
            entry: WorkoutExercise?,
        ): Flow<String?> =
            if (entry == null) {
                flowOf(null)
            } else {
                exercises.observeByIds(setOf(entry.exerciseId)).map { known ->
                    known.firstOrNull()?.let { exercise ->
                        (exercise.options.firstOrNull { it.id == entry.optionId }?.name ?: exercise.name).full
                    }
                }
            }
    }
