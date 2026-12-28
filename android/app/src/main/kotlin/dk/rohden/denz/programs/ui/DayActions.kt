package dk.rohden.denz.programs.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import dk.rohden.denz.R
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.PlanCopier
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.program.day
import dk.rohden.denz.domain.program.phaseOfDay

/** What can be done with the days of a phase. */
@Immutable
data class DayCallbacks(
    val onAdd: (String) -> Unit = {},
    val onMoveUp: (String) -> Unit = {},
    val onMoveDown: (String) -> Unit = {},
    /** The day that was dragged and the new order of the days of its phase. */
    val onReorder: (String, List<String>) -> Unit = { _, _ -> },
    val onDuplicate: (String) -> Unit = {},
    val onDelete: (String) -> Unit = {},
    val onRest: (String) -> Unit = {},
    val onTraining: (String) -> Unit = {},
)

/** A session with nothing in it yet. */
internal fun IdGenerator.emptySession() = Session(newId(), name = null, timeOfDayMinutes = null, blocks = emptyList())

/** The changes of the days of a program. */
internal class DayActions(
    private val edits: PlanEdits,
    private val ids: IdGenerator,
) {
    val callbacks =
        DayCallbacks(
            onAdd = ::add,
            onMoveUp = { move(it, -1) },
            onMoveDown = { move(it, 1) },
            onReorder = ::reorder,
            onDuplicate = ::duplicate,
            onDelete = ::delete,
            onRest = ::makeRest,
            onTraining = { edits.change(PlanEdit.MakeTraining(it, ids.emptySession())) },
        )

    private fun add(phaseId: String) {
        val phase = edits.shown?.phases?.firstOrNull { it.id == phaseId } ?: return
        val day = Day(ids.newId(), rest = false, sessions = listOf(ids.emptySession()))
        edits.change(PlanEdit.InsertDay(phaseId, day, phase.days.size))
    }

    private fun move(
        dayId: String,
        by: Int,
    ) {
        val days = edits.shown?.phaseOfDay(dayId)?.days ?: return
        val order = days.map { it.id }.movedBy(dayId, by) ?: return
        reorder(dayId, order)
    }

    private fun reorder(
        dayId: String,
        order: List<String>,
    ) {
        val program = edits.shown ?: return
        val phase = program.phaseOfDay(dayId) ?: return
        edits.change(PlanEdit.Reorder(phase.id, order)) {
            undoOf(program, dayId, R.string.program_item_moved, position = order.indexOf(dayId) + 1)
        }
    }

    private fun duplicate(dayId: String) {
        val program = edits.shown ?: return
        val phase = program.phaseOfDay(dayId) ?: return
        val index = phase.days.indexOfFirst { it.id == dayId }
        val copy = PlanCopier.copy(phase.days[index], ids::newId)
        edits.change(PlanEdit.InsertDay(phase.id, copy, index + 1)) {
            undoOf(program, dayId, R.string.program_item_duplicated)
        }
    }

    private fun delete(dayId: String) {
        val program = edits.shown ?: return
        if (program.day(dayId) == null) return
        edits.change(PlanEdit.DeleteDay(dayId)) { undoOf(program, dayId, R.string.item_deleted) }
    }

    private fun makeRest(dayId: String) {
        val program = edits.shown ?: return
        if (program.day(dayId) == null) return
        edits.change(PlanEdit.MakeRest(dayId)) { undoOf(program, dayId, R.string.program_made_rest_day) }
    }

    private fun undoOf(
        program: Program,
        dayId: String,
        @StringRes message: Int,
        position: Int = 0,
    ): PlanUndo {
        val days = program.phaseOfDay(dayId)?.days.orEmpty()
        val number = days.indexOfFirst { it.id == dayId } + 1
        return PlanUndo(message, PlanSubject.DAY, name = null, number = number, position = position)
    }
}

/** Null when [id] cannot go that far. */
internal fun List<String>.movedBy(
    id: String,
    by: Int,
): List<String>? {
    val from = indexOf(id)
    val to = from + by
    if (from < 0 || to !in indices) return null
    return toMutableList().apply { add(to, removeAt(from)) }
}
