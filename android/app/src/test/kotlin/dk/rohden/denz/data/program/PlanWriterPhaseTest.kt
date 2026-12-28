package dk.rohden.denz.data.program

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanCopier
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.ids
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.plannedPhase
import dk.rohden.denz.testing.programRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Changes to a program's phases, read back from storage. */
@RunWith(RobolectricTestRunner::class)
class PlanWriterPhaseTest {
    private val data = MasterDataFixture()

    private val base = plannedPhase("base", "Base", days = 7)
    private val build = plannedPhase("build", "Build", PhaseLength.Repeat(3), days = 2)

    @Before
    fun program() {
        data.insert(programRow("p", "Strength"))
        assertThat(write(PlanEdit.InsertPhase(base, 0))).isTrue()
        assertThat(write(PlanEdit.InsertPhase(build, 1))).isTrue()
    }

    @After
    fun close() = data.close()

    private fun write(edit: PlanEdit) = runBlocking { data.planWriter.write("p", edit).await() }

    private fun tree(): Program = checkNotNull(runBlocking { data.programRepository.observeTree("p").first() })

    private fun phases(): List<Phase> = tree().phases

    // As the tree shows stored rows, which knows no exercise here and so no effective cooldown of its own.
    private fun Phase.asRead() =
        copy(
            days =
                days.map { day ->
                    day.copy(
                        sessions =
                            day.sessions.map { session ->
                                session.copy(
                                    blocks =
                                        session.blocks.map { block ->
                                            block.copy(
                                                sets =
                                                    block.sets.map {
                                                        it.copy(effectiveCooldownSeconds = it.cooldownSeconds)
                                                    },
                                            )
                                        },
                                )
                            },
                    )
                },
        )

    private fun storedSet(id: String) =
        runBlocking(Dispatchers.IO) {
            data.database
                .planDao()
                .findSetsIncludingDeleted("p")
                .single { it.id == id }
        }

    private fun deletedIds(): Set<String> =
        runBlocking(Dispatchers.IO) {
            val dao = data.database.planDao()
            val rows =
                dao.findPhasesIncludingDeleted("p") + dao.findDaysIncludingDeleted("p") +
                    dao.findSessionsIncludingDeleted("p") + dao.findBlocksIncludingDeleted("p") +
                    dao.findSetsIncludingDeleted("p")
            rows.filter { it.deletedAt != null }.mapTo(mutableSetOf()) { it.id }
        }

    @Test
    fun anInsertedPhaseIsStoredWithEverythingInIt() {
        assertThat(phases()).containsExactly(base.asRead(), build.asRead())
    }

    @Test
    fun aDuplicateIsADeepCopyStoredAfterItsSource() {
        var ids = 0
        val copy = PlanCopier.copy(base) { "copy${ids++}" }.copy(name = "Base (copy)")

        assertThat(write(PlanEdit.InsertPhase(copy, 1))).isTrue()

        assertThat(phases().map { it.name }).containsExactly("Base", "Base (copy)", "Build")
        assertThat(phases()[1]).isEqualTo(copy.asRead())
        assertThat(phases()[1].days.size).isEqualTo(7)
    }

    @Test
    fun deletingTombstonesThePhaseWithEverythingInItAndNothingElse() {
        assertThat(write(PlanEdit.DeletePhase("base"))).isTrue()

        assertThat(deletedIds()).isEqualTo(base.ids())
        assertThat(phases()).containsExactly(build.asRead())
    }

    @Test
    fun undoRestoresExactlyWhatTheDeleteTombstoned() {
        // Deleted before the phase was, so it stays deleted.
        data.database.openHelper.writableDatabase
            .execSQL("UPDATE program_set SET deleted_at = 1 WHERE id = 'base-d1-s-b-w'")
        val before = tree()
        val delete = PlanEdit.DeletePhase("base")
        val undo = delete.inverse(before)
        assertThat(write(delete)).isTrue()

        assertThat(write(undo)).isTrue()

        assertThat(tree()).isEqualTo(before)
        assertThat(deletedIds()).isEqualTo(setOf("base-d1-s-b-w"))
        assertThat(storedSet("base-d1-s-b-x").deletedAt).isNull()
        assertThat(storedSet("base-d1-s-b-w").deletedAt).isNotNull()
    }

    @Test
    fun theLastPhaseIsNotDeleted() {
        assertThat(write(PlanEdit.DeletePhase("base"))).isTrue()

        assertThat(write(PlanEdit.DeletePhase("build"))).isFalse()

        assertThat(phases()).containsExactly(build.asRead())
    }

    @Test
    fun nameLengthAndGapAreStoredPerFieldWithTheirChangeTimes() {
        assertThat(write(PlanEdit.SetPhaseName("base", "  Strength "))).isTrue()
        assertThat(write(PlanEdit.SetPhaseLength("base", PhaseLength.Repeat(4)))).isTrue()
        assertThat(write(PlanEdit.SetPhaseGap("base", 7))).isTrue()

        val stored =
            runBlocking(Dispatchers.IO) {
                data.database
                    .planDao()
                    .findPhasesIncludingDeleted("p")
                    .single { it.id == "base" }
            }
        assertThat(stored.name).isEqualTo("Strength")
        assertThat(stored.lengthKind).isEqualTo("repeat")
        assertThat(stored.repeatCount).isEqualTo(4)
        assertThat(stored.gapDays).isEqualTo(7)
        assertThat(stored.localRevision).isEqualTo(5L)
        assertThat(stored.positionChangedAt).isEqualTo(NOW)
        assertThat(stored.gapDaysChangedAt).isEqualTo(NOW.plusMillis(1))
        assertThat(phases().first().days).isEqualTo(base.asRead().days)
    }

    @Test
    fun aReorderRenumbersOnlyThePhasesThatMoved() {
        assertThat(write(PlanEdit.Reorder("p", listOf("build", "base")))).isTrue()

        assertThat(phases().map { it.name }).containsExactly("Build", "Base")
        assertThat(
            runBlocking(Dispatchers.IO) {
                data.database
                    .planDao()
                    .findPhasesIncludingDeleted("p")
                    .sortedBy { it.id }
                    .map { it.position }
            },
        ).containsExactly(1, 0)
    }

    @Test
    fun aBatchThatCannotBeStoredInFullStoresNothing() {
        val before = tree()
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_gap BEFORE UPDATE OF gap_days ON program_phase WHEN new.gap_days = 7 " +
                "BEGIN SELECT RAISE(ABORT, 'full'); END",
        )

        val stored =
            write(
                PlanEdit.Batch(
                    listOf(
                        PlanEdit.InsertPhase(plannedPhase("peak", "Peak"), 2),
                        PlanEdit.SetPhaseGap("base", 7),
                    ),
                ),
            )

        assertThat(stored).isFalse()
        assertThat(tree()).isEqualTo(before)
    }

    @Test
    fun aGapOutsideTheRangeIsNotStored() {
        listOf(-1, 91).forEach { assertThat(write(PlanEdit.SetPhaseGap("base", it))).isFalse() }

        assertThat(phases().first().gapDays).isEqualTo(0)
    }
}
