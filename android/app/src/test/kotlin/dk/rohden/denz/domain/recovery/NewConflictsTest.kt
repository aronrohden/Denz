package dk.rohden.denz.domain.recovery

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanEdit
import org.junit.Test

class NewConflictsTest {
    private val original = conflict("first", "second", elapsed = 24)

    @Test
    fun shorterExistingConflictIsNotNew() {
        val shorter = original.copy(elapsedMinutes = 12)

        assertThat(NewConflicts.between(RecoveryReport(listOf(original)), RecoveryReport(listOf(shorter))))
            .isEmpty()
    }

    @Test
    fun duplicateKeysAreReturnedOnlyOnceButDuplicatedSessionsHaveNewKeys() {
        val duplicate = conflict("first-copy", "second-copy")
        val newConflicts =
            NewConflicts.between(
                RecoveryReport(listOf(original, original)),
                RecoveryReport(listOf(original, duplicate, duplicate)),
            )

        assertThat(newConflicts).containsExactly(duplicate)
    }

    @Test
    fun crossProgramFindingsDoNotParticipateInTheDiff() {
        val crossProgram = conflict("first", "second", kind = ConflictKind.CROSS_PROGRAM)

        assertThat(NewConflicts.between(RecoveryReport(), RecoveryReport(listOf(crossProgram)))).isEmpty()
    }

    @Test
    fun onlySequenceChangingEditsNeedTheCheck() {
        val gated =
            listOf(
                PlanEdit.InsertPhase(phase(), 0),
                PlanEdit.DeletePhase("phase"),
                PlanEdit.SetPhaseLength("phase", PhaseLength.Repeat(4)),
                PlanEdit.SetPhaseGap("phase", 2),
                PlanEdit.InsertDay("phase", day(), 0),
                PlanEdit.DeleteDay("day"),
                PlanEdit.MakeRest("day"),
                PlanEdit.MakeTraining("day", session("session")),
                PlanEdit.InsertSession("day", session("session"), 0),
                PlanEdit.DeleteSession("session"),
                PlanEdit.SetSessionTime("session", 420),
                PlanEdit.InsertBlock("session", block("block"), 0),
                PlanEdit.DeleteBlock("block"),
                PlanEdit.SwapExercise("block", "exercise", null, null, emptyList()),
                PlanEdit.Reorder("phase", listOf("day")),
                PlanEdit.Batch(listOf(PlanEdit.SetProgramName("Split"), PlanEdit.SetSessionTime("session", null))),
            )
        val skipped =
            listOf(
                PlanEdit.SetProgramName("Split"),
                PlanEdit.SetPhaseName("phase", "Base"),
                PlanEdit.SetSessionName("session", "Push"),
                PlanEdit.SetNotes("block", "Slow"),
                PlanEdit.SetTargets("block", dk.rohden.denz.domain.program.TargetField.REPS, emptyMap()),
            )

        assertThat(gated.filter(RecoveryEditPolicy::requiresCheck)).containsExactly(*gated.toTypedArray())
        assertThat(skipped.filter(RecoveryEditPolicy::requiresCheck)).isEmpty()
    }

    private fun conflict(
        earlier: String,
        later: String,
        elapsed: Int = 24,
        kind: ConflictKind = ConflictKind.IN_PHASE,
    ) = RecoveryConflict(
        ConflictKey("chest", earlier, later, kind),
        "chest",
        earlier,
        later,
        elapsed * 60,
        48 * 60,
    )

    private fun phase() =
        dk.rohden.denz.domain.program
            .Phase("phase", null, PhaseLength.Once, 0, listOf(day()))

    private fun day() =
        dk.rohden.denz.domain.program
            .Day("day", false, listOf(session("session")))

    private fun session(id: String) =
        dk.rohden.denz.domain.program
            .Session(id, null, null, listOf(block("block")))

    private fun block(id: String) =
        dk.rohden.denz.domain.program
            .Block(id, "exercise", null, null, null, null, false, emptyList())
}
