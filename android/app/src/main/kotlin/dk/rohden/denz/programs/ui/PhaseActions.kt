package dk.rohden.denz.programs.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.R
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.GAP_DAYS
import dk.rohden.denz.domain.program.PLAN_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanCopier
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.REPEAT_COUNT
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.program.validatePlanName
import dk.rohden.denz.domain.schedule.SchedulePhaseAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

private const val OPEN_PHASES = "openPhases"
private const val SETTINGS_PHASE = "settingsPhase"
private const val PHASE_NAME = "phaseName"
private const val MAX_RETAINED_PHASE_NAME_LENGTH = 4 * PLAN_NAME_MAX_CODE_POINTS

/** What can be done with the phases of a program. */
@Immutable
data class PhaseCallbacks(
    val onAdd: () -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onOpen: (String) -> Unit = {},
    val onMoveUp: (String) -> Unit = {},
    val onMoveDown: (String) -> Unit = {},
    val onDuplicate: (String) -> Unit = {},
    val onDelete: (String) -> Unit = {},
    val onScheduleAction: (String, SchedulePhaseAction) -> Unit = { _, _ -> },
    val onSettingsOpen: (String) -> Unit = {},
    val onSettingsClose: () -> Unit = {},
    val onNameChange: (String) -> Unit = {},
    val onLengthChange: (String, PhaseLength) -> Unit = { _, _ -> },
    /** The phase, and how many times more or fewer it repeats. */
    val onRepeatStep: (String, Int) -> Unit = { _, _ -> },
    val onGapChange: (String, Int) -> Unit = { _, _ -> },
    val onGapStep: (String, Int) -> Unit = { _, _ -> },
)

internal data class PhaseView(
    /** Null until the program is read. */
    val open: Set<String>? = null,
    /** The phase whose settings are shown. */
    val settingsId: String? = null,
)

