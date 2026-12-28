package dk.rohden.denz.programs.ui

import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Program

internal data class PendingEdit(
    val sequence: Long,
    val edit: PlanEdit,
    /** Handed to the writer. Until then a newer value of the field replaces it. */
    val sent: Boolean = false,
    /** The revision that a plan has to have to include the write of this edit. Null until it is written. */
    val committedAt: Long? = null,
)

/**
 * The stored plan with the edits that it does not show yet, so that a change is on screen at once and the screen never
 * goes back to an older value. Edits are committed in the order of their sequence numbers.
 */
internal data class PlanOverlay(
    val stored: Program? = null,
    val pending: List<PendingEdit> = emptyList(),
    val lastSequence: Long = 0,
) {
    val shown: Program?
        get() = stored?.let { tree -> pending.fold(tree) { shown, next -> next.edit.apply(shown) } }

    val unsent: PendingEdit?
        get() = pending.lastOrNull()?.takeUnless { it.sent }

    /** Null when what is typed cannot be stored, which leaves only what was sent. */
    fun typed(edit: PlanEdit?): PlanOverlay {
        val sent = pending.filter { it.sent }
        return if (edit == null) {
            copy(pending = sent)
        } else {
            copy(pending = sent + PendingEdit(lastSequence + 1, edit), lastSequence = lastSequence + 1)
        }
    }

    /** An edit that is handed to the writer at once. */
    fun added(edit: PlanEdit) =
        copy(pending = pending + PendingEdit(lastSequence + 1, edit, sent = true), lastSequence = lastSequence + 1)

    fun sent(sequence: Long) = copy(pending = pending.map { if (it.sequence == sequence) it.copy(sent = true) else it })

    // A write that changed nothing is followed by no new plan, so what is already stored leaves at once.
    fun committed(
        sequence: Long,
        revision: Long = 0,
    ): PlanOverlay {
        val upTo = pending.filter { it.sequence <= sequence }
        if (upTo.lastOrNull()?.sequence != sequence) return this
        return if (stored != null && upTo.all { it.edit.apply(stored) == stored }) {
            copy(pending = pending.filter { it.sequence > sequence })
        } else {
            copy(pending = pending.map { if (it.sequence == sequence) it.copy(committedAt = revision) else it })
        }
    }

    fun dropped(sequence: Long) = copy(pending = pending.filter { it.sequence != sequence })

    // A plan that was read before a write is done can still arrive after it, so the edit stays until a later one.
    fun rebased(
        tree: Program?,
        revision: Long = 0,
    ) = copy(stored = tree, pending = pending.filterNot { it.committedAt != null && it.committedAt <= revision })
}
