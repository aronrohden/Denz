package dk.rohden.denz.programs.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.R
import dk.rohden.denz.data.gym.GymSupportReader
import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.data.program.PlanShare
import dk.rohden.denz.data.program.PlanSource
import dk.rohden.denz.data.program.restart
import dk.rohden.denz.data.program.start
import dk.rohden.denz.data.recovery.CrossProgramFindings
import dk.rohden.denz.data.recovery.CrossProgramFindingsResult
import dk.rohden.denz.data.recovery.ProjectedSessionsSource
import dk.rohden.denz.data.recovery.RecoveryInputsReader
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.user.LocalUserEdits
import dk.rohden.denz.designsystem.RegionalSettings
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.program.MAX_DAYS_PER_PHASE
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.SummaryUnits
import dk.rohden.denz.domain.program.currentPhase
import dk.rohden.denz.domain.program.validateProgramName
import dk.rohden.denz.domain.recovery.RecoveryInputs
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.recovery.RecoveryReport
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.ScheduleIntents
import dk.rohden.denz.domain.schedule.SchedulePhaseAction
import dk.rohden.denz.domain.units.defaultUnitsFor
import dk.rohden.denz.portable.data.ImportTarget
import dk.rohden.denz.recovery.ui.MoveDayPosition
import dk.rohden.denz.recovery.ui.MoveDaySheetState
import dk.rohden.denz.recovery.ui.RecoveryConflictDetail
import dk.rohden.denz.recovery.ui.RecoveryPillMapper
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.recovery.ui.RecoveryPresentation
import dk.rohden.denz.recovery.ui.RefusalUiState
import dk.rohden.denz.schedule.ui.ScheduleActionHandler
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.Optional
import javax.inject.Inject

/** The route argument of the editor's graph. */
private const val PROGRAM_ID = "programId"
private const val NAME = "programName"
private const val STOP_TIMEOUT_MILLIS = 5_000L

/** What can be done on the program screen. */
@Immutable
data class ProgramCallbacks(
    val onNameChange: (String) -> Unit = {},
    val onUndo: (Long) -> Unit = {},
    val onUndoDismiss: (Long) -> Unit = {},
    val onMessageDismiss: (Long) -> Unit = {},
    /** Kept for ViewModel callers that intentionally use today's date without the screen. */
    val onStart: () -> Unit = {},
    val onStartWithDate: (LocalDate) -> Unit = {},
    val onRestartWithDate: (LocalDate) -> Unit = {},
    val onCopy: () -> Unit = {},
    /** Starts a copy of a default program. */
    val onStartCopy: () -> Unit = {},
    val onScheduleAction: (String, SchedulePhaseAction) -> Unit = { _, _ -> },
    val onScheduleUndo: (Long) -> Unit = {},
    val onScheduleUndoDismiss: (Long) -> Unit = {},
    val onDelete: () -> Unit = {},
    /** Shares the program, or the phase, session or block with this id. */
    val onShare: (String) -> Unit = {},
    val onAddFromFile: (ImportTarget) -> Unit = {},
    val phases: PhaseCallbacks = PhaseCallbacks(),
    val days: DayCallbacks = DayCallbacks(),
    val sessions: SessionCallbacks = SessionCallbacks(),
    val blocks: BlockCallbacks = BlockCallbacks(),
    val editor: BlockEditorCallbacks = BlockEditorCallbacks(),
    val recovery: RecoveryCallbacks = RecoveryCallbacks(),
)

@Immutable
data class RecoveryCallbacks(
    val onMoveDay: (RecoveryPillModel) -> Unit = {},
    val onMoveDayDismiss: () -> Unit = {},
    val onRefusalDismiss: (Long) -> Unit = {},
    val onRecoveryModeSelect: (Long, RecoveryMode) -> Unit = { _, _ -> },
)

