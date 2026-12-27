package dk.rohden.denz.data.program

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.ids
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.plannedDay
import dk.rohden.denz.testing.plannedPhase
import dk.rohden.denz.testing.plannedSession
import dk.rohden.denz.testing.programRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Changes to a phase's days and their sessions, read back from storage. */
@RunWith(RobolectricTestRunner::class)
class PlanWriterDayTest {
    private val data = MasterDataFixture()
    private val base = plannedPhase("base", days = 3)

    @Before
    fun program() {
        data.insert(programRow("p", "Strength"))
        assertThat(write(PlanEdit.InsertPhase(base, 0))).isTrue()
    }

    @After
    fun close() = data.close()

    private fun write(edit: PlanEdit) = runBlocking { data.planWriter.write("p", edit).await() }

    private fun tree(): Program = checkNotNull(runBlocking { data.programRepository.observeTree("p").first() })

    private fun days(): List<Day> = tree().phases.single().days

    private fun dayIds() = days().map { it.id }

    private fun sessionIds(day: Int) = days()[day].sessions.map { it.id }

    private fun deletedIds(): Set<String> =
        runBlocking(Dispatchers.IO) {
            val dao = data.database.planDao()
            val rows =
                dao.findDaysIncludingDeleted("p") + dao.findSessionsIncludingDeleted("p") +
                    dao.findBlocksIncludingDeleted("p") + dao.findSetsIncludingDeleted("p")
            rows.filter { it.deletedAt != null }.mapTo(mutableSetOf()) { it.id }
        }

    private fun positions() =
        runBlocking(Dispatchers.IO) {
            data.database
                .planDao()
                .findDaysIncludingDeleted("p")
                .filter { it.deletedAt == null }
                .sortedBy { it.id }
                .map { it.position }
        }

    private fun apply(edit: PlanEdit) {
        val expected = edit.apply(tree())
        assertThat(write(edit)).isTrue()
        assertThat(dayIds()).isEqualTo(
            expected.phases
                .single()
                .days
                .map { it.id },
        )
    }

    // What the edit does is taken back exactly by its inverse.
    private fun undone(edit: PlanEdit) {
        val before = tree()
        val undo = edit.inverse(before)
        assertThat(write(edit)).isTrue()
        assertThat(write(undo)).isTrue()
        assertThat(tree()).isEqualTo(before)
    }

    @Test
    fun aDayIsInsertedWhereItIsAddedWithTheLaterOnesAfterIt() {
        apply(PlanEdit.InsertDay("base", plannedDay("new"), 1))

        assertThat(dayIds()).containsExactly("base-d1", "new", "base-d2", "base-d3")
        assertThat(
            days()[1]
                .sessions
                .single()
                .blocks.size,
        ).isEqualTo(1)
    }

    @Test
    fun aReorderRenumbersTheDays() {
        apply(PlanEdit.Reorder("base", listOf("base-d3", "base-d1", "base-d2")))

        assertThat(positions()).containsExactly(1, 2, 0)
        undone(PlanEdit.Reorder("base", listOf("base-d2", "base-d3", "base-d1")))
    }

    @Test
    fun deletingADayTombstonesItWithEverythingInItAndUndoRestoresExactlyThat() {
        val gone = days()[1]
        assertThat(write(PlanEdit.DeleteDay("base-d2"))).isTrue()
        assertThat(deletedIds()).isEqualTo(gone.ids())
        assertThat(write(PlanEdit.RestoreDay("base", gone, 1))).isTrue()
        assertThat(deletedIds()).isEmpty()

        undone(PlanEdit.DeleteDay("base-d2"))
    }

    @Test
    fun theLastDayOfAPhaseIsNotDeleted() {
        assertThat(write(PlanEdit.DeleteDay("base-d1"))).isTrue()
        assertThat(write(PlanEdit.DeleteDay("base-d2"))).isTrue()

        assertThat(write(PlanEdit.DeleteDay("base-d3"))).isFalse()

        assertThat(dayIds()).containsExactly("base-d3")
    }

    @Test
    fun aRestDayHasItsSessionsTombstonedAndUndoBringsThemBack() {
        val sessions = days()[1].sessions

        assertThat(write(PlanEdit.MakeRest("base-d2"))).isTrue()

        assertThat(days()[1].rest).isTrue()
        assertThat(days()[1].sessions).isEmpty()
        assertThat(deletedIds()).isEqualTo(sessions.flatMap { it.ids() }.toSet())
        assertThat(write(PlanEdit.EndRest("base-d2", sessions))).isTrue()
        assertThat(deletedIds()).isEmpty()
        undone(PlanEdit.MakeRest("base-d2"))
    }

    @Test
    fun aRestDayThatBecomesATrainingDayGetsTheSession() {
        assertThat(write(PlanEdit.MakeRest("base-d1"))).isTrue()

        assertThat(write(PlanEdit.MakeTraining("base-d1", plannedSession("new")))).isTrue()

        assertThat(days()[0].rest).isFalse()
        assertThat(sessionIds(0)).containsExactly("new")
    }

    @Test
    fun aRestDayThatCannotBeStoredKeepsItsSessions() {
        val before = tree()
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_rest BEFORE UPDATE OF rest ON program_day BEGIN SELECT RAISE(ABORT, 'full'); END",
        )

        assertThat(write(PlanEdit.MakeRest("base-d2"))).isFalse()

        assertThat(tree()).isEqualTo(before)
        assertThat(deletedIds()).isEmpty()
    }

    @Test
    fun sessionsAreInsertedUpToFivePerDay() {
        (2..5).forEach { assertThat(write(PlanEdit.InsertSession("base-d1", plannedSession("s$it"), it - 1))).isTrue() }

        assertThat(write(PlanEdit.InsertSession("base-d1", plannedSession("s6"), 5))).isFalse()

        assertThat(sessionIds(0)).containsExactly("base-d1-s", "s2", "s3", "s4", "s5")
    }

    @Test
    fun theOnlySessionIsNotDeletedAndAnotherIsRestoredWithItsBlocks() {
        assertThat(write(PlanEdit.DeleteSession("base-d1-s"))).isFalse()
        assertThat(write(PlanEdit.InsertSession("base-d1", plannedSession("run"), 1))).isTrue()

        undone(PlanEdit.DeleteSession("base-d1-s"))
        undone(PlanEdit.Reorder("base-d1", listOf("run", "base-d1-s")))
    }

    @Test
    fun aSessionNameAndTimeAreStoredAndCleared() {
        assertThat(write(PlanEdit.SetSessionName("base-d1-s", "  Run "))).isTrue()
        assertThat(write(PlanEdit.SetSessionTime("base-d1-s", 1_110))).isTrue()

        val session = days()[0].sessions.single()
        assertThat(session.name).isEqualTo("Run")
        assertThat(session.timeOfDayMinutes).isEqualTo(1_110)

        assertThat(write(PlanEdit.SetSessionTime("base-d1-s", null))).isTrue()
        assertThat(write(PlanEdit.SetSessionTime("base-d1-s", 1_440))).isFalse()

        assertThat(days()[0].sessions.single().timeOfDayMinutes).isEqualTo(null)
    }
}
