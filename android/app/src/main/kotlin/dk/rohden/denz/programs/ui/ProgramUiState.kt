package dk.rohden.denz.programs.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.cutForDisplay
import dk.rohden.denz.domain.program.PLAN_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.PROGRAM_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.canAddPhase
import dk.rohden.denz.domain.program.canRemovePhase
import dk.rohden.denz.domain.program.currentPhase
import dk.rohden.denz.domain.program.validatePlanName
import dk.rohden.denz.domain.program.validateProgramName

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
    ) : ProgramItem

    data class Day(
        override val key: String,
        val number: Int,
        val rest: Boolean,
    ) : ProgramItem

    data class Session(
        override val key: String,
        val number: Int,
        /** Null shows the number. */
        val name: String?,
        val exercises: Int,
    ) : ProgramItem
}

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

/** What the latest structural change did to the phase called [name] or [number]. */
@Immutable
data class PhaseUndo(
    @StringRes val message: Int,
    val name: String?,
    val number: Int,
    /** Where a moved phase is now. */
    val position: Int = 0,
    val id: Long = 0,
)

@Immutable
data class ProgramUiState(
    val loaded: Boolean = false,
    /** There is no such program. */
    val missing: Boolean = false,
    val title: String = "",
    /** The name field, which keeps what is typed also while it cannot be stored. */
    val name: String = "",
    val nameError: NameError? = null,
    /** Counts the times the field was taken back to the stored name. */
    val nameResets: Int = 0,
    /** Empty for a program with one phase, which shows no phase layer. */
    val timeline: List<TimelinePhase> = emptyList(),
    val items: List<ProgramItem> = emptyList(),
    val canAddPhase: Boolean = false,
    /** The only phase, whose length and gap are settings of the program. */
    val singlePhaseId: String? = null,
    val settings: PhaseSettings? = null,
    val undo: PhaseUndo? = null,
    val message: MessagePrompt? = null,
)

internal fun String.shownPlanName(): String? = takeIf { it.isNotBlank() }?.cutForDisplay(PLAN_NAME_MAX_CODE_POINTS)

internal fun programUiState(
    state: PlanState,
    programName: NameField,
    phaseName: NameField,
    view: PhaseView,
): ProgramUiState {
    val program = state.overlay.shown
    val title = program?.name?.cutForDisplay(PROGRAM_NAME_MAX_CODE_POINTS).orEmpty()
    return ProgramUiState(
        loaded = state.loaded,
        missing = state.loaded && program == null,
        title = title,
        name = programName.text ?: title,
        nameError = programName.text?.let { (validateProgramName(it) as? NameResult.Invalid)?.error },
        nameResets = programName.resets,
        timeline = program?.timeline().orEmpty(),
        items = program?.items(view.open.orEmpty()).orEmpty(),
        canAddPhase = program != null && canAddPhase(program),
        singlePhaseId = program?.phases?.singleOrNull()?.id,
        settings = program?.settings(view.settingsId, phaseName),
        undo = state.undo?.prompt,
        message = state.message,
    )
}

private val Phase.runDays: Int
    get() = days.size * ((length as? PhaseLength.Repeat)?.count?.coerceAtLeast(1) ?: 1)

private fun Program.timeline(): List<TimelinePhase> {
    if (phases.size < 2) return emptyList()
    val current = currentPhase(this)?.id
    return phases.mapIndexed { index, phase ->
        TimelinePhase(
            id = phase.id,
            number = index + 1,
            name = phase.name?.shownPlanName(),
            length = phase.length,
            days = phase.runDays,
            gapDays = phase.gapDays,
            current = phase.id == current,
        )
    }
}

private fun Program.items(open: Set<String>): List<ProgramItem> {
    if (phases.size < 2) return phases.flatMap { it.dayItems() }
    return phases.flatMapIndexed { index, phase ->
        val header =
            ProgramItem.PhaseHeader(
                key = phase.id,
                number = index + 1,
                name = phase.name?.shownPlanName(),
                length = phase.length,
                days = phase.runDays,
                trainingDays = phase.days.count { !it.rest },
                gapDays = phase.gapDays,
                open = phase.id in open,
                canMoveUp = index > 0,
                canMoveDown = index < phases.lastIndex,
                canDuplicate = canAddPhase(this),
                canDelete = canRemovePhase(this),
            )
        listOf(header) + if (header.open) phase.dayItems() else emptyList()
    }
}

private fun Phase.dayItems(): List<ProgramItem> =
    days.flatMapIndexed { dayIndex, day ->
        val sessions =
            day.sessions.mapIndexed { index, session ->
                ProgramItem.Session(
                    key = session.id,
                    number = index + 1,
                    name = session.name?.shownPlanName(),
                    exercises = session.blocks.size,
                )
            }
        listOf(ProgramItem.Day(day.id, dayIndex + 1, day.rest)) + if (day.rest) emptyList() else sessions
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
