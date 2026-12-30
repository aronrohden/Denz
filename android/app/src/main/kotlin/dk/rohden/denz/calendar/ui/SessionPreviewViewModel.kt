package dk.rohden.denz.calendar.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.schedule.NoWorkoutLogging
import dk.rohden.denz.data.schedule.ScheduleRecoveryAdapter
import dk.rohden.denz.data.schedule.ScheduleRecoveryState
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.program.BlockSummary
import dk.rohden.denz.domain.program.DurationEstimate
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.program.SummaryUnits
import dk.rohden.denz.domain.program.exerciseName
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.ScheduleIntents
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.domain.schedule.StartAheadChoice
import dk.rohden.denz.domain.units.defaultUnitsFor
import dk.rohden.denz.recovery.ui.ExecutionRecoveryPillMapper
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.schedule.ui.ScheduleActions
import dk.rohden.denz.schedule.ui.StartActionResult
import dk.rohden.denz.schedule.ui.StartActions
import dk.rohden.denz.schedule.ui.StartAheadSheetModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject

private const val PREVIEW_STOP_TIMEOUT_MILLIS = 5_000L

private data class PreviewInput(
    val snapshot: ScheduleSnapshot? = null,
    val projection: Projection? = null,
    val target: ProjectionEntry.Session? = null,
    val session: Session? = null,
    val recovery: ScheduleRecoveryState = ScheduleRecoveryState(),
)

@Immutable
data class SessionPreviewBlock(
    val id: String,
    val name: ExerciseName?,
    val summary: BlockSummary,
)

@Immutable
data class SessionPreviewScopeRequest(
    val push: Boolean,
    val scopes: List<ScheduleScope>,
)

