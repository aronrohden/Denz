package dk.rohden.denz.domain.recovery

import dk.rohden.denz.domain.program.PlanEdit

/** Plan changes that can alter the sequence's muscles or timing and therefore need a Refuse check. */
object RecoveryEditPolicy {
    fun requiresCheck(edit: PlanEdit): Boolean =
        when (edit) {
            is PlanEdit.Batch -> edit.edits.any(::requiresCheck)

            is PlanEdit.InsertPhase,
            is PlanEdit.DeletePhase,
            is PlanEdit.RestorePhase,
            is PlanEdit.SetPhaseLength,
            is PlanEdit.SetPhaseGap,
            is PlanEdit.InsertDay,
            is PlanEdit.DeleteDay,
            is PlanEdit.RestoreDay,
            is PlanEdit.MakeRest,
            is PlanEdit.EndRest,
            is PlanEdit.MakeTraining,
            is PlanEdit.InsertSession,
            is PlanEdit.DeleteSession,
            is PlanEdit.RestoreSession,
            is PlanEdit.SetSessionTime,
            is PlanEdit.InsertBlock,
            is PlanEdit.DeleteBlock,
            is PlanEdit.RestoreBlock,
            is PlanEdit.SwapExercise,
            is PlanEdit.Reorder,
            -> true

            is PlanEdit.SetProgramName,
            is PlanEdit.SetPhaseName,
            is PlanEdit.SetSessionName,
            is PlanEdit.ResizeSets,
            is PlanEdit.SetTargets,
            is PlanEdit.SetCustomised,
            is PlanEdit.SetNotes,
            -> false
        }
}
