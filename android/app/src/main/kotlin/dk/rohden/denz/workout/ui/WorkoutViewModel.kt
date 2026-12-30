package dk.rohden.denz.workout.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.Rename
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L

@Immutable
data class WorkoutExerciseModel(
    val id: String,
    /** Null when the exercise is gone. */
    val name: ExerciseName?,
    val sets: List<WorkoutSet>,
)

@Immutable
data class WorkoutUiState(
    val loaded: Boolean = false,
    /** The workout is not the active one any more. */
    val gone: Boolean = false,
    val name: String = "",
    val canRename: Boolean = false,
    val exercises: List<WorkoutExerciseModel> = emptyList(),
    val weightUnit: WeightUnit = WeightUnit.KG,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
)

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutViewModel
    @Inject
    constructor(
        savedState: SavedStateHandle,
        private val store: ActiveWorkoutStore,
        exercises: ExerciseRepository,
        programs: ProgramRepository,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        private val workoutId: String = checkNotNull(savedState["workoutId"])
        private val workout =
            combine(flow { emit(store.ensureLoaded()) }, store.workout) { _, active ->
                active?.takeIf { it.id == workoutId }
            }
        private val library =
            workout
                .map { current -> current?.exercises.orEmpty().mapTo(mutableSetOf()) { it.exerciseId } }
                .distinctUntilChanged()
                .flatMapLatest { exercises.observeByIds(it) }

        val uiState: StateFlow<WorkoutUiState> =
            combine(workout, library, programs.observeUnits(), ::state)
                .flowOn(dispatcher)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), WorkoutUiState())

        fun rename(name: String) = store.apply(Rename(name))

        private fun state(
            current: Workout?,
            known: List<Exercise>,
            units: UnitDefaults,
        ): WorkoutUiState {
            if (current == null) return WorkoutUiState(loaded = true, gone = true)
            val byId = known.associateBy { it.id }
            return WorkoutUiState(
                loaded = true,
                name = current.name,
                canRename = current.isQuick,
                exercises =
                    current.exercises.map { WorkoutExerciseModel(it.id, byId[it.exerciseId]?.nameOf(it), it.sets) },
                weightUnit = units.weightUnit,
                distanceUnit = units.distanceUnit,
            )
        }
    }

private fun Exercise.nameOf(entry: WorkoutExercise): ExerciseName =
    options.firstOrNull { it.id == entry.optionId }?.name ?: name
