package dk.rohden.denz.logdetail.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.InstallId
import dk.rohden.denz.data.workout.WorkoutRepository
import dk.rohden.denz.data.workout.WorkoutStarter
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.StatusRules
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L

@Immutable
data class LogSetModel(
    val id: String,
    /** The number among the working sets; null for a warm-up. */
    val number: Int?,
    val status: SetProgress,
    val values: SetValues,
    val note: String? = null,
)

@Immutable
data class LogExerciseModel(
    val id: String,
    /** Null when the exercise is gone. */
    val name: ExerciseName?,
    val assisted: Boolean,
    val sets: List<LogSetModel>,
    val planNote: String? = null,
    val note: String? = null,
)

@Immutable
data class LogDetailUiState(
    val loaded: Boolean = false,
    /** The workout is discarded. */
    val gone: Boolean = false,
    /** It is the workout this device runs, which is shown on the workout screen instead. */
    val activeId: String? = null,
    val name: String = "",
    /** The copy of the gym's name, which outlives the gym. */
    val gymName: String? = null,
    val exercises: List<LogExerciseModel> = emptyList(),
    val weightUnit: WeightUnit = WeightUnit.KG,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val note: String? = null,
    /** It is active on another install. */
    val inProgress: Boolean = false,
    /** It can be taken over, as this device runs no workout of its own. */
    val canContinue: Boolean = false,
    /** Set while the note of an auto-finish is to be reviewed. */
    val skippedByAutoFinish: Int? = null,
) {
    val units: UnitDefaults get() = UnitDefaults(weightUnit, distanceUnit)
}

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class LogDetailViewModel
    @Inject
    constructor(
        savedState: SavedStateHandle,
        store: ActiveWorkoutStore,
        private val workouts: WorkoutRepository,
        exercises: ExerciseRepository,
        programs: ProgramRepository,
        installId: InstallId,
        private val starter: WorkoutStarter,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        private val workoutId: String = checkNotNull(savedState["workoutId"])
        private val workout = workouts.observe(workoutId)

        /** The install and the id of the workout it runs. */
        private val device =
            flow {
                store.ensureLoaded()
                val install = installId.get()
                emitAll(store.workout.map { install to it?.id }.distinctUntilChanged())
            }
        private val library =
            workout
                .map { current -> current?.exercises.orEmpty().mapTo(mutableSetOf()) { it.exerciseId } }
                .distinctUntilChanged()
                .flatMapLatest { exercises.observeByIds(it) }

        val uiState: StateFlow<LogDetailUiState> =
            combine(workout, library, programs.observeUnits(), device, ::state)
                .flowOn(dispatcher)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), LogDetailUiState())

        /** The screen follows the workout over once it is this device's. */
        fun continueHere() {
            viewModelScope.launch { starter.continueHere(workoutId) }
        }

        fun dismissReview() = workouts.markReviewed(workoutId)

        private fun state(
            workout: Workout?,
            known: List<Exercise>,
            units: UnitDefaults,
            device: Pair<String, String?>,
        ): LogDetailUiState {
            val (install, running) = device
            return when {
                running == workoutId -> {
                    LogDetailUiState(loaded = true, activeId = workoutId)
                }

                workout == null -> {
                    LogDetailUiState(loaded = true, gone = true)
                }

                else -> {
                    val inProgress = workout.state == WorkoutState.Known.ACTIVE && workout.ownerInstallId != install
                    shown(workout, known, units).copy(
                        inProgress = inProgress,
                        canContinue = inProgress && running == null,
                        skippedByAutoFinish = workout.reviewCount.takeIf { workout.reviewPending && it > 0 },
                    )
                }
            }
        }

        private fun shown(
            workout: Workout,
            known: List<Exercise>,
            units: UnitDefaults,
        ): LogDetailUiState {
            val byId = known.associateBy { it.id }
            return LogDetailUiState(
                loaded = true,
                name = workout.name,
                gymName = workout.gymName,
                note = workout.note,
                exercises =
                    workout.exercises.map { entry ->
                        val exercise = byId[entry.exerciseId]
                        var number = 0
                        LogExerciseModel(
                            id = entry.id,
                            name =
                                exercise?.let {
                                    it.options.firstOrNull { o -> o.id == entry.optionId }?.name
                                        ?: it.name
                                },
                            assisted = entry.convention == WeightConvention.Known.ASSISTED,
                            sets =
                                entry.sets.map { set ->
                                    LogSetModel(
                                        id = set.id,
                                        number = if (set.kind == SetKind.Known.WARMUP) null else ++number,
                                        status = StatusRules.set(set, currentSetId = null),
                                        values = set.values,
                                        note = set.note,
                                    )
                                },
                            planNote = entry.planNote,
                            note = entry.note,
                        )
                    },
                weightUnit = units.weightUnit,
                distanceUnit = units.distanceUnit,
            )
        }
    }
