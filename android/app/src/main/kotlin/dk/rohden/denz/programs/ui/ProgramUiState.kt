package dk.rohden.denz.programs.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.cutForDisplay
import dk.rohden.denz.domain.portable.Limits
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.DurationEstimate
import dk.rohden.denz.domain.program.GAP_DAYS
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.PLAN_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.PROGRAM_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.REPEAT_COUNT
import dk.rohden.denz.domain.program.TIME_OF_DAY_MINUTES
import dk.rohden.denz.domain.program.canAddDay
import dk.rohden.denz.domain.program.canAddPhase
import dk.rohden.denz.domain.program.canAddSession
import dk.rohden.denz.domain.program.canRemoveDay
import dk.rohden.denz.domain.program.canRemovePhase
import dk.rohden.denz.domain.program.canRemoveSession
import dk.rohden.denz.domain.program.currentPhase
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.domain.program.validatePlanName
import dk.rohden.denz.domain.program.validateProgramName
import dk.rohden.denz.domain.schedule.PhaseActionAvailability
import dk.rohden.denz.recovery.ui.MoveDaySheetState
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.recovery.ui.RecoveryWarningRow
import dk.rohden.denz.recovery.ui.RefusalUiState

/** A row of the program screen. */
@Immutable
sealed interface ProgramItem {
    val key: String

    /** The folded or open section of one phase, in a program that has several. */
    data class PhaseHeader(
        override val key: String,
        val number: Int,
        /** Null shows the number. */
        val name: String?,
        val length: PhaseLength,
        /** The days of the phase with its repeats, or of one run when it has no end. */
        val days: Int,
        val trainingDays: Int,
        val gapDays: Int,
        val open: Boolean,
        val canMoveUp: Boolean,
        val canMoveDown: Boolean,
        val canDuplicate: Boolean,
        val canDelete: Boolean,
        val canEnd: Boolean = false,
        val canSkip: Boolean = false,
        val canRepeat: Boolean = false,
    ) : ProgramItem

    data class Day(
        override val key: String,
        val phaseId: String,
        val number: Int,
        val rest: Boolean,
        val sessions: List<SessionItem>,
        val canMoveUp: Boolean,
        val canMoveDown: Boolean,
        val canDuplicate: Boolean,
        val canDelete: Boolean,
        val canAddSession: Boolean,
    ) : ProgramItem

    /** The row that adds a day to the end of a phase. */
    data class AddDay(
        val phaseId: String,
        /** Null in a program with one phase, which has no phase layer. */
        val phaseNumber: Int?,
        val phaseName: String?,
    ) : ProgramItem {
        override val key = "addDay:$phaseId"
    }
}

/** A session in the row of its day. */
@Immutable
data class SessionItem(
    val id: String,
    val number: Int,
    /** Null shows the number. */
    val name: String?,
    val timeOfDayMinutes: Int?,
    val exercises: Int,
    /** Null for a session without sets. */
    val estimateMinutes: Int?,
    val canMoveUp: Boolean,
    val canMoveDown: Boolean,
    val canDuplicate: Boolean,
    val canDelete: Boolean,
    val texts: SessionTexts = SessionTexts(),
    val recoveryPill: RecoveryPillModel? = null,
)

/** The sheet with the name of a session. */
@Immutable
data class SessionRename(
    val sessionId: String,
    /** The name field, which keeps what is typed also while it cannot be stored. */
    val name: String,
    val nameError: NameError?,
    val nameResets: Int,
)

/** The sheet with the time of a session. */
@Immutable
data class SessionTime(
    val sessionId: String,
    val number: Int,
    val name: String?,
    val minutes: Int?,
)

@Immutable
data class TimelinePhase(
    val id: String,
    val number: Int,
    val name: String?,
    val length: PhaseLength,
    val days: Int,
    val gapDays: Int,
    val current: Boolean,
)

@Immutable
data class PhaseSettings(
    val phaseId: String,
    val number: Int,
    /** The only phase, whose settings are those of the program. */
    val single: Boolean,
    /** The name field, which keeps what is typed also while it cannot be stored. */
    val name: String,
    val nameError: NameError?,
    val nameResets: Int,
    val length: PhaseLength,
    val gapDays: Int,
    val foreverAllowed: Boolean,
)

/** The pinned actions: what the program's lifecycle offers, or [CHOOSE] for a default program. */
enum class ProgramAction { START, RESTART, CHOOSE }

enum class PlanSubject { PHASE, DAY, SESSION, BLOCK, SET, WARMUP }

/** What the latest structural change did to the [subject] called [name] or [number]. */
@Immutable
data class PlanUndo(
    @StringRes val message: Int,
    val subject: PlanSubject,
    val name: String?,
    val number: Int,
    /** Where a moved item is now. */
    val position: Int = 0,
    val id: Long = 0,
)

/** Whether one gym has the equipment the program plans. */
@Immutable
data class GymItem(
    val id: String,
    val name: String,
    /** The names of the equipment it lacks. Empty when it has all of it. */
    val missing: List<String>,
)

