package dk.rohden.denz.logdetail.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.program.PlanWriter
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.BodyweightLookup
import dk.rohden.denz.data.workout.BodyweightSource
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.data.workout.InstallId
import dk.rohden.denz.data.workout.WorkoutRepository
import dk.rohden.denz.data.workout.WorkoutStarter
import dk.rohden.denz.data.workout.zoneOf
import dk.rohden.denz.designsystem.DraftKey
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.RequiredValues
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.StatusRules
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.domain.workout.VolumeRules
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutRules
import dk.rohden.denz.domain.workout.WorkoutState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Duration
import java.util.Locale
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L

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
        bodyweight: BodyweightSource,
        closedWorkouts: ClosedWorkouts,
        planWriter: PlanWriter,
        ids: IdGenerator,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        private val workoutId: String = checkNotNull(savedState["workoutId"])
        private val logged = workouts.open(workoutId)
        private val workout =
            logged.workout.shareIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), replay = 1)

        /** What the screen was last built with, which typed values are read in. */
        @Volatile
        private var units = UnitDefaults(WeightUnit.KG, DistanceUnit.KM)

        val actions = LogActions(logged, savedState, viewModelScope, closedWorkouts, planWriter, ids) { units }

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
        private val shownWith =
            combine(library, programs.observeUnits(), bodyweight.observeLookup(), ::ShownWith)

        val uiState: StateFlow<LogDetailUiState> =
            combine(workout, shownWith, device, actions.state, ::state)
                .flowOn(dispatcher)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), LogDetailUiState())

        init {
            actions.restoreTyped {
                logged.workout.first()
                programs.observeUnits().first()
            }
        }

        /** The screen follows the workout over once it is this device's. */
        fun continueHere() {
            viewModelScope.launch { starter.continueHere(workoutId) }
        }

        fun dismissReview() = workouts.markReviewed(workoutId)

        private fun state(
            workout: Workout?,
            with: ShownWith,
            device: Pair<String, String?>,
            edits: LogEdits,
        ): LogDetailUiState {
            val (install, running) = device
            units = with.units
            return when {
                running == workoutId -> {
                    LogDetailUiState(loaded = true, activeId = workoutId)
                }

                workout == null -> {
                    LogDetailUiState(loaded = true, gone = true)
                }

                else -> {
                    val inProgress = workout.state == WorkoutState.Known.ACTIVE && workout.ownerInstallId != install
                    shown(workout, with, edits).copy(
                        inProgress = inProgress,
                        canContinue = inProgress && running == null,
                        skippedByAutoFinish = workout.reviewCount.takeIf { workout.reviewPending && it > 0 },
                    )
                }
            }
        }

        private fun shown(
            workout: Workout,
            with: ShownWith,
            edits: LogEdits,
        ): LogDetailUiState {
            val zone = zoneOf(workout.zoneId)
            val volume = VolumeRules.volume(workout) { with.bodyweight.asOf(it, zone) }
            return LogDetailUiState(
                loaded = true,
                name = workout.name,
                planNames = listOfNotNull(workout.programName, workout.phaseName, workout.dayLabel),
                startedAtMillis = workout.startedAt.toEpochMilli(),
                zoneId = zone.id,
                durationSeconds =
                    workout.finishedAt
                        ?.let { Duration.between(workout.startedAt, it).seconds.toDouble() }
                        ?.takeIf { it >= 0 },
                outcome = (workout.state as? WorkoutState.Known)?.takeUnless { it == WorkoutState.Known.ACTIVE },
                gymName = workout.gymName,
                volume = volume.takeIf { it != Volume() },
                note = workout.note,
                exercises = workout.exercises.map { exercise(workout, it, with, edits) },
                weightUnit = with.units.weightUnit,
                distanceUnit = with.units.distanceUnit,
                editable = !workout.readOnly,
                canSaveAsSession = SessionSaving.canSave(workout),
                savedProgramId = edits.savedProgramId,
                undo = edits.undo,
                message = edits.message,
            )
        }

        private fun exercise(
            workout: Workout,
            entry: WorkoutExercise,
            with: ShownWith,
            edits: LogEdits,
        ): LogExerciseModel {
            val known = with.exercises.firstOrNull { it.id == entry.exerciseId }
            val editable = !workout.readOnly && !entry.readOnly
            val fields = RequiredValues.fields(entry)
            var number = 0
            return LogExerciseModel(
                id = entry.id,
                name = known?.let { it.options.firstOrNull { o -> o.id == entry.optionId }?.name ?: it.name },
                assisted = entry.convention == WeightConvention.Known.ASSISTED,
                sets =
                    entry.sets.map { set ->
                        val canEdit = editable && !set.readOnly
                        val shown = if (canEdit) shownValues(entry, set, edits.drafts) else set.values
                        LogSetModel(
                            id = set.id,
                            number = if (set.kind == SetKind.Known.WARMUP) null else ++number,
                            status = StatusRules.set(set, currentSetId = null),
                            values = set.values,
                            note = set.note,
                            target =
                                set.targets.takeIf { entry.showsTargets }?.let { targets ->
                                    RequiredValues.recorded(entry, targets).takeIf { it != SetValues() }
                                },
                            editable = canEdit,
                            fields = if (canEdit) fields else emptyList(),
                            shown = shown,
                            drafts = draftsOf(set.id, fields, edits),
                            missing =
                                if (canEdit && set.status != SetStatus.Known.COMPLETED) {
                                    RequiredValues.missing(entry, shown)
                                } else {
                                    emptyList()
                                },
                        )
                    },
                planNote = entry.planNote,
                note = entry.note,
                status = StatusRules.exercise(entry, currentEntryId = null),
                editable = editable,
                canAddSet = editable && WorkoutRules.canAddSet(entry),
            )
        }

        private fun draftsOf(
            setId: String,
            fields: List<SetField>,
            edits: LogEdits,
        ) = fields
            .mapNotNull { field ->
                edits.drafts[DraftKey(setId, field)]?.let { field to it }
            }.toMap()

        private class ShownWith(
            val exercises: List<Exercise>,
            val units: UnitDefaults,
            val bodyweight: BodyweightLookup,
        )
    }
