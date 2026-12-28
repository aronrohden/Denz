package dk.rohden.denz.data.program

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.sync.isDirty
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.plannedPhase
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The program tables through their writer and reader. */
@RunWith(RobolectricTestRunner::class)
class PlanWriterTest {
    private val data = MasterDataFixture()

    @After
    fun close() = data.close()

    private fun create(name: String) = runBlocking { data.planWriter.createBlank(name).await() }

    private fun write(
        programId: String,
        edit: PlanEdit,
    ) = runBlocking { data.planWriter.write(programId, edit).await() }

    private fun tree(programId: String): Program? =
        runBlocking { data.programRepository.observeTree(programId).first() }

    private fun summaries() = runBlocking { data.programRepository.observeSummaries().first() }

    @Test
    fun aBlankProgramIsADraftWithOnePhaseOneDayAndOneEmptySession() {
        val id = checkNotNull(create("  My split "))

        val program = checkNotNull(tree(id))
        assertThat(program.name).isEqualTo("My split")
        assertThat(program.lifecycle).isEqualTo(Lifecycle.Known.DRAFT)
        assertThat(program.creditName).isNull()
        assertThat(program.defaultKey).isNull()
        val phase = program.phases.single()
        assertThat(phase.name).isNull()
        assertThat(phase.length).isEqualTo(PhaseLength.Once)
        assertThat(phase.gapDays).isEqualTo(0)
        val day = phase.days.single()
        assertThat(day.rest).isFalse()
        val session = day.sessions.single()
        assertThat(session.name).isNull()
        assertThat(session.timeOfDayMinutes).isNull()
        assertThat(session.blocks).isEmpty()

        val stored = checkNotNull(data.programRow(id))
        assertThat(stored.isDirty()).isTrue()
        assertThat(stored.createdAt).isEqualTo(NOW)
        assertThat(stored.nameChangedAt).isEqualTo(NOW)
    }

    @Test
    fun anInvalidNameCreatesNothing() {
        listOf("", "   ", "Push\nPull", "a".repeat(61)).forEach {
            assertThat(create(it), it).isNull()
        }

        assertThat(summaries()).isEmpty()
    }

    @Test
    fun aNewNameIsStoredAndMarkedAsChanged() {
        data.insert(programRow("p", "Old").copy(syncedRevision = 1))

        assertThat(write("p", PlanEdit.SetProgramName("New"))).isTrue()

        val stored = checkNotNull(data.programRow("p"))
        assertThat(stored.name).isEqualTo("New")
        assertThat(stored.localRevision).isEqualTo(2L)
        assertThat(stored.isDirty()).isTrue()
    }

    @Test
    fun theSameNameAgainChangesNothing() {
        data.insert(programRow("p", "Same"))

        assertThat(write("p", PlanEdit.SetProgramName("Same"))).isTrue()

        assertThat(checkNotNull(data.programRow("p")).localRevision).isEqualTo(1L)
    }

    @Test
    fun anInvalidNameIsNotStored() {
        data.insert(programRow("p", "Old"))

        assertThat(write("p", PlanEdit.SetProgramName("Line\nbreak"))).isFalse()
        assertThat(write("p", PlanEdit.SetProgramName("  "))).isFalse()

        assertThat(data.programRow("p")).isEqualTo(programRow("p", "Old"))
    }

    @Test
    fun aCatalogueOrDeletedOrMissingProgramIsNotWritten() {
        val template = programRow("template", "Starter").copy(defaultKey = "program.starter")
        val deleted = programRow("deleted", "Gone").copy(deletedAt = NOW)
        data.insert(template)
        data.insert(deleted)

        listOf("template", "deleted", "missing").forEach {
            assertThat(write(it, PlanEdit.SetProgramName("Mine")), it).isFalse()
        }

        assertThat(data.programRow("template")).isEqualTo(template)
        assertThat(data.programRow("deleted")).isEqualTo(deleted)
        assertThat(data.programRow("missing")).isNull()
    }

    @Test
    fun aRejectedWriteLeavesNothingBehind() {
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_sessions BEFORE INSERT ON program_session " +
                "BEGIN SELECT RAISE(ABORT, 'full'); END",
        )

        assertThat(create("My split")).isNull()