@Immutable
data class SessionPreviewUiState(
    val loaded: Boolean = false,
    val missing: Boolean = false,
    val occurrence: OccurrenceKey? = null,
    val programId: String? = null,
    val programName: String = "",
    /** Null when unnamed, then shown from [sessionNumber]. */
    val sessionName: String? = null,
    val sessionNumber: Int = 1,
    val phaseName: String? = null,
    val phaseNumber: Int? = null,
    val dayNumber: Int? = null,
    val dayCount: Int? = null,
    val date: LocalDate? = null,
    val timeOfDayMinutes: Int? = null,
    val status: SessionStatus? = null,
    val estimateMinutes: Int? = null,
    val blocks: List<SessionPreviewBlock> = emptyList(),
    val canStart: Boolean = false,
    val isFuture: Boolean = false,
    val canPush: Boolean = false,
    val canSkip: Boolean = false,
    val recoveryWarning: RecoveryPillModel? = null,
    val undoPrompt: UndoPrompt? = null,
    val scopeRequest: SessionPreviewScopeRequest? = null,
    val startAheadSheet: StartAheadSheetModel? = null,
    val startInProgress: Boolean = false,
)

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class SessionPreviewViewModel
    @Inject
    constructor(
        savedState: SavedStateHandle,
        schedules: ScheduleSource,
        private val programs: ProgramRepository,
        private val workoutLogging: WorkoutLoggingBridge = NoWorkoutLogging(),
        private val scheduleActions: ScheduleActions,
        private val startActions: StartActions,
        private val recoveryAdapter: ScheduleRecoveryAdapter? = null,
        private val clock: Clock,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        private val occurrence =
            OccurrenceKey(
                runId = checkNotNull(savedState["runId"]),
                slot =
                    SlotKey(
                        phaseId = checkNotNull(savedState["phaseId"]),
                        iteration = checkNotNull(savedState["iteration"]),
                        dayId = checkNotNull(savedState["dayId"]),
                    ),
                sessionId = checkNotNull(savedState["sessionId"]),
            )
        private val locale = MutableStateFlow(Locale.getDefault())
        private val scopeRequest = MutableStateFlow<SessionPreviewScopeRequest?>(null)
        private val startAheadSheet = MutableStateFlow<StartAheadSheetModel?>(null)
        private val startInProgress = MutableStateFlow(false)
        private val started = Channel<String>(Channel.BUFFERED)

        /** The workouts started here, each to be opened once. */
        val startedWorkouts = started.receiveAsFlow()
        private val activeWorkout =
            workoutLogging.activeWorkout.stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(PREVIEW_STOP_TIMEOUT_MILLIS),
                false,
            )
        private val units =
            combine(locale, programs.observeUnits()) { currentLocale, defaults ->
                SummaryUnits(currentLocale, defaults.weightUnit, defaults.distanceUnit)
            }.stateIn(viewModelScope, SharingStarted.Eagerly, initialPreviewUnits(locale.value))
        private val previewInput =
            combine(
                schedules.observeProjections(),
                programs.observeSession(occurrence.sessionId),
            ) { snapshot, session -> snapshot to session }
                .mapLatest { (snapshot, session) ->
                    val projection = snapshot.projections.firstOrNull { it.run.id == occurrence.runId }
                    val target = projection?.sessions?.firstOrNull { it.occurrence == occurrence }
                    val recovery = recoveryFor(snapshot, target, recoveryAdapter, clock)
                    PreviewInput(snapshot, projection, target, session, recovery)
                }.distinctUntilChanged()
                .flowOn(dispatcher)
                .stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(PREVIEW_STOP_TIMEOUT_MILLIS),
                    PreviewInput(),
                )
        private val stateWithoutPrompts =
            combine(previewInput, activeWorkout, units) { input, active, summaryUnits ->
                input.toUiState(summaryUnits, active, workoutLogging.canStart)
            }.flowOn(dispatcher)
        private val withUndoPrompt =
            combine(stateWithoutPrompts, scheduleActions.undoPrompt) { state, prompt ->
                state.copy(undoPrompt = prompt)
            }
        private val withStartAhead =
            combine(withUndoPrompt, startAheadSheet) { state, sheet -> state.copy(startAheadSheet = sheet) }
        private val withScopeRequest =
            combine(withStartAhead, scopeRequest) { state, request -> state.copy(scopeRequest = request) }

        val uiState: StateFlow<SessionPreviewUiState> =
            combine(withScopeRequest, startInProgress) { state, starting ->
                state.copy(startInProgress = starting)
            }.stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(PREVIEW_STOP_TIMEOUT_MILLIS),
                SessionPreviewUiState(),
            )

        fun formatIn(value: Locale) {
            locale.value = value
        }

        fun requestStart() {
            viewModelScope.launch { start(null) }
        }

        fun confirmStartAhead(choice: StartAheadChoice) {
            startAheadSheet.value = null
            viewModelScope.launch { start(choice) }
        }

        fun dismissStartAhead() {
            startAheadSheet.value = null
        }

        fun requestScheduleAction(push: Boolean) {
            val input = previewInput.value
            val snapshot = input.snapshot
            val projection = input.projection
            val target = input.target
            if (snapshot != null && projection != null && target != null) {
                val scopes =
                    if (push) {
                        ScheduleIntents.pushScopes(projection, target.occurrence, snapshot.today.date)
                    } else {
                        ScheduleIntents.skipScopes(projection, target.occurrence)
                    }
                when (scopes.size) {
                    0 -> Unit
                    1 -> applyScope(push, scopes.single())
                    else -> scopeRequest.value = SessionPreviewScopeRequest(push, scopes)
                }
            }
        }

        fun applyScope(scope: ScheduleScope) {
            val request = scopeRequest.value ?: return
            applyScope(request.push, scope)
        }

        fun dismissScopeRequest() {
            scopeRequest.value = null
        }

        fun undoScheduleAction(promptId: Long) {
            scheduleActions.undo(promptId)
        }

        fun dismissSchedulePrompt(promptId: Long) {
            scheduleActions.dismiss(promptId)
        }

        private fun applyScope(
            push: Boolean,
            scope: ScheduleScope,
        ) {
            val input = previewInput.value
            val snapshot = input.snapshot
            val projection = input.projection
            val target = input.target
            if (snapshot != null && projection != null && target != null) {
                val intent =
                    if (push) {
                        ScheduleIntent.Push(target.occurrence, scope)
                    } else {
                        ScheduleIntent.Skip(target.occurrence, scope)
                    }
                scopeRequest.value = null
                scheduleActions.apply(projection, intent, snapshot.today.date)
            }
        }

        private suspend fun start(choice: StartAheadChoice?) {
            val input = previewInput.value
            val request = input.startRequest(startInProgress.value, workoutLogging.canStart, activeWorkout.value)
            if (request != null) {
                startInProgress.value = true
                try {
                    when (
                        val result =
                            startActions.start(
                                request.projection,
                                request.target.occurrence,
                                request.snapshot.today.date,
                                choice,
                            )
                    ) {
                        is StartActionResult.NeedsChoice -> startAheadSheet.value = result.sheet
                        is StartActionResult.Started -> started.send(result.workoutId)
                        StartActionResult.Unavailable -> Unit
                    }
                } finally {
                    startInProgress.value = false
                }
            }
        }
    }

