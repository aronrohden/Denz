package dk.rohden.denz.programs.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.unlessWriteFails
import dk.rohden.denz.data.program.DeletedProgram
import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.data.program.PlanShare
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.domain.exercise.cutForDisplay
import dk.rohden.denz.domain.program.PROGRAM_NAME_MAX_CODE_POINTS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// Far above the ids of the other tabs' prompts, whose snackbars share the host.
private const val FIRST_PROMPT_ID = 1L shl 32

@Immutable
internal data class ProgramNotices(
    val undo: UndoPrompt? = null,
    val message: MessagePrompt? = null,
    /** A finished file for the share sheet. */
    val sharedFile: String? = null,
)

/** Copy, share, delete and undo of whole programs. [openCopy] is given the copy that is to be opened. */
class ProgramListActions internal constructor(
    private val editing: PlanEditing,
    private val sharing: PlanShare,
    private val scope: CoroutineScope,
    private val openCopy: (String) -> Unit,
) {
    private val mutableNotices = MutableStateFlow(ProgramNotices())
    internal val notices: StateFlow<ProgramNotices> = mutableNotices.asStateFlow()

    private var deleted: DeletedProgram? = null
    private var lastPromptId = FIRST_PROMPT_ID
    private var starting = false

    fun copy(programId: String) = copy(programId, open = false)

    fun share(programId: String) {
        scope.launch {
            val file =
                unlessWriteFails { sharing.share(programId, programId) }
                    ?: return@launch say(R.string.program_share_failed)
            mutableNotices.update { it.copy(sharedFile = file) }
        }
    }

    /** The finished file has reached the share sheet. */
    fun onShared() = mutableNotices.update { it.copy(sharedFile = null) }

    /** For a copy made from the program's own screen, which gives way to the copy's. */
    fun copyAndOpen(programId: String) = copy(programId, open = true)

    /** Starts a copy of a default program, which [open] opens as its own screen gives way to it. */
    fun start(
        programId: String,
        open: Boolean = false,
    ) = copy(programId, open, start = true)

    fun delete(programId: String) {
        val deletion = editing.delete(programId)
        scope.launch {
            val program = deletion.await() ?: return@launch failed()
            deleted = program
            val name = program.name.cutForDisplay(PROGRAM_NAME_MAX_CODE_POINTS)
            mutableNotices.update { it.copy(undo = UndoPrompt(++lastPromptId, R.string.item_deleted, name)) }
        }
    }

    fun undoDelete(promptId: Long) {
        if (notices.value.undo?.id != promptId) return
        dismiss(promptId)
        val restored = editing.restore(deleted ?: return)
        scope.launch { if (!restored.await()) failed() }
    }

    /** Closes the undo offer or the message with this id. */
    fun dismiss(promptId: Long) =
        mutableNotices.update {
            it.copy(
                undo = it.undo?.takeUnless { prompt -> prompt.id == promptId },
                message = it.message?.takeUnless { message -> message.id == promptId },
            )
        }

    private fun copy(
        programId: String,
        open: Boolean,
        start: Boolean = false,
    ) {
        // A second tap before the first is stored would start a second copy.
        if (start && starting) return
        starting = starting || start
        val copied = editing.copy(programId, start)
        scope.launch {
            val id = copied.await()
            if (start) starting = false
            if (id == null) return@launch failed()
            if (open) openCopy(id)
        }
    }

    private fun failed() = say(R.string.program_save_failed)

    private fun say(
        @StringRes message: Int,
    ) = mutableNotices.update { it.copy(message = MessagePrompt(++lastPromptId, message)) }
}
