package dk.rohden.denz.programs.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.format.DecimalRejection
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.BlockSummary
import dk.rohden.denz.domain.program.DurationEstimate
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.SummaryUnits
import dk.rohden.denz.domain.program.TIME_OF_DAY_MINUTES
import dk.rohden.denz.domain.program.canAddBlock
import dk.rohden.denz.domain.program.dayOfSession
import dk.rohden.denz.domain.program.exerciseName
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.recovery.ui.RecoveryPresentation
import java.math.BigDecimal

/** A block on the session screen. */
@Immutable
data class BlockItem(
    val id: String,
    /** Null while the exercise is missing. */
    val name: ExerciseName?,
    val summary: BlockSummary,
    /** A customised block opens the block editor instead of being edited in place. */
    val customised: Boolean,
    val canMoveUp: Boolean,
    val canMoveDown: Boolean,
    val canDuplicate: Boolean,
    val recoveryPill: RecoveryPillModel? = null,
)

/** Why the typed number is not stored, with the range it has to be in. */
@Immutable
data class InlineError(
    val reason: DecimalRejection,
    val min: BigDecimal,
    val max: BigDecimal,
    val fractionDigits: Int,
)

/** The number that is being edited on a summary line. */
@Immutable
data class InlineEdit(
    val blockId: String,
    val field: InlineField,
    val text: String,
    val revision: Int,
    val weightUnit: WeightUnit,
    val error: InlineError?,
)

@Immutable
data class SessionUiState(
    val loaded: Boolean = false,
    /** There is no such session. */
    val missing: Boolean = false,
    /** A session of a default program, which is only looked at. */
    val readOnly: Boolean = false,
    val number: Int = 0,
    /** Null shows the number. */
    val name: String? = null,
    val timeOfDayMinutes: Int? = null,
    /** Null for a session without sets. */
    val estimateMinutes: Int? = null,
    val blocks: List<BlockItem> = emptyList(),
    val canAddBlock: Boolean = false,
    val inline: InlineEdit? = null,
    val time: SessionTime? = null,
    val undo: PlanUndo? = null,
    val message: MessagePrompt? = null,
)

internal data class EditorUiContext(
    val sheets: SessionSheets,
    val recovery: RecoveryPresentation,
    val schedule: ProgramScheduleUiState = ProgramScheduleUiState(),
)

internal fun sessionUiState(
    sessionId: String,
    state: PlanState,
    inline: InlineView?,
    context: EditorUiContext,
    units: SummaryUnits,
): SessionUiState {
    val program = state.overlay.shown
    val day = program?.dayOfSession(sessionId)
    val index = day?.sessions.orEmpty().indexOfFirst { it.id == sessionId }
    val session = day?.sessions?.getOrNull(index)
    if (session == null) return SessionUiState(loaded = state.loaded, missing = state.loaded)
    val readOnly = program.defaultKey != null
    return SessionUiState(
        loaded = true,
        readOnly = readOnly,
        number = index + 1,
        name = session.name?.shownPlanName(),
        timeOfDayMinutes = session.timeOfDayMinutes?.takeIf { it in TIME_OF_DAY_MINUTES },
        estimateMinutes = DurationEstimate.minutes(session),
        blocks =
            session.blocks.mapIndexed { at, block ->
                BlockItem(
                    id = block.id,
                    name = block.exerciseName,
                    summary = BlockSummary.of(block, units),
                    customised = block.customised,
                    canMoveUp = at > 0,
                    canMoveDown = at < session.blocks.lastIndex,
                    canDuplicate = canAddBlock(session),
                    recoveryPill = context.recovery.blockPills[block.id],
                )
            },
        canAddBlock = !readOnly && canAddBlock(session),
        inline = session.blocks.firstOrNull { it.id == inline?.blockId }?.let { inlineEdit(it, inline, units) },
        time = program.time(context.sheets.view.timedId),
        undo = state.undo?.prompt,
        message = state.message,
    )
}

private fun inlineEdit(
    block: Block,
    view: InlineView?,
    units: SummaryUnits,
): InlineEdit? {
    if (view == null) return null
    val rule = inlineRule(block, view.field, units)
    val error =
        rule.rejection(view.text, units.locale)?.let {
            InlineError(
                reason = it,
                min = rule.min,
                max = rule.max,
                fractionDigits = rule.fractionDigits,
            )
        }
    return InlineEdit(view.blockId, view.field, view.text, view.revision, units.weight, error)
}

internal fun Program.time(sessionId: String?): SessionTime? {
    val day = sessionId?.let { dayOfSession(it) } ?: return null
    val index = day.sessions.indexOfFirst { it.id == sessionId }
    val session = day.sessions[index]
    val minutes = session.timeOfDayMinutes?.takeIf { it in TIME_OF_DAY_MINUTES }
    return SessionTime(session.id, index + 1, session.name?.shownPlanName(), minutes)
}