@Immutable
data class ProgramUiState(
    val loaded: Boolean = false,
    /** There is no such program. */
    val missing: Boolean = false,
    val title: String = "",
    val programId: String = "",
    /** A default program, which is only looked at. */
    val readOnly: Boolean = false,
    /** Who the program is by, when it came with a name. */
    val credit: String? = null,
    /** The name field, which keeps what is typed also while it cannot be stored. */
    val name: String = "",
    val nameError: NameError? = null,
    /** Counts the times the field was taken back to the stored name. */
    val nameResets: Int = 0,
    /** Empty for a program with one phase, which shows no phase layer. */
    val timeline: List<TimelinePhase> = emptyList(),
    val items: List<ProgramItem> = emptyList(),
    val gyms: List<GymItem> = emptyList(),
    val canAddPhase: Boolean = false,
    val action: ProgramAction? = null,
    /** The only phase, whose length and gap are settings of the program. */
    val singlePhaseId: String? = null,
    val settings: PhaseSettings? = null,
    val rename: SessionRename? = null,
    val time: SessionTime? = null,
    val undo: PlanUndo? = null,
    val message: MessagePrompt? = null,
    val recoveryCount: Int = 0,
    val recoveryWarnings: List<RecoveryWarningRow> = emptyList(),
    val moveDay: MoveDaySheetState? = null,
    val refusal: RefusalUiState? = null,
    val schedule: ProgramScheduleUiState = ProgramScheduleUiState(),
) {
    /** The items of the list before the program's own: the timeline, always there with phases, and what precedes it. */
    val itemsBeforePhases: Int
        get() = 1 + listOf(!readOnly, credit != null, gyms.isNotEmpty() || recoveryCount > 0).count { it }
}

@Immutable
data class ProgramScheduleUiState(
    val currentPhaseId: String? = null,
    val actionsByPhase: Map<String, PhaseActionAvailability> = emptyMap(),
    val undoPrompt: UndoPrompt? = null,
)

internal fun String.shownPlanName(): String? = takeIf { it.isNotBlank() }?.cutForDisplay(PLAN_NAME_MAX_CODE_POINTS)

internal fun programUiState(
    state: PlanState,
    programName: NameField,
    phaseName: NameField,
    view: PhaseView,
    context: EditorUiContext,
    texts: (dayNumber: Int, session: SessionItem) -> SessionTexts,
): ProgramUiState {
    val program = state.overlay.shown
    val title = program?.name?.cutForDisplay(PROGRAM_NAME_MAX_CODE_POINTS).orEmpty()
    val readOnly = program?.defaultKey != null
    val currentPhaseId =
        program?.let {
            if (it.lifecycle == Lifecycle.Known.ACTIVE) {
                context.schedule.currentPhaseId ?: currentPhase(it)?.id
            } else {
                currentPhase(it)?.id
            }
        }
    val openPhases = view.open ?: setOfNotNull(currentPhaseId)
    return ProgramUiState(
        loaded = state.loaded,
        missing = state.loaded && program == null,
        title = title,
        programId = program?.id.orEmpty(),
        readOnly = readOnly,
        credit =
            program
                ?.creditName
                ?.takeIf { it.isNotBlank() }
                ?.cutForDisplay(Limits.AUTHOR_NAME_CODE_POINTS),
        name = programName.text ?: title,
        nameError = programName.text?.let { (validateProgramName(it) as? NameResult.Invalid)?.error },
        nameResets = programName.resets,
        timeline = program?.timeline(currentPhaseId).orEmpty(),
        items =
            program
                ?.items(openPhases, texts, context.recovery.sessionPills, context.schedule.actionsByPhase)
                .orEmpty()
                .filterNot { readOnly && it is ProgramItem.AddDay },
        canAddPhase = !readOnly && program != null && canAddPhase(program),
        action = if (readOnly) ProgramAction.CHOOSE else program?.lifecycle?.action(),
        singlePhaseId =
            program
                ?.phases
                ?.singleOrNull()
                ?.id
                .takeUnless { readOnly },
        settings = program?.settings(view.settingsId, phaseName),
        rename = program?.rename(context.sheets),
        time = program?.time(context.sheets.view.timedId),
        undo = state.undo?.prompt,
        message = state.message,
        recoveryCount = context.recovery.warningCount,
        recoveryWarnings = context.recovery.warnings,
        refusal = state.refusal,
        schedule = context.schedule,
    )
}

private fun Lifecycle.action(): ProgramAction? =
    when (this) {
        Lifecycle.Known.DRAFT -> ProgramAction.START
        Lifecycle.Known.COMPLETED -> ProgramAction.RESTART
        Lifecycle.Known.ACTIVE, is Lifecycle.Unknown -> null
    }