private suspend fun recoveryFor(
    snapshot: ScheduleSnapshot,
    target: ProjectionEntry.Session?,
    recoveryAdapter: ScheduleRecoveryAdapter?,
    clock: Clock,
): ScheduleRecoveryState =
    if (target == null || recoveryAdapter == null) {
        ScheduleRecoveryState()
    } else {
        recoveryAdapter.warningsForStarting(snapshot, target, clock.instant())
    }

private data class PreviewStartRequest(
    val projection: Projection,
    val target: ProjectionEntry.Session,
    val snapshot: ScheduleSnapshot,
)

private fun PreviewInput.startRequest(
    alreadyStarting: Boolean,
    canStart: Boolean,
    activeWorkout: Boolean,
): PreviewStartRequest? {
    val eligible = !alreadyStarting && canStart && !activeWorkout
    val projection = projection
    val target = target
    val snapshot = snapshot
    return if (eligible) {
        if (projection != null && target != null && snapshot != null) {
            PreviewStartRequest(projection, target, snapshot)
        } else {
            null
        }
    } else {
        null
    }
}

private fun initialPreviewUnits(locale: Locale): SummaryUnits {
    val defaults = defaultUnitsFor(locale.country)
    return SummaryUnits(locale, defaults.weightUnit, defaults.distanceUnit)
}

private fun PreviewInput.toUiState(
    summaryUnits: SummaryUnits,
    activeWorkout: Boolean,
    canStartWorkouts: Boolean,
): SessionPreviewUiState {
    if (snapshot == null) return SessionPreviewUiState()
    val projected = target
    val plan = session
    val warnings =
        if (projected == null) {
            null
        } else {
            ExecutionRecoveryPillMapper.map(
                projected,
                recovery.warningsByOccurrence[projected.occurrence].orEmpty(),
                recovery.inputs,
            )
        }
    val isStartable = projected?.status == SessionStatus.TODAY || projected?.status == SessionStatus.PLANNED
    val currentProjection = projection
    return SessionPreviewUiState(
        loaded = true,
        missing = projected == null || plan == null,
        occurrence = projected?.occurrence,
        programId = projected?.programId,
        programName = projected?.programName.orEmpty(),
        sessionName = projected?.name ?: plan?.name,
        sessionNumber = projected?.sessionNumber ?: 1,
        phaseName = projected?.position?.phaseName,
        phaseNumber = projected?.position?.phaseNumber,
        dayNumber = projected?.position?.dayNumber,
        dayCount = projected?.position?.dayCount,
        date = projected?.date,
        timeOfDayMinutes = projected?.timeOfDayMinutes,
        status = projected?.status,
        estimateMinutes = plan?.let(DurationEstimate::minutes),
        blocks =
            plan?.blocks.orEmpty().map { block ->
                SessionPreviewBlock(block.id, block.exerciseName, BlockSummary.of(block, summaryUnits))
            },
        canStart = isStartable && canStartWorkouts && !activeWorkout,
        isFuture = projected?.status == SessionStatus.PLANNED,
        canPush =
            projected != null && currentProjection?.let {
                ScheduleIntents.pushScopes(it, projected.occurrence, snapshot.today.date).isNotEmpty()
            } == true,
        canSkip =
            projected != null && currentProjection?.let {
                ScheduleIntents.skipScopes(it, projected.occurrence).isNotEmpty()
            } == true,
        recoveryWarning = warnings,
    )
}
