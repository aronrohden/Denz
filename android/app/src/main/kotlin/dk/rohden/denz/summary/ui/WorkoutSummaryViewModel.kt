package dk.rohden.denz.summary.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.masterdata.nameWith
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.records.RecordsRepository
import dk.rohden.denz.data.summary.SessionAchievement
import dk.rohden.denz.data.summary.SessionAchievementsSource
import dk.rohden.denz.data.summary.SessionGoalProgress
import dk.rohden.denz.data.summary.SessionGoalProgressSource
import dk.rohden.denz.data.summary.SummaryBodyCardSource
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.BodyweightLookup
import dk.rohden.denz.data.workout.BodyweightSource
import dk.rohden.denz.data.workout.WorkoutRepository
import dk.rohden.denz.data.workout.zoneOf
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.comparison.ComparisonChooser
import dk.rohden.denz.domain.comparison.ComparisonKind
import dk.rohden.denz.domain.records.ExerciseNewRecords
import dk.rohden.denz.domain.records.SessionRecords
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.domain.workout.VolumeRules
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.records.ui.shown
import dk.rohden.denz.records.ui.updatingPercent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L
private const val CELEBRATED = "celebrated"

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutSummaryViewModel
    @Inject
    constructor(
        private val savedState: SavedStateHandle,
        store: ActiveWorkoutStore,
        private val workouts: WorkoutRepository,
        exercises: ExerciseRepository,
        programs: ProgramRepository,
        bodyweight: BodyweightSource,
        records: RecordsRepository,
        achievements: SessionAchievementsSource,
        goals: SessionGoalProgressSource,
        bodyCard: SummaryBodyCardSource,
        device: DevicePreferencesRepository,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        private val workoutId: String = checkNotNull(savedState["workoutId"])
        private val workout =
            workouts
                .open(workoutId)
                .workout
                .shareIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), replay = 1)
        private val active =
            flow {
                store.ensureLoaded()
                emitAll(store.workout.map { it?.id == workoutId }.distinctUntilChanged())
            }
        private val library =
            workout
                .map { current -> current?.exercises.orEmpty().mapTo(mutableSetOf()) { it.exerciseId } }
                .distinctUntilChanged()
                .flatMapLatest { exercises.observeByIds(it) }

        // Read anew once the finish is stored, as records read before it lack the sets of this workout.
        private val sessionRecords =
            workout
                .map { it != null && it.state != WorkoutState.Known.ACTIVE }
                .distinctUntilChanged()
                .flatMapLatest { finished ->
                    if (finished) records.observeSessionRecords(workoutId) else flowOf(null)
                }
        private val newRecords =
            combine(
                sessionRecords,
                library,
                records.status.updatingPercent(),
                ::NewRecords,
            )
        private val hooked =
            combine(achievements.observe(workoutId), goals.observe(workoutId), bodyCard.observeDue(), ::Hooked)
        private val shownWith =
            combine(
                programs.observeUnits(),
                bodyweight.observeLookup(),
                device.observe().map { it.setDoneHaptics }.distinctUntilChanged(),
                ::ShownWith,
            )

        // Only the summary that a finish opens celebrates, and only once.
        private val celebrationDue =
            savedState
                .getStateFlow(CELEBRATED, false)
                .map { celebrated -> savedState.get<Boolean>("fromFinish") == true && !celebrated }

        val uiState: StateFlow<SummaryUiState> =
            combine(
                combine(workout, newRecords, hooked, shownWith, active, ::state),
                celebrationDue,
            ) { state, due ->
                state.copy(celebrate = due && (state.victories.isNotEmpty() || state.achievements.isNotEmpty()))
            }.flowOn(dispatcher)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), SummaryUiState())

        fun markReviewed() = workouts.markReviewed(workoutId)

        /** The celebration has started, or the log is opened before there was one. */
        fun setCelebrated() {
            savedState[CELEBRATED] = true
        }

        private fun state(
            workout: Workout?,
            records: NewRecords,
            hooked: Hooked,
            with: ShownWith,
            active: Boolean,
        ): SummaryUiState =
            when {
                active -> {
                    SummaryUiState(loaded = true, activeId = workoutId)
                }

                workout == null -> {
                    SummaryUiState(loaded = true, discarded = true)
                }

                // The finish is still being stored, or its records are still to be read.
                workout.state == WorkoutState.Known.ACTIVE || records.session == null -> {
                    SummaryUiState()
                }

                else -> {
                    shown(workout, records, records.session, hooked, with)
                }
            }

        private fun shown(
            workout: Workout,
            records: NewRecords,
            session: SessionRecords,
            hooked: Hooked,
            with: ShownWith,
        ): SummaryUiState {
            val zone = zoneOf(workout.zoneId)
            val volume = VolumeRules.volume(workout) { with.bodyweight.asOf(it, zone) }
            val distance = totalDistanceM(workout).takeIf { it > 0 }
            val byId = records.library.associateBy { it.id }
            return SummaryUiState(
                loaded = true,
                name = workout.name,
                skippedByAutoFinish = workout.reviewCount.takeIf { workout.reviewPending && it > 0 },
                victories = session.exercises.map { victory(it, byId[it.key.exerciseId]) },
                achievements = hooked.achievements,
                goals = hooked.goals,
                updatingRecords = records.updatingPercent,
                stats = sessionStats(workout),
                volume = volume.takeIf { it != Volume() },
                volumeComparison = ComparisonChooser.choose(volume.kilograms, ComparisonKind.MASS, workout.id),
                distanceM = distance,
                distanceComparison =
                    distance?.let { ComparisonChooser.choose(it, ComparisonKind.DISTANCE, workout.id) },
                units = with.units,
                bodyCardDue = hooked.bodyCardDue,
                setDoneHaptics = with.setDoneHaptics,
            )
        }

        private fun victory(
            new: ExerciseNewRecords,
            exercise: Exercise?,
        ) = SummaryVictory(
            id = "${new.key.exerciseId}/${new.key.optionId}",
            name = exercise?.nameWith(new.key.optionId)?.full,
            convention = new.convention,
            records = new.records.map { SummaryRecord(it.shown(), checkNotNull(it.previous)) },
        )

        private class NewRecords(
            val session: SessionRecords?,
            val library: List<Exercise>,
            val updatingPercent: Int?,
        )

        private class Hooked(
            val achievements: List<SessionAchievement>,
            val goals: List<SessionGoalProgress>,
            val bodyCardDue: Boolean,
        )

        private class ShownWith(
            val units: UnitDefaults,
            val bodyweight: BodyweightLookup,
            val setDoneHaptics: Boolean,
        )
    }