/** One view model for the whole editor of a program, so that all its screens share one tree and one order of writes. */
@HiltViewModel
class ProgramEditorViewModel
    @Inject
    constructor(
        private val source: PlanSource,
        editing: PlanEditing,
        recoveryInputsReader: RecoveryInputsReader,
        savedState: SavedStateHandle,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
        ids: IdGenerator,
        gymSupport: GymSupportReader,
        sharing: PlanShare,
        wording: SessionWording,
        private val localUserEdits: LocalUserEdits,
        projectedSessionsSource: Optional<ProjectedSessionsSource> = Optional.empty(),
        private val clock: Clock,
        @ApplicationScope private val applicationScope: CoroutineScope,
        scheduleSource: Optional<ScheduleSource> = Optional.empty(),
        scheduleActions: Optional<ScheduleActionHandler> = Optional.empty(),
    ) : ViewModel() {
        fun todayIn(zone: ZoneId): LocalDate = LocalDate.now(clock.withZone(zone))

        private val programId: String = checkNotNull(savedState[PROGRAM_ID])
        private val recoveryEvaluator = RecoveryEvaluator(dispatcher = dispatcher)
        private val crossProgramFindings = CrossProgramFindings(source, projectedSessionsSource, clock, dispatcher)
        private val edits =
            PlanEdits(
                programId,
                editing,
                viewModelScope,
                ::written,
                ::rejected,
                refusalFor = { before, edit, promptId -> refusalGate.refusalFor(before, edit, promptId) },
                // Outlives the editor, on the main thread that typing changes the same state from.
                operationScope = applicationScope + Dispatchers.Main.immediate,
            )
        private val refusalGate by lazy {
            RecoveryRefusalGate(recoveryEvaluator, { recoveryInputsReader.observe() }, { locale.value })
        }
        private val programName = TypedName(savedState, NAME, ::nameEdit)
        private val phases =
            PhaseActions(savedState, edits, ids) {
                activeSchedule.value?.projection?.currentPhaseId
                    ?: edits.state.value.overlay.shown
                        ?.let { currentPhase(it)?.id }
            }
        private val activeSchedule =
            (
                scheduleSource.orElse(null)?.observeProjections()?.map { snapshot ->
                    snapshot.projections
                        .firstOrNull { projection -> projection.programId == programId }
                        ?.let { ProgramScheduleContext(snapshot.today.date, it) }
                } ?: flowOf(null)
            ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)
        private val programSchedule =
            combine(
                activeSchedule,
                scheduleActions.orElse(null)?.undoPrompt ?: flowOf(null),
            ) { schedule, prompt ->
                ProgramScheduleUiState(
                    currentPhaseId = schedule?.projection?.currentPhaseId,
                    actionsByPhase =
                        schedule
                            ?.projection
                            ?.phases
                            ?.associate { phase ->
                                phase.id to ScheduleIntents.phaseActions(schedule.projection, phase.id)
                            }.orEmpty(),
                    // The offer for another program's schedule is left on that program's screens.
                    undoPrompt =
                        prompt?.takeIf { scheduleActions.orElse(null)?.programOf(it.id) == programId },
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ProgramScheduleUiState())
        private val applyScheduleAction: (String, SchedulePhaseAction) -> Unit = { phaseId, action ->
            activeSchedule.value?.let { context ->
                val intent =
                    when (action) {
                        SchedulePhaseAction.END -> ScheduleIntent.EndPhase(phaseId)
                        SchedulePhaseAction.SKIP -> ScheduleIntent.SkipPhase(phaseId)
                        SchedulePhaseAction.REPEAT -> ScheduleIntent.RepeatPhase(phaseId)
                    }
                val receipt = scheduleActions.orElse(null)?.apply(context.projection, intent, context.today)
                // The newer offer replaces the one for an edit of the plan, which stays when nothing was applied.
                if (receipt != null) {
                    edits.state.value.undo
                        ?.let { edits.dismiss(it.prompt.id) }
                }
            }
        }

        private val days = DayActions(edits, ids)
        private val sessions = SessionActions(savedState, edits, ids)
        private val locale = MutableStateFlow(Locale.getDefault())
        private val regional = MutableStateFlow<RegionalSettings?>(null)
        private val units: StateFlow<SummaryUnits> =
            combine(locale, source.observeUnits()) { locale, units ->
                SummaryUnits(locale, units.weightUnit, units.distanceUnit)
            }.stateIn(viewModelScope, SharingStarted.Eagerly, initialUnits())
        private val inline = InlineEditing(savedState, edits, { units.value }, ids::newId)
        private val editor = BlockEditorActions(savedState, edits, { units.value }, ids, inline::close)
        private val closeEditing = {
            inline.close()
            editor.reset()
        }
        private val blocks = BlockActions(edits, inline, source, ids, viewModelScope, closeEditing)
        private val sessionStates = mutableMapOf<String, StateFlow<SessionUiState>>()
        private val blockStates = mutableMapOf<String, StateFlow<BlockEditorUiState>>()

        private val recoveryInputs =
            recoveryInputsReader
                .observe()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), RecoveryInputs.empty())
        private val crossProgramReport = crossProgramFindings.observe(programId, recoveryInputs)

        @OptIn(ExperimentalCoroutinesApi::class)
        private val recoveryState: StateFlow<EditorRecoveryState> =
            combine(edits.state, recoveryInputs, crossProgramReport, locale) { state, inputs, cross, locale ->
                RecoveryEmission(state, inputs, cross, locale)
            }.mapLatest { emission ->
                val program = emission.plan.overlay.shown
                val withinProgram =
                    if (program == null || emission.inputs.mode == RecoveryMode.OFF) {
                        RecoveryReport()
                    } else {
                        recoveryEvaluator.evaluate(program, emission.inputs)
                    }
                val cross =
                    emission.crossProgram
                        .takeIf { it.inputsVersion == emission.inputs.version }
                        ?.report
                        ?: RecoveryReport()
                val report = RecoveryReport(withinProgram.conflicts + cross.conflicts)
                EditorRecoveryState(
                    plan = emission.plan,
                    presentation = RecoveryPillMapper.map(program, report, emission.inputs, emission.locale),
                    report = report,
                    inputs = emission.inputs,
                )
            }.flowOn(dispatcher)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), EditorRecoveryState())

        private val moveDayActions = RecoveryMoveDayActions(viewModelScope, recoveryEvaluator)

        internal val shares = ShareRequests(programId, sharing, applicationScope)

        val uiState: StateFlow<ProgramUiState> =
            combine(
                recoveryState,
                programName.field,
                phases.name.field,
                phases.view,
                combine(combine(sessions.sheets, regional, ::Pair), programSchedule, ::Pair),
            ) { recovery, name, phaseName, view, (editorContext, schedule) ->
                val (sheets, settings) = editorContext
                programUiState(
                    recovery.plan,
                    name,
                    phaseName,
                    view,
                    EditorUiContext(sheets, recovery.presentation, schedule),
                    texts = { day, session -> wording.of(day, session, settings) },
                )
            }.combine(
                gymItems(edits.state.map { it.overlay.shown }, gymSupport).onStart { emit(emptyList()) },
            ) { state, gyms -> state.copy(gyms = gyms) }
                .combine(moveDayActions.state) { state, moveDayState -> state.copy(moveDay = moveDayState) }
                .flowOn(dispatcher)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ProgramUiState())

        val callbacks =
            ProgramCallbacks(
                onNameChange = ::changeName,
                onUndo = ::undo,
                onUndoDismiss = { edits.dismiss(it) },
                onMessageDismiss = ::dismissMessage,
                onStart = { edits.perform { editing.start(programId, LocalDate.now(clock)) } },
                onStartWithDate = { startDay -> edits.perform { editing.start(programId, startDay) } },
                onRestartWithDate = { startDay -> edits.perform { editing.restart(programId, startDay) } },
                onScheduleAction = applyScheduleAction,
                onScheduleUndo = { scheduleActions.orElse(null)?.undo(it) },
                onScheduleUndoDismiss = { scheduleActions.orElse(null)?.dismiss(it) },
                // Storing what is still typed comes first, so that it is part of what is shared.
                onShare = { item -> edits.perform(R.string.program_share_failed) { shares.share(item) } },
                phases = phases.callbacks.copy(onScheduleAction = applyScheduleAction),
                days = days.callbacks,
                sessions = sessions.callbacks,
                blocks = blocks.callbacks,
                editor = editor.callbacks,
                recovery =
                    RecoveryCallbacks(
                        onMoveDay = { model -> moveDayActions.open(model, recoveryState.value) },
                        onMoveDayDismiss = moveDayActions::dismiss,
                        onRefusalDismiss = edits::dismiss,
                        onRecoveryModeSelect = { promptId, mode ->
                            edits.updateRefusalMode(promptId, mode)
                            localUserEdits.planning.selectRecoveryMode(mode)
                        },
                    ),
            )

        init {
            val schedule = scheduleActions.orElse(null)
            viewModelScope.launch {
                edits.state.map { it.undo?.prompt?.id }.distinctUntilChanged().filterNotNull().collect {
                    // An offer for a newer edit of the plan replaces an older one for the schedule.
                    schedule?.undoPrompt?.value?.let { offer ->
                        if (schedule.programOf(offer.id) == programId) schedule.dismiss(offer.id)
                    }
                }
            }
            viewModelScope.launch {
                source.observePlan(programId).collect { (tree, revision) ->
                    val old = edits.state.value.overlay.stored
                    if (tree != null) {
                        phases.follow(old, tree)
                        sessions.follow(old, tree)
                        editor.follow(old, tree)
                        if (old != null && old.name != tree.name) {
                            programName.follow(PlanEdit.SetProgramName(tree.name))
                        }
                    }
                    edits.rebase(tree, revision)
                    if (old == null && tree != null) {
                        inline.restore()
                        editor.restore()
                    }
                }
            }
            // Names that the last process did not get to store.
            listOf(programName, phases.name, sessions.name, editor.notes).forEach { typed ->
                typed.unstoredEdit()?.let {
                    edits.typed(it, it)
                    edits.flush()
                }
            }
        }

        fun changeName(input: String) =
            edits.typed(NAME, programName.type(input.take(MAX_RETAINED_PROGRAM_NAME_LENGTH)))

        /** The state of the screen of one session. */
        fun session(sessionId: String): StateFlow<SessionUiState> =
            sessionStates.getOrPut(sessionId) {
                combine(recoveryState, inline.view, sessions.sheets, units) { recovery, view, sheets, units ->
                    sessionUiState(
                        sessionId,
                        recovery.plan,
                        view,
                        EditorUiContext(sheets, recovery.presentation),
                        units,
                    )
                }.flowOn(dispatcher)
                    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), SessionUiState())
            }

        /** The state of the editor of one block. */
        val block: (String) -> StateFlow<BlockEditorUiState> = { blockId ->
            blockStates.getOrPut(blockId) {
                combine(edits.state, editor.view, units) { state, view, units ->
                    blockEditorUiState(blockId, state, view, units)
                }.flowOn(dispatcher)
                    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), BlockEditorUiState())
            }
        }

        /** The region whose number format the screens read and write. */
        fun formatIn(shown: Locale) = locale.update { shown }

        /** The settings that the program screen writes times of day with. */
        val formatTimesIn: (RegionalSettings) -> Unit = { shown -> regional.update { shown } }

        /** Stores what is still waiting. The write is finished also when this view model is gone. */
        fun flush() = edits.flush()

        fun dismissMessage(messageId: Long) {
            edits.dismiss(messageId)
        }

        override fun onCleared() = flush()

        private fun undo(promptId: Long) {
            inline.close()
            edits.undo(promptId)
            editor.reset()
        }

        private fun initialUnits(): SummaryUnits {
            val defaults = defaultUnitsFor(locale.value.country)
            return SummaryUnits(locale.value, defaults.weightUnit, defaults.distanceUnit)
        }

        private fun written(edit: PlanEdit) {
            programName.written(edit)
            phases.name.written(edit)
            sessions.name.written(edit)
            inline.written(edit)
            editor.written(edit)
        }

        private fun rejected(edit: PlanEdit) {
            programName.rejected(edit)
            phases.name.rejected(edit)
            sessions.name.rejected(edit)
            editor.notes.rejected(edit)
        }
    }

