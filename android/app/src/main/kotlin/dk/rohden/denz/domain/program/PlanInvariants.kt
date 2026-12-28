package dk.rohden.denz.domain.program

/** The rules on the structure that hold whatever the user does. */
object PlanInvariants {
    /** False for an edit the editor does not offer on [program]. */
    fun allows(
        program: Program,
        edit: PlanEdit,
    ): Boolean =
        when (edit) {
            is PlanEdit.PhaseEdit -> program.allowsPhase(edit)
            is PlanEdit.DayEdit -> program.allowsDay(edit)
            is PlanEdit.SessionEdit -> program.allowsSession(edit)
            is PlanEdit.BlockEdit -> program.allowsBlock(edit)
            is PlanEdit.Batch, is PlanEdit.Reorder, is PlanEdit.SetProgramName -> true
        }

    private fun Program.allowsPhase(edit: PlanEdit.PhaseEdit): Boolean =
        when (edit) {
            is PlanEdit.InsertPhase -> {
                canAddPhase(this)
            }

            is PlanEdit.DeletePhase -> {
                canRemovePhase(this)
            }

            is PlanEdit.SetPhaseLength -> {
                allowsLength(edit.phaseId, edit.length)
            }

            is PlanEdit.SetPhaseGap -> {
                edit.gapDays in GAP_DAYS && phases.any { it.id == edit.phaseId && it.length != PhaseLength.Forever }
            }

            is PlanEdit.RestorePhase, is PlanEdit.SetPhaseName -> {
                true
            }
        }

    private fun Program.allowsDay(edit: PlanEdit.DayEdit): Boolean =
        when (edit) {
            is PlanEdit.InsertDay -> phases.any { it.id == edit.phaseId && canAddDay(it) }
            is PlanEdit.DeleteDay -> phaseOfDay(edit.dayId)?.let(::canRemoveDay) == true
            is PlanEdit.MakeRest -> day(edit.dayId)?.rest == false
            is PlanEdit.MakeTraining -> day(edit.dayId)?.rest == true
            is PlanEdit.RestoreDay, is PlanEdit.EndRest -> true
        }

    private fun Program.allowsSession(edit: PlanEdit.SessionEdit): Boolean =
        when (edit) {
            is PlanEdit.InsertSession -> day(edit.dayId)?.let { !it.rest && canAddSession(it) } == true
            is PlanEdit.DeleteSession -> dayOfSession(edit.sessionId)?.let(::canRemoveSession) == true
            is PlanEdit.SetSessionTime -> edit.minutes?.let { it in TIME_OF_DAY_MINUTES } != false
            is PlanEdit.RestoreSession, is PlanEdit.SetSessionName -> true
        }

    private fun Program.allowsBlock(edit: PlanEdit.BlockEdit): Boolean =
        when (edit) {
            is PlanEdit.InsertBlock -> {
                session(edit.sessionId)?.let(::canAddBlock) == true
            }

            is PlanEdit.DeleteBlock -> {
                block(edit.blockId) != null
            }

            is PlanEdit.SwapExercise -> {
                block(edit.blockId) != null
            }

            is PlanEdit.ResizeSets -> {
                val fewest = if (edit.kind == SetKind.Known.WORKING) 1 else 0
                block(edit.blockId)?.let { edit.sets.size in fewest..maxSets(it, edit.kind) } == true
            }

            is PlanEdit.RestoreBlock, is PlanEdit.SetTargets, is PlanEdit.SetCustomised, is PlanEdit.SetNotes -> {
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
