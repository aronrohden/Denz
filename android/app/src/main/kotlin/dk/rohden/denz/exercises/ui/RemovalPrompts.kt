package dk.rohden.denz.exercises.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.UndoPrompt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What is said after something was archived or deleted, or could not be deleted. */
@Immutable
data class Prompts(
    val undo: UndoPrompt? = null,
    val refused: MessagePrompt? = null,
)

/** Only the latest removal can be undone, as only its snackbar is shown. */
internal class RemovalPrompts {
    private val mutableState = MutableStateFlow(Prompts())
    val state: StateFlow<Prompts> = mutableState.asStateFlow()

    private var undoAction: () -> Unit = {}
    private var insteadAction: () -> Unit = {}
    private var lastId = 0L

    fun offerUndo(
        @StringRes message: Int,
        subject: String,
        undo: () -> Unit,
    ) {
        undoAction = undo
        mutableState.update { it.copy(undo = UndoPrompt(++lastId, message, subject)) }
    }

    /** Says that a delete was refused, and offers [archive] instead. */
    fun refuse(archive: () -> Unit) {
        insteadAction = archive
        mutableState.update {
            Prompts(refused = MessagePrompt(++lastId, R.string.item_delete_refused, R.string.action_archive))
        }
    }

    fun undo(promptId: Long) {
        if (state.value.undo?.id != promptId) return
        undoHandled(promptId)
        undoAction()
    }

    fun undoHandled(promptId: Long) = mutableState.update { if (it.undo?.id == promptId) it.copy(undo = null) else it }

    fun archiveInstead(promptId: Long) {
        if (state.value.refused?.id != promptId) return
        refusalHandled(promptId)
        insteadAction()
    }

    fun refusalHandled(promptId: Long) =
        mutableState.update { if (it.refused?.id == promptId) it.copy(refused = null) else it }
}