private fun nameEdit(input: String): PlanEdit? =
    (validateProgramName(input) as? NameResult.Valid)?.let { PlanEdit.SetProgramName(it.name) }

private data class RecoveryEmission(
    val plan: PlanState,
    val inputs: RecoveryInputs,
    val crossProgram: CrossProgramFindingsResult,
    val locale: Locale,
)

private data class ProgramScheduleContext(
    val today: LocalDate,
    val projection: Projection,
)

internal data class EditorRecoveryState(
    val plan: PlanState = PlanState(),
    val presentation: RecoveryPresentation = RecoveryPresentation(),
    val report: RecoveryReport = RecoveryReport(),
    val inputs: RecoveryInputs = RecoveryInputs.empty(),
)

internal class RecoveryRefusalGate(
    private val evaluator: RecoveryEvaluator,
    private val observeInputs: () -> kotlinx.coroutines.flow.Flow<RecoveryInputs>,
    private val locale: () -> Locale,
) {
    suspend fun refusalFor(
        before: Program,
        edit: PlanEdit,
        promptId: Long,
    ): RefusalUiState? {
        val inputs = observeInputs().first()
        val conflict = evaluator.refusalConflict(before, edit, inputs, locale())
        return conflict?.let { RefusalUiState(promptId, it, inputs.mode) }
    }
}

