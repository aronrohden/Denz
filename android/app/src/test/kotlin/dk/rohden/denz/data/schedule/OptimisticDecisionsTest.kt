package dk.rohden.denz.data.schedule

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.schedule.Decision
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class OptimisticDecisionsTest {
    private val decision: Decision =
        Decision.SkipPhase("skip", Instant.EPOCH, "base", LocalDate.of(2026, 12, 20))
    private val storedRow = decision.toEntity("strength", "run")
    private val tombstonedRow = storedRow.copy(deletedAt = Instant.EPOCH)
    private val overlay = OptimisticDecisions()

    @Test
    fun committedChangeStaysUntilEveryReaderHasReadItsRows() {
        val current = overlay.openReader()
        val behind = overlay.openReader()
        val id = overlay.add("run", listOf(decision), emptySet())
        overlay.finish(id, committed = true)

        read(current, storedRow)

        assertThat(shownTo()).isEqualTo(listOf(decision))

        read(behind, storedRow)

        assertThat(overlay.pending.value).isEmpty()
    }

    @Test
    fun closedReaderNoLongerHoldsACommittedChange() {
        val current = overlay.openReader()
        val closed = overlay.openReader()
        val id = overlay.add("run", listOf(decision), emptySet())
        overlay.finish(id, committed = true)
        overlay.closeReader(closed)

        read(current, storedRow)

        assertThat(overlay.pending.value).isEmpty()
    }

    @Test
    fun undoneChangeIsNotBroughtBackForAReaderThatReadsItsTombstone() {
        val current = overlay.openReader()
        overlay.openReader()
        val added = overlay.add("run", listOf(decision), emptySet())
        val undone = overlay.add("run", emptyList(), setOf(decision.id))
        overlay.finish(added, committed = true)
        overlay.finish(undone, committed = true)

        read(current, tombstonedRow)

        assertThat(shownTo(tombstonedRow)).isEmpty()
    }

    @Test
    fun tombstoneIsKeptForAReaderThatHasNotReadTheDecisionYet() {
        val behind = overlay.openReader()
        val added = overlay.add("run", listOf(decision), emptySet())
        val undone = overlay.add("run", emptyList(), setOf(decision.id))
        overlay.finish(added, committed = true)
        overlay.finish(undone, committed = true)

        read(behind)

        assertThat(shownTo()).isEmpty()
        assertThat(overlay.pending.value.map { it.id }).isEqualTo(listOf(added, undone))
    }

    @Test
    fun committedChangesOfARunThatStoppedBeingActiveAreDropped() {
        overlay.openReader()
        val ended = overlay.add("ended", listOf(decision), emptySet())
        val active = overlay.add("run", listOf(decision), emptySet())
        val writing = overlay.add("ended", listOf(decision), emptySet())
        overlay.finish(ended, committed = true)
        overlay.finish(active, committed = true)

        overlay.dropInactive(overlay.pending.value, setOf("run"))

        assertThat(overlay.pending.value.map { it.id }).isEqualTo(listOf(active, writing))
    }

    private fun read(
        reader: OptimisticDecisions.Reader,
        vararg rows: ScheduleDecisionEntity,
    ) = overlay.acknowledge(reader, overlay.pending.value, mapOf("run" to rows.toList()))

    private fun shownTo(vararg rows: ScheduleDecisionEntity) =
        decisionsWithOverlay(rows.toList(), overlay.pending.value)
}