// A stored repeat count or gap outside its range is brought into range for display only.
private val Phase.shownLength: PhaseLength
    get() =
        when (val stored = length) {
            is PhaseLength.Repeat -> PhaseLength.Repeat(stored.count?.coerceIn(REPEAT_COUNT) ?: REPEAT_COUNT.first)
            else -> stored
        }

private val Phase.shownGapDays: Int
    get() = gapDays.coerceIn(GAP_DAYS)

private val Phase.runDays: Int
    get() = days.size * ((shownLength as? PhaseLength.Repeat)?.count ?: 1)

private fun Program.timeline(currentPhaseId: String?): List<TimelinePhase> {
    if (phases.size < 2) return emptyList()
    return phases.mapIndexed { index, phase ->
        TimelinePhase(
            id = phase.id,
            number = index + 1,
            name = phase.name?.shownPlanName(),
            length = phase.shownLength,
            days = phase.runDays,
            gapDays = phase.shownGapDays,
            current = phase.id == currentPhaseId,
        )
    }
}

private fun Program.items(
    open: Set<String>,
    texts: (Int, SessionItem) -> SessionTexts,
    recoveryPills: Map<String, RecoveryPillModel>,
    actionsByPhase: Map<String, PhaseActionAvailability>,
): List<ProgramItem> {
    if (phases.size < 2) return phases.flatMap { it.dayItems(number = null, texts, recoveryPills) }
    return phases.flatMapIndexed { index, phase ->
        val header =
            ProgramItem.PhaseHeader(
                key = phase.id,
                number = index + 1,
                name = phase.name?.shownPlanName(),
                length = phase.shownLength,
                days = phase.runDays,
                trainingDays = phase.days.count { !it.rest },
                gapDays = phase.shownGapDays,
                open = phase.id in open,
                canMoveUp = index > 0,
                canMoveDown = index < phases.lastIndex,
                canDuplicate = canAddPhase(this),
                canDelete = canRemovePhase(this),
                canEnd = actionsByPhase[phase.id]?.canEnd == true,
                canSkip = actionsByPhase[phase.id]?.canSkip == true,
                canRepeat = actionsByPhase[phase.id]?.canRepeat == true,
            )
        listOf(header) + if (header.open) phase.dayItems(header.number, texts, recoveryPills) else emptyList()
    }
}

/** The days of a phase and the row that adds one. [number] is null without a phase layer. */
private fun Phase.dayItems(
    number: Int?,
    texts: (Int, SessionItem) -> SessionTexts,
    recoveryPills: Map<String, RecoveryPillModel>,
): List<ProgramItem> {
    val items =
        days.mapIndexed { index, day ->
            ProgramItem.Day(
                key = day.id,
                phaseId = id,
                number = index + 1,
                rest = day.rest,
                sessions =
                    if (day.rest) {
                        emptyList()
                    } else {
                        day.sessionItems().map {
                            it.copy(
                                texts = texts(index + 1, it),
                                recoveryPill = recoveryPills[it.id],
                            )
                        }
                    },
                canMoveUp = index > 0,
                canMoveDown = index < days.lastIndex,
                canDuplicate = canAddDay(this),
                canDelete = canRemoveDay(this),
                canAddSession = !day.rest && canAddSession(day),
            )
        }
    val add = ProgramItem.AddDay(id, number, name?.shownPlanName()).takeIf { canAddDay(this) }
    return items + listOfNotNull(add)
}

private fun Day.sessionItems(): List<SessionItem> =
    sessions.mapIndexed { index, session ->
        SessionItem(
            id = session.id,
            number = index + 1,
            name = session.name?.shownPlanName(),
            timeOfDayMinutes = session.timeOfDayMinutes?.takeIf { it in TIME_OF_DAY_MINUTES },
            exercises = session.blocks.size,
            estimateMinutes = DurationEstimate.minutes(session),
            canMoveUp = index > 0,
            canMoveDown = index < sessions.lastIndex,
            canDuplicate = canAddSession(this),
            canDelete = canRemoveSession(this),
        )
    }

private fun Program.rename(sheets: SessionSheets): SessionRename? {
    val session = sheets.view.renamedId?.let { session(it) } ?: return null
    val typed = sheets.name
    return SessionRename(
        sessionId = session.id,
        name = typed.text ?: session.name.orEmpty(),
        nameError = typed.text?.let { (validatePlanName(it) as? NameResult.Invalid)?.error },
        nameResets = typed.resets,
    )
}

private fun Program.settings(
    phaseId: String?,
    typed: NameField,
): PhaseSettings? {
    val index = phases.indexOfFirst { it.id == phaseId }
    val phase = phases.getOrNull(index) ?: return null
    return PhaseSettings(
        phaseId = phase.id,
        number = index + 1,
        single = phases.size == 1,
        name = typed.text ?: phase.name.orEmpty(),
        nameError = typed.text?.let { (validatePlanName(it) as? NameResult.Invalid)?.error },
        nameResets = typed.resets,
        length = phase.length,
        gapDays = phase.gapDays,
        foreverAllowed = index == phases.lastIndex,
    )
}