internal class RecoveryMoveDayActions(
    private val scope: CoroutineScope,
    private val evaluator: RecoveryEvaluator,
) {
    val state = MutableStateFlow<MoveDaySheetState?>(null)
    private var calculationId = 0L
    private var calculation: Job? = null

    fun open(
        model: RecoveryPillModel,
        recovery: EditorRecoveryState,
    ) {
        recovery.moveDayCalculation(model, calculationId + 1)?.let(::open)
    }

    internal fun open(calculation: PendingMoveDayCalculation) {
        this.calculation?.cancel()
        this.calculation = null
        state.value = null
        val nextCalculationId = calculation.sheet.calculationId
        calculationId = nextCalculationId
        state.value = calculation.sheet
        this.calculation =
            scope.launch {
                val evaluations =
                    evaluator.evaluateMoveDayPositions(
                        program = calculation.program,
                        phaseId = calculation.phaseId,
                        dayId = calculation.sheet.dayId,
                        inputs = calculation.inputs,
                        conflicts = calculation.conflicts,
                    )
                state.update { pending ->
                    if (pending?.calculationId != nextCalculationId) {
                        pending
                    } else {
                        pending.copy(
                            positions =
                                pending.positions.mapIndexed { index, position ->
                                    evaluations.getOrNull(index)?.let { evaluation ->
                                        position.copy(
                                            clearsConflict = evaluation.clearsConflict,
                                            unavailable = evaluation.unavailable,
                                        )
                                    } ?: position
                                },
                        )
                    }
                }
            }
    }

    fun dismiss() {
        calculation?.cancel()
        calculation = null
        state.value = null
    }
}

