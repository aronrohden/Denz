package dk.rohden.denz.programs.ui

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Program
import org.junit.Test

class PlanOverlayTest {
    private fun program(name: String) = Program("p", name, Lifecycle.Known.DRAFT, null, null, emptyList())

    private fun rename(name: String) = PlanEdit.SetProgramName(name)

    private fun sentRename(
        overlay: PlanOverlay,
        name: String,
    ): PlanOverlay {
        val typed = overlay.typed(rename(name))
        return typed.sent(checkNotNull(typed.unsent).sequence)
    }

    @Test
    fun anEditShowsAtOnce() {
        val overlay = PlanOverlay().rebased(program("Old")).typed(rename("New"))

        assertThat(overlay.shown?.name).isEqualTo("New")
    }

    @Test
    fun aNewerValueReplacesOneThatWasNotSent() {
        val overlay = PlanOverlay().rebased(program("Old")).typed(rename("N")).typed(rename("Ne"))

        assertThat(overlay.pending.map { it.edit }).isEqualTo(listOf(rename("Ne")))
    }

    @Test
    fun theShownValueNeverGoesBackWhileWritesArrive() {
        val first = sentRename(PlanOverlay().rebased(program("Old")), "First")
        val both = sentRename(first, "Second")

        val afterFirstTree = both.rebased(program("First"))
        val committed = afterFirstTree.committed(1)
        val rebased = committed.rebased(program("First"))

        listOf(afterFirstTree, committed, rebased).forEach { assertThat(it.shown?.name).isEqualTo("Second") }
        assertThat(
            rebased
                .committed(2)
                .rebased(program("Second"))
                .pending,
        ).isEmpty()
    }

    @Test
    fun aWriteThatIsAlreadyShownLeavesAtOnce() {
        val overlay = sentRename(PlanOverlay().rebased(program("Old")), "New").rebased(program("New"))

        assertThat(overlay.committed(1).pending).isEmpty()
    }

    @Test
    fun anUnchangingWriteKeepsTheEarlierOnesThatStorageDoesNotShowYet() {
        val renamed = sentRename(PlanOverlay().rebased(program("Old")), "New")
        val unchanging = renamed.typed(PlanEdit.SetNotes("b", "Slow"))
        val both = unchanging.sent(2)

        val committed = both.committed(1).committed(2)

        assertThat(committed.shown?.name).isEqualTo("New")
    }

    @Test
    fun aDroppedEditShowsTheStoredValueAgain() {
        val overlay = sentRename(PlanOverlay().rebased(program("Old")), "New")

        assertThat(overlay.dropped(1).shown?.name).isEqualTo("Old")
    }

    @Test
    fun anInvalidValueKeepsOnlyWhatWasSent() {
        val sent = sentRename(PlanOverlay().rebased(program("Old")), "Sent")

        val overlay = sent.typed(rename("Waiting")).typed(null)

        assertThat(overlay.shown?.name).isEqualTo("Sent")
        assertThat(overlay.unsent).isNull()
    }
}
