package dk.rohden.denz.domain.program

/** The rules on the structure that hold whatever the user does. */
object PlanInvariants {
    /** False for an edit the editor does not offer on [program]. */
    fun allows(
        program: Program,
        edit: PlanEdit,
    ): Boolean =
        when (edit) {
            is PlanEdit.InsertPhase -> {
                canAddPhase(program)
            }

            is PlanEdit.DeletePhase -> {
                canRemovePhase(program)
            }

            is PlanEdit.SetPhaseLength -> {
                program.allowsLength(edit.phaseId, edit.length)
            }

            is PlanEdit.SetPhaseGap -> {
                edit.gapDays in GAP_DAYS &&
                    program.phases.any { it.id == edit.phaseId && it.length != PhaseLength.Forever }
            }

            else -> {
                true
            }
        }

    /** [edit] together with the edits it implies, so that only the last phase repeats forever and has no gap. */
    fun normalise(
        before: Program,
        edit: PlanEdit,
    ): PlanEdit {
        val after = edit.apply(before)
        val movedFromEnd = after.foreverBeforeTheEnd() - before.foreverBeforeTheEnd()
        val gapped = after.foreverWithGap() - before.foreverWithGap() - movedFromEnd
        val implied =
            movedFromEnd.map { PlanEdit.SetPhaseLength(it, PhaseLength.Once) } +
                gapped.map { PlanEdit.SetPhaseGap(it, 0) }
        return if (implied.isEmpty()) edit else PlanEdit.Batch(listOf(edit) + implied)
    }

    private fun Program.allowsLength(
        phaseId: String,
        length: PhaseLength,
    ): Boolean =
        when (length) {
            PhaseLength.Once -> true
            PhaseLength.Forever -> phases.lastOrNull()?.id == phaseId
            is PhaseLength.Repeat -> length.count?.let { it in REPEAT_COUNT } == true
            is PhaseLength.Unknown -> false
        }

    private fun Program.foreverBeforeTheEnd(): Set<String> =
        phases.dropLast(1).filter { it.length == PhaseLength.Forever }.mapTo(mutableSetOf()) { it.id }

    private fun Program.foreverWithGap(): Set<String> =
        phases.filter { it.length == PhaseLength.Forever && it.gapDays != 0 }.mapTo(mutableSetOf()) { it.id }
}
