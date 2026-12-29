package dk.rohden.denz.programs.ui

import androidx.annotation.StringRes
import dk.rohden.denz.R
import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.PlanInvariants
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.recovery.RecoveryEditPolicy
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.recovery.ui.RefusalUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    val refusal: RefusalUiState? = null,
)

private fun PlanState.withMessage(
    promptId: Long,
    @StringRes message: Int,
) = copy(message = MessagePrompt(promptId, message))

private fun PlanState.withSaveFailure(promptId: Long) = withMessage(promptId, R.string.program_save_failed)

/**
 * The edits of one program on their way from the screen to storage. Used on the main thread only, which both scopes
 * have to run on; [operationScope] is for what is finished also when the editor is closed.
 */
internal class PlanEdits(
    private val programId: String,
    private val editing: PlanEditing,
    private val scope: CoroutineScope,
    private val onWritten: (PlanEdit) -> Unit,
    private val onRejected: (PlanEdit) -> Unit,
    private val refusalFor: suspend (Program, PlanEdit, Long) -> RefusalUiState? = { _, _, _ -> null },
    private val operationScope: CoroutineScope = scope,
) {
    private val mutableState = MutableStateFlow(PlanState())
    val state: StateFlow<PlanState> = mutableState.asStateFlow()

    private var debounce: Job? = null
    private var lastPromptId = 0L
    private var typedField: Any? = null
    private val changeMutex = Mutex()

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
        val before =
            mutableState.getAndUpdate { state ->
                state.overlay.unsent?.let { state.copy(overlay = state.overlay.sent(it.sequence)) } ?: state
            }
        before.overlay.unsent?.let(::send)
    }

    /** A change derived from the latest shown plan, after any queued edits have been applied. */
    fun changeLatest(
        editForCurrent: (Program) -> PlanEdit?,
        prompt: (implied: Boolean) -> PlanUndo? = { null },
    ) {
        operationScope.launch(start = CoroutineStart.UNDISPATCHED) {
            changeMutex.withLock { applyChange(editForCurrent, prompt) }
        }
    }

    private suspend fun applyChange(
        editForCurrent: (Program) -> PlanEdit?,
        prompt: (implied: Boolean) -> PlanUndo?,
    ) {
        flush()
        var before = shown
        var complete = false
        while (!complete && before != null) {
            val edit = editForCurrent(before)
            if (edit == null || !PlanInvariants.allows(before, edit) || edit.apply(before) == before) {
                complete = true
            } else {
                val full = PlanInvariants.normalise(before, edit)
                val refusal =
                    if (RecoveryEditPolicy.requiresCheck(full)) {
                        refusalFor(before, full, lastPromptId + 1)
                    } else {
                        null
                    }
                flush()
                val current = shown
                when {
                    current == null -> {
                        complete = true
                    }

                    current != before -> {
                        before = current
                    }

                    refusal != null -> {
                        lastPromptId = refusal.id
                        mutableState.update { it.copy(refusal = refusal) }
                        complete = true
                    }

                    else -> {
                        val offer =
                            prompt(full != edit)?.let {
                                Undo(
                                    it.copy(id = ++lastPromptId),
                                    full.inverse(before),
                                    state.value.overlay.lastSequence + 1,
                                )
                            }
                        mutableState.update { it.copy(undo = offer ?: it.undo) }
                        store(full)
                        complete = true
                    }
                }
            }
        }
    }

    fun undo(promptId: Long) {
        operationScope.launch(start = CoroutineStart.UNDISPATCHED) {
            changeMutex.withLock {
                val offer = state.value.undo?.takeIf { it.prompt.id == promptId } ?: return@withLock
                flush()
                val before = shown ?: return@withLock
                mutableState.update { it.copy(undo = null) }
                store(PlanInvariants.normalise(before, offer.inverse))
            }
        }
    }

    /**
     * Something done with the program that no edit of its plan shows, such as starting it. [failure] is said when it
     * does not succeed.
     */
    fun perform(
        @StringRes failure: Int = R.string.program_save_failed,
        write: () -> Deferred<Boolean>,
    ) {
        operationScope.launch(start = CoroutineStart.UNDISPATCHED) {
            changeMutex.withLock {
                flush()
                if (!write().await()) mutableState.update { it.withMessage(++lastPromptId, failure) }
            }
        }
    }

    /** Closes the undo offer or the message with this id. */
    fun dismiss(promptId: Long) =
        mutableState.update {
            it.copy(
                undo = it.undo?.takeUnless { offer -> offer.prompt.id == promptId },
                message = it.message?.takeUnless { message -> message.id == promptId },
                refusal = it.refusal?.takeUnless { refusal -> refusal.id == promptId },
            )
        }

    fun updateRefusalMode(
        promptId: Long,
        mode: RecoveryMode,
    ) = mutableState.update { state ->
        state.copy(refusal = state.refusal?.takeIf { it.id == promptId }?.copy(recoveryMode = mode))
    }

    private fun store(edit: PlanEdit) {
        val added = mutableState.updateAndGet { it.copy(overlay = it.overlay.added(edit)) }
        send(added.overlay.pending.last())
    }

    private fun send(pending: PendingEdit) {
        val written = editing.write(programId, pending.edit)
        scope.launch {
            if (written.await()) {
                onWritten(pending.edit)
                mutableState.update { it.copy(overlay = it.overlay.committed(pending.sequence, editing.revision)) }
            } else {
                onRejected(pending.edit)
                mutableState.update {
                    it.withSaveFailure(++lastPromptId).copy(
                        overlay = it.overlay.dropped(pending.sequence),
                        undo = it.undo?.takeUnless { offer -> offer.sequence == pending.sequence },
                    )
                }
            }
        }
    }
}

/**
 * A change that is stored at once, with whatever it implies. [prompt] is told whether it implies anything and gives
 * what to offer the undo with, or null to leave the offer as it is.
 */
internal fun PlanEdits.change(
    edit: PlanEdit,
    prompt: (implied: Boolean) -> PlanUndo? = { null },
) = changeLatest({ edit }, prompt)
