package dk.rohden.denz.programs.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.R
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.program.PLAN_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.PlanCopier
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.day
import dk.rohden.denz.domain.program.dayOfSession
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.domain.program.validatePlanName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update

private const val RENAMED_SESSION = "renamedSession"
private const val TIMED_SESSION = "timedSession"
private const val SESSION_NAME = "sessionName"
private const val MAX_RETAINED_SESSION_NAME_LENGTH = 4 * PLAN_NAME_MAX_CODE_POINTS

/** What can be done with the sessions of a day. */
@Immutable
data class SessionCallbacks(
    val onAdd: (String) -> Unit = {},
    val onMoveUp: (String) -> Unit = {},
    val onMoveDown: (String) -> Unit = {},
    val onDuplicate: (String) -> Unit = {},
    val onDelete: (String) -> Unit = {},
    val onRenameOpen: (String) -> Unit = {},
    val onNameChange: (String) -> Unit = {},
    val onTimeOpen: (String) -> Unit = {},
    /** Null takes the time away. */
    val onTimeChange: (String, Int?) -> Unit = { _, _ -> },
    val onSheetClose: () -> Unit = {},
)

/** The sessions whose sheets are shown. */
internal data class SessionView(
    val renamedId: String? = null,
    val timedId: String? = null,
)

internal data class SessionSheets(
    val view: SessionView = SessionView(),
    val name: NameField = NameField(),
)

/** The changes of the sessions of a program and the sheets that are open for them. */
internal class SessionActions(
    private val savedState: SavedStateHandle,
    private val edits: PlanEdits,
    private val ids: IdGenerator,
) {
    private val view = MutableStateFlow(SessionView(savedState[RENAMED_SESSION], savedState[TIMED_SESSION]))
    val name = TypedName(savedState, SESSION_NAME, ::nameEdit)
    val sheets = combine(view, name.field, ::SessionSheets)

    val callbacks =
        SessionCallbacks(
            onAdd = ::add,
            onMoveUp = { move(it, -1) },
            onMoveDown = { move(it, 1) },
            onDuplicate = ::duplicate,
            onDelete = ::delete,
            onRenameOpen = { show(SessionView(renamedId = it)) },
            onNameChange = {
                val field = SESSION_NAME to view.value.renamedId
                edits.typed(field, name.type(it.take(MAX_RETAINED_SESSION_NAME_LENGTH)))
            },
            onTimeOpen = { show(SessionView(timedId = it)) },
            onTimeChange = { id, minutes ->
                edits.change(PlanEdit.SetSessionTime(id, minutes))
                show(SessionView())
            },
            onSheetClose = { show(SessionView()) },
        )

    /** Takes in a newly read plan. */
    fun follow(
        old: Program?,
        new: Program,
    ) {
        val id = view.value.renamedId ?: return
        val before = old?.session(id)
        val after = new.session(id)
        if (before != null && after != null && before.name != after.name) {
            name.follow(PlanEdit.SetSessionName(id, after.name))
        }
    }

    private fun nameEdit(input: String): PlanEdit? {
        val id = view.value.renamedId
        val valid = validatePlanName(input) as? NameResult.Valid
        return if (id == null || valid == null) null else PlanEdit.SetSessionName(id, valid.name.ifEmpty { null })
    }

    private fun show(shown: SessionView) {
        edits.flush()
        name.clear()
        savedState[RENAMED_SESSION] = shown.renamedId
        savedState[TIMED_SESSION] = shown.timedId
        view.update { shown }
    }

    private fun add(dayId: String) {
        val day = edits.shown?.day(dayId) ?: return
        edits.change(PlanEdit.InsertSession(dayId, ids.emptySession(), day.sessions.size))
    }

    private fun move(
        sessionId: String,
        by: Int,
    ) {
        val program = edits.shown
        val day = program?.dayOfSession(sessionId) ?: return
        val order = day.sessions.map { it.id }.movedBy(sessionId, by) ?: return
        edits.change(PlanEdit.Reorder(day.id, order)) {
            undoOf(program, sessionId, R.string.program_item_moved, position = order.indexOf(sessionId) + 1)
        }
    }

    private fun duplicate(sessionId: String) {
        val program = edits.shown ?: return
        val day = program.dayOfSession(sessionId) ?: return
        val index = day.sessions.indexOfFirst { it.id == sessionId }
        val copy = PlanCopier.copy(day.sessions[index], ids::newId)
        edits.change(PlanEdit.InsertSession(day.id, copy, index + 1)) {
            undoOf(program, sessionId, R.string.program_item_duplicated)
        }
    }

    private fun delete(sessionId: String) {
        val program = edits.shown ?: return
        if (program.session(sessionId) == null) return
        edits.change(PlanEdit.DeleteSession(sessionId)) { undoOf(program, sessionId, R.string.item_deleted) }
    }

    private fun undoOf(
        program: Program,
        sessionId: String,
        @StringRes message: Int,
        position: Int = 0,
    ): PlanUndo {
        val sessions = program.dayOfSession(sessionId)?.sessions.orEmpty()
        val number = sessions.indexOfFirst { it.id == sessionId } + 1
        val name = program.session(sessionId)?.name?.shownPlanName()
        return PlanUndo(message, PlanSubject.SESSION, name, number, position)
    }
}
