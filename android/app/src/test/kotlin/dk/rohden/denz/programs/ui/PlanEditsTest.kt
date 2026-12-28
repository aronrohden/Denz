package dk.rohden.denz.programs.ui

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.data.program.DeletedProgram
import dk.rohden.denz.data.program.LifecycleChange
import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.recovery.ui.RecoveryConflictDetail
import dk.rohden.denz.recovery.ui.RefusalUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlanEditsTest {
    @Test
    fun aGateResultIsDiscardedAndRecheckedAfterAWaitingEditIsFlushed() =
        runTest {
            val editing = RecordingEditing()
            val gateEntered = CompletableDeferred<Unit>()
            val finishFirstGate = CompletableDeferred<Unit>()
            val checkedNames = mutableListOf<String>()
            val planEdits =
                PlanEdits(
                    programId = "program",
                    editing = editing,
                    scope = this,
                    onWritten = {},
                    onRejected = {},
                    refusalFor = { before, _, promptId ->
                        checkedNames += before.name
                        if (checkedNames.size == 1) {
                            gateEntered.complete(Unit)
                            finishFirstGate.await()
                            refusal(promptId)
                        } else {
                            null
                        }
                    },
                )
            planEdits.rebase(program(), revision = 0)
            planEdits.typed("name", PlanEdit.SetProgramName("Typed"))

            planEdits.change(PlanEdit.SetSessionTime("session", 7 * 60))
            gateEntered.await()
            planEdits.typed("name", PlanEdit.SetProgramName("Latest"))
            finishFirstGate.complete(Unit)
            advanceUntilIdle()

            assertThat(checkedNames).containsExactly("Typed", "Latest")
            assertThat(planEdits.state.value.refusal).isEqualTo(null)
            assertThat(planEdits.shown?.name).isEqualTo("Latest")
            assertThat(editing.writes.map { it::class }).containsExactly(
                PlanEdit.SetProgramName::class,
                PlanEdit.SetProgramName::class,
                PlanEdit.SetSessionTime::class,
            )
        }

    @Test
    fun performQueuesItsWriteAfterFlushingTheLatestTypedEdit() =
        runTest {
            val editing = RecordingEditing()
            val planEdits = PlanEdits("program", editing, this, onWritten = {}, onRejected = {})
            planEdits.rebase(program(), revision = 0)
            planEdits.typed("name", PlanEdit.SetProgramName("Latest"))

            planEdits.perform { editing.change("program", LifecycleChange.START) }
            advanceUntilIdle()

            assertThat(editing.calls).containsExactly("write:SetProgramName", "change:START")
        }

    private fun refusal(id: Long) = RefusalUiState(id, conflict(), RecoveryMode.REFUSE)

    private fun conflict() =
        RecoveryConflictDetail(
            muscleId = "chest",
            muscleName = "Chest",
            earlierSessionId = "earlier",
            earlierSessionName = null,
            earlierSessionNumber = 1,
            earlierDayNumber = 1,
            earlierPhaseName = null,
            earlierPhaseNumber = 1,
            laterSessionId = "later",
            laterSessionName = null,
            laterSessionNumber = 1,
            laterDayId = "day",
            laterDayNumber = 2,
            laterPhaseId = "phase",
            laterPhaseName = null,
            laterPhaseNumber = 1,
            laterPhaseDayCount = 2,
            elapsedHours = 24,
            requiredHours = 48,
            previousRepetition = false,
            previousPhase = false,
        )

    private fun program() =
        Program(
            id = "program",
            name = "Original",
            lifecycle = Lifecycle.Known.DRAFT,
            creditName = null,
            defaultKey = null,
            phases =
                listOf(
                    Phase(
                        "phase",
                        null,
                        PhaseLength.Once,
                        0,
                        listOf(
                            Day("day", rest = false, sessions = listOf(Session("session", null, null, emptyList()))),
                        ),
                    ),
                ),
        )

    private class RecordingEditing : PlanEditing {
        override val revision: Long = 1
        val calls = mutableListOf<String>()
        val writes = mutableListOf<PlanEdit>()

        override fun createBlank(name: String): Deferred<String?> = error("Not used")

        override fun write(
            programId: String,
            edit: PlanEdit,
        ): Deferred<Boolean> {
            writes += edit
            calls += "write:${edit::class.simpleName}"
            return CompletableDeferred(true)
        }

        override fun change(
            programId: String,
            change: LifecycleChange,
        ): Deferred<Boolean> {
            calls += "change:$change"
            return CompletableDeferred(true)
        }

        override fun copy(
            programId: String,
            start: Boolean,
        ): Deferred<String?> = error("Not used")

        override fun delete(programId: String): Deferred<DeletedProgram?> = error("Not used")

        override fun restore(deleted: DeletedProgram): Deferred<Boolean> = error("Not used")
    }
}