        assertThat(summaries()).isEmpty()
    }

    @Test
    fun theStructureIsKeptInOrder() {
        data.insert(programRow("p", "Strength"))
        data.insertPhases(phaseRow("peak", "p", 1, "Peak"), phaseRow("base", "p", 0, "Base"))
        data.insertDays(
            dayRow("d3", "p", "base", 2),
            dayRow("d1", "p", "base", 0),
            dayRow("d2", "p", "base", 1, rest = true),
        )
        data.insertSessions(
            sessionRow("s3", "p", "d3", name = "Pull"),
            sessionRow("s1", "p", "d1", name = "Push"),
        )

        val phases = checkNotNull(tree("p")).phases

        assertThat(phases.map { it.name }).containsExactly("Base", "Peak")
        val days = phases.first().days
        assertThat(days.map { it.rest }).containsExactly(false, true, false)
        assertThat(days.map { day -> day.sessions.map { it.name } })
            .containsExactly(listOf("Push"), emptyList<String?>(), listOf("Pull"))
    }

    @Test
    fun deletedRowsAreNotRead() {
        val id = checkNotNull(create("Split"))
        data.database.openHelper.writableDatabase
            .execSQL("UPDATE program_session SET deleted_at = 1")

        assertThat(
            checkNotNull(tree(id))
                .phases
                .single()
                .days
                .single()
                .sessions,
        ).isEmpty()
    }

    @Test
    fun aBlockReadsItsExercisesLiveOptions() {
        data.seed()
        data.addChestExercise("press", "Press")
        data.insert(programRow("p", "Split"))
        data.insertPhases(phaseRow("phase", "p"))
        data.insertDays(dayRow("day", "p", "phase"))
        data.insertSessions(sessionRow("session", "p", "day"))
        data.insertBlocks(blockRow("block", "p", "session", "press"))

        val block =
            checkNotNull(tree("p"))
                .phases
                .single()
                .days
                .single()
                .sessions
                .single()
                .blocks
                .single()

        assertThat(block.exercise).isNotNull()
        assertThat(block.effectiveOptionId).isEqualTo("press-option")
    }

    @Test
    fun theTreeFollowsWhatIsStored() =
        runTest {
            val id = checkNotNull(create("Split"))

            data.programRepository.observeTree(id).test {
                assertThat(awaitItem()?.name).isEqualTo("Split")
                data.planWriter.write(id, PlanEdit.SetProgramName("Renamed")).await()
                assertThat(awaitItem()?.name).isEqualTo("Renamed")
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun theSummariesCountThePhasesAndDaysOfTheUsersOwnPrograms() {
        data.insert(programRow("template", "Starter").copy(defaultKey = "program.starter"))
        data.insert(programRow("deleted", "Gone").copy(deletedAt = NOW))
        data.insert(programRow("p", "Two phases", "active"))
        data.insertPhases(phaseRow("a", "p"), phaseRow("b", "p", 1), phaseRow("gone", "p", 2).copy(deletedAt = NOW))
        data.insertDays(
            dayRow("d1", "p", "a"),
            dayRow("d2", "p", "b"),
            dayRow("d3", "p", "b", 1).copy(deletedAt = NOW),
            dayRow("d4", "p", "gone"),
        )

        assertThat(summaries())
            .containsExactly(ProgramSummary("p", "Two phases", Lifecycle.Known.ACTIVE, phases = 2, days = 2))
    }

    @Test
    fun aWriteToSeveralTablesIsReadAsAWholeAndAtItsRevision() =
        runTest {
            val id = checkNotNull(create("Split"))

            data.programRepository.observePlan(id).test {
                val before = awaitItem()
                assertThat(data.planWriter.write(id, PlanEdit.InsertPhase(plannedPhase("new"), 1)).await()).isTrue()
                var snapshot = awaitItem()
                while (snapshot.revision < data.planWriter.revision) snapshot = awaitItem()

                assertThat(snapshot.revision > before.revision).isTrue()
                val added = checkNotNull(snapshot.program).phases.single { it.id == "new" }
                val session =
                    added.days
                        .single()
                        .sessions
                        .single()
                assertThat(
                    session.blocks
                        .single()
                        .sets.size,
                ).isEqualTo(2)
                cancelAndIgnoreRemainingEvents()
            }
        }
}
