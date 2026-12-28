package dk.rohden.denz.programs.ui

import androidx.annotation.StringRes
import dk.rohden.denz.R
import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.PlanInvariants
import dk.rohden.denz.domain.program.Program
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val DEBOUNCE_MILLIS = 300L

/** The offer to take the latest structural change back. */
internal data class Undo(
    val prompt: PlanUndo,
    val inverse: PlanEdit,
    /** The change it takes back. */
    val sequence: Long,
)

internal data class PlanState(
    val loaded: Boolean = false,
    val overlay: PlanOverlay = PlanOverlay(),
    val undo: Undo? = null,
    val message: MessagePrompt? = null,
)

private fun PlanState.withMessage(
    promptId: Long,
    @StringRes message: Int,
) = copy(message = MessagePrompt(promptId, message))

private fun PlanState.withSaveFailure(promptId: Long) = withMessage(promptId, R.string.program_save_failed)

/** The edits of one program on their way from the screen to storage. */
internal class PlanEdits(
    private val programId: String,
    private val editing: PlanEditing,
    private val scope: CoroutineScope,
    private val onWritten: (PlanEdit) -> Unit,
    private val onRejected: (PlanEdit) -> Unit,
) {
    private val mutableState = MutableStateFlow(PlanState())
    val state: StateFlow<PlanState> = mutableState.asStateFlow()

    private var debounce: Job? = null
    private var lastPromptId = 0L
    private var typedField: Any? = null

    val shown: Program?
        get() = state.value.overlay.shown

    /** The plan without the value that is still being typed. */
    val settled: Program?
        get() =
            state.value.overlay
                .typed(null)
                .shown

    fun rebase(
        tree: Program?,
        revision: Long,
    ) = mutableState.update { it.copy(loaded = true, overlay = it.overlay.rebased(tree, revision)) }

    /**
     * A value that is being typed in [field], which is stored after a pause. Null when it cannot be stored. What
     * waits for another field is stored first, so that typing on does not replace it.
     */
    fun typed(
        field: Any,
        edit: PlanEdit?,
    ) {
        if (field != typedField) flush()
        typedField = field
        debounce?.cancel()
        mutableState.update { it.copy(overlay = it.overlay.typed(edit)) }
        if (edit != null) {
            debounce =
                scope.launch {
                    delay(DEBOUNCE_MILLIS)
                    flush()
                }
        }
    }

    /** Stores what is still waiting. The write is finished also when nobody waits for it. */
    fun flush() {
        val waiting = state.value.overlay.unsent ?: return
        mutableState.update { it.copy(overlay = it.overlay.sent(waiting.sequence)) }
        send(waiting)
    }

    /**
     * A change that is stored at once, with whatever it implies. [prompt] is told whether it implies anything and
     * gives what to offer the undo with, or null to leave the offer as it is.
     */
    fun change(
        edit: PlanEdit,
        prompt: (implied: Boolean) -> PlanUndo? = { null },
    ) {
        flush()
        val before = shown ?: return
        if (!PlanInvariants.allows(before, edit) || edit.apply(before) == before) return
        val full = PlanInvariants.normalise(before, edit)
        val offer =
            prompt(full != edit)?.let {
                Undo(it.copy(id = ++lastPromptId), full.inverse(before), state.value.overlay.lastSequence + 1)
            }
        mutableState.update { it.copy(undo = offer ?: it.undo) }
        store(full)
    }

    fun undo(promptId: Long) {
        val offer = state.value.undo?.takeIf { it.prompt.id == promptId } ?: return
        flush()
        val before = shown ?: return
        mutableState.update { it.copy(undo = null) }
        store(PlanInvariants.normalise(before, offer.inverse))
    }

    /**
     * Something done with the program that no edit of its plan shows, such as starting it. [failure] is said when it
     * does not succeed.
     */
    fun perform(
        @StringRes failure: Int = R.string.program_save_failed,
        write: () -> Deferred<Boolean>,
    ) {
        flush()
        val written = write()
        scope.launch {
            if (!written.await()) mutableState.update { it.withMessage(++lastPromptId, failure) }
        }
    }

    /** Closes the undo offer or the message with this id. */
    fun dismiss(promptId: Long) =
        mutableState.update {
            it.copy(
                undo = it.undo?.takeUnless { offer -> offer.prompt.id == promptId },
                message = it.message?.takeUnless { message -> message.id == promptId },
            )
        }

    private fun store(edit: PlanEdit) {
        mutableState.update { it.copy(overlay = it.overlay.added(edit)) }
        send(
            state.value.overlay.pending
                .last(),
        )
    }

    private fun send(pending: PendingEdit) {
        val written = editing.write(programId, pending.edit)
        scope.launch {
            if (written.await()) committed(pending) else rejected(pending)
        }
    }

    private fun committed(written: PendingEdit) {
        onWritten(written.edit)
        val revision = editing.revision
        mutableState.update { it.copy(overlay = it.overlay.committed(written.sequence, revision)) }
    }

    // The stored state shows again.
    private fun rejected(written: PendingEdit) {
        onRejected(written.edit)
        mutableState.update {
            it.withSaveFailure(++lastPromptId).copy(
                overlay = it.overlay.dropped(written.sequence),
                undo = it.undo?.takeUnless { offer -> offer.sequence == written.sequence },
            )
        }
    }
}