/** The changes of a program's phases and what is open of them. */
internal class PhaseActions(
    private val savedState: SavedStateHandle,
    private val edits: PlanEdits,
    private val ids: IdGenerator,
    private val defaultOpenPhaseId: () -> String?,
) {
    val view =
        MutableStateFlow(
            PhaseView(savedState.get<ArrayList<String>>(OPEN_PHASES)?.toSet(), savedState[SETTINGS_PHASE]),
        )
    val name = TypedName(savedState, PHASE_NAME, ::nameEdit)

    val callbacks =
        PhaseCallbacks(
            onAdd = ::add,
            onToggle = ::toggle,
            onOpen = { setOpen(view.value.open.orEmpty() + it) },
            onMoveUp = { move(it, -1) },
            onMoveDown = { move(it, 1) },
            onDuplicate = ::duplicate,
            onDelete = ::delete,
            onSettingsOpen = { showSettings(it) },
            onSettingsClose = { showSettings(null) },
            onNameChange = {
                edits.typed(PHASE_NAME to view.value.settingsId, name.type(it.take(MAX_RETAINED_PHASE_NAME_LENGTH)))
            },
            onLengthChange = ::setLength,
            onRepeatStep = { phaseId, delta -> edits.stepRepeat(phaseId, delta) },
            onGapChange = { id, days -> edits.change(PlanEdit.SetPhaseGap(id, days)) },
            onGapStep = { phaseId, delta -> edits.stepGap(phaseId, delta) },
        )

    /** Takes in a newly read plan, which opens the current phase of a program that was just opened. */
    fun follow(
        old: Program?,
        new: Program,
    ) {
        val id = view.value.settingsId
        val before = old?.phases?.firstOrNull { it.id == id }
        val after = new.phases.firstOrNull { it.id == id }
        if (before != null && after != null && before.name != after.name) {
            name.follow(PlanEdit.SetPhaseName(after.id, after.name))
        }
    }

    private fun nameEdit(input: String): PlanEdit? {
        val id = view.value.settingsId
        val valid = validatePlanName(input) as? NameResult.Valid
        return if (id == null || valid == null) null else PlanEdit.SetPhaseName(id, valid.name.ifEmpty { null })
    }

    private fun showSettings(phaseId: String?) {
        edits.flush()
        name.clear()
        savedState[SETTINGS_PHASE] = phaseId
        view.update { it.copy(settingsId = phaseId) }
    }

    private fun toggle(phaseId: String) {
        val open = view.value.open ?: setOfNotNull(defaultOpenPhaseId())
        setOpen(if (phaseId in open) open - phaseId else open + phaseId)
    }

    private fun setOpen(open: Set<String>) {
        savedState[OPEN_PHASES] = ArrayList(open)
        view.update { it.copy(open = open) }
    }

    private fun add() {
        val program = edits.shown ?: return
        val last = program.phases.lastOrNull()
        val day = Day(ids.newId(), rest = false, sessions = listOf(Session(ids.newId(), null, null, emptyList())))
        val phase = Phase(ids.newId(), null, PhaseLength.Once, gapDays = 0, days = listOf(day))
        edits.change(PlanEdit.InsertPhase(phase, program.phases.size)) { implied ->
            last?.takeIf { implied }?.let { undoOf(program, it, R.string.program_phase_forever_ended) }
        }
    }

    private fun move(
        phaseId: String,
        by: Int,
    ) {
        val program = edits.shown ?: return
        val order = program.phases.map { it.id }.movedBy(phaseId, by) ?: return
        edits.change(PlanEdit.Reorder(program.id, order)) {
            val phase = program.phases.first { candidate -> candidate.id == phaseId }
            undoOf(program, phase, R.string.program_item_moved, position = order.indexOf(phaseId) + 1)
        }
    }

    private fun duplicate(phaseId: String) {
        val program = edits.shown ?: return
        val index = program.phases.indexOfFirst { it.id == phaseId }
        val phase = program.phases.getOrNull(index) ?: return
        val copy =
            PlanCopier
                .copy(phase, ids::newId)
                .copy(name = PlanCopier.copyName(phase.name, PLAN_NAME_MAX_CODE_POINTS))
        edits.change(PlanEdit.InsertPhase(copy, index + 1)) {
            undoOf(program, phase, R.string.program_item_duplicated)
        }
    }

    private fun delete(phaseId: String) {
        val program = edits.shown ?: return
        val phase = program.phases.firstOrNull { it.id == phaseId } ?: return
        edits.change(PlanEdit.DeletePhase(phaseId)) { undoOf(program, phase, R.string.item_deleted) }
    }

    private fun setLength(
        phaseId: String,
        length: PhaseLength,
    ) {
        val program = edits.shown ?: return
        val phase = program.phases.firstOrNull { it.id == phaseId } ?: return
        edits.change(PlanEdit.SetPhaseLength(phaseId, length)) { undoOfLength(program, phase) }
    }
}

private fun undoOf(
    program: Program,
    phase: Phase,
    @StringRes message: Int,
    position: Int = 0,
) = PlanUndo(
    message = message,
    subject = PlanSubject.PHASE,
    name = phase.name?.shownPlanName(),
    number = program.phases.indexOf(phase) + 1,
    position = position,
)

private fun undoOfLength(
    program: Program,
    phase: Phase,
): PlanUndo {
    val single = program.phases.size == 1
    val message = if (single) R.string.program_length_changed else R.string.program_phase_length_changed
    return undoOf(program, phase, message)
}

private fun PlanEdits.stepRepeat(
    phaseId: String,
    delta: Int,
) {
    val program = shown ?: return
    val phase = program.phases.firstOrNull { it.id == phaseId } ?: return
    changeLatest(editForCurrent = { latest ->
        val length = latest.phases.firstOrNull { it.id == phaseId }?.length as? PhaseLength.Repeat
        length?.let {
            val count = (it.count ?: REPEAT_COUNT.first).stepped(delta, REPEAT_COUNT)
            PlanEdit.SetPhaseLength(phaseId, PhaseLength.Repeat(count))
        }
    }) { undoOfLength(program, phase) }
}

private fun PlanEdits.stepGap(
    phaseId: String,
    delta: Int,
) {
    changeLatest(editForCurrent = { program ->
        val phase = program.phases.firstOrNull { it.id == phaseId }
        phase?.let { PlanEdit.SetPhaseGap(phaseId, it.gapDays.stepped(delta, GAP_DAYS)) }
    })
}

// From the value that is shown, which is in range also when the stored one is not.
private fun Int.stepped(
    delta: Int,
    range: IntRange,
) = (coerceIn(range) + delta).coerceIn(range)