internal data class PendingMoveDayCalculation(
    val sheet: MoveDaySheetState,
    val program: Program,
    val phaseId: String,
    val inputs: RecoveryInputs,
    val conflicts: List<RecoveryConflictDetail>,
)

private fun EditorRecoveryState.moveDayCalculation(
    model: RecoveryPillModel,
    calculationId: Long,
): PendingMoveDayCalculation? =
    plan.overlay.shown
        ?.takeIf { it.defaultKey == null && inputs.mode != RecoveryMode.OFF }
        ?.let { program ->
            val currentConflicts =
                model.conflicts.filter { detail ->
                    report.conflicts.any {
                        it.laterSessionId == detail.laterSessionId && it.muscleId == detail.muscleId
                    }
                }
            currentConflicts.firstOrNull { it.laterPhaseDayCount > 1 }?.let { detail ->
                program.phases
                    .firstOrNull { it.id == detail.laterPhaseId }
                    ?.takeIf { phase ->
                        phase.days.size in 2..MAX_DAYS_PER_PHASE &&
                            phase.days.any { it.id == detail.laterDayId }
                    }?.let { phase ->
                        val remaining = phase.days.filterNot { it.id == detail.laterDayId }
                        val movingDay = phase.days.first { it.id == detail.laterDayId }
                        val positions =
                            phase.days.indices.map { position ->
                                MoveDayPosition(
                                    number = position + 1,
                                    orderedDayIds =
                                        (remaining.take(position) + movingDay + remaining.drop(position)).map { it.id },
                                )
                            }
                        PendingMoveDayCalculation(
                            sheet =
                                MoveDaySheetState(
                                    calculationId = calculationId,
                                    dayId = detail.laterDayId,
                                    dayNumber = detail.laterDayNumber,
                                    positions = positions,
                                ),
                            program = program,
                            phaseId = detail.laterPhaseId,
                            inputs = inputs,
                            conflicts = currentConflicts,
                        )
                    }
            }
        }
