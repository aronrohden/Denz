package dk.rohden.denz.data.program

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.schedule.ProgramRunEntity
import dk.rohden.denz.data.schedule.ScheduleWriter
import dk.rohden.denz.data.schedule.toDecisionOrNull
import dk.rohden.denz.data.sync.isDirty
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.ids
import dk.rohden.denz.domain.schedule.Decision
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ScheduleIntentPlan
import dk.rohden.denz.domain.schedule.ScheduleInverse
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.insertPlanned
import dk.rohden.denz.testing.programRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Starting, restarting, completing, copying and deleting whole programs. */
@RunWith(RobolectricTestRunner::class)
class ProgramOperationsTest {
    private val data = MasterDataFixture()
    private val writer = data.planWriter

    @After
    fun close() = data.close()

    private fun tree(programId: String): Program? =
        runBlocking { data.programRepository.observeTree(programId).first() }

    private fun summaries() = runBlocking { data.programRepository.observeSummaries().first() }

    private fun lifecycle(id: String) = checkNotNull(data.programRow(id)).lifecycle

    private fun copy(
        id: String,
        start: Boolean = false,
        startDay: LocalDate? = null,
    ) = runBlocking { writer.copy(id, start, startDay).await() }

    private fun delete(id: String) = runBlocking { writer.delete(id).await() }

    private fun restore(deleted: DeletedProgram) = runBlocking { writer.restore(deleted).await() }

    private fun write(
        id: String,
        edit: PlanEdit,
    ) = runBlocking { writer.write(id, edit).await() }

    private fun Program.allIds() = phases.flatMapTo(mutableSetOf()) { it.ids() }

    private fun Program.firstDay() = phases.first().days.first()

    private fun liveRows() =
        runBlocking {
            val rows = data.database.planDao().rows("strength")
            rows.withLiveOnly().ids
        }

    private fun PlanEntities.withLiveOnly() =
        only(
            listOf(phases, days, sessions, blocks, sets)
                .flatten()
                .filter { it.deletedAt == null }
                .mapTo(mutableSetOf()) { it.id },
        )

    @Test
    fun startMakesADraftActiveAndItIsListedAsActive() {
        data.insert(programRow("strength", "Strength"))

        assertThat(runBlocking { writer.start("strength").await() }).isTrue()

        val stored = checkNotNull(data.programRow("strength"))
        assertThat(stored.lifecycle).isEqualTo("active")
        assertThat(stored.isDirty()).isTrue()
        assertThat(summaries().single().lifecycle).isEqualTo(Lifecycle.Known.ACTIVE)
    }

    @Test
    fun chosenStartAndRestartDatesAreStoredInSeparateRunsAndTheLatestRunIsCurrent() {
        data.insert(programRow("strength", "Strength"))
        val firstStart = LocalDate.of(2026, 12, 21)
        val restart = LocalDate.of(2026, 12, 23)

        assertThat(runBlocking { writer.start("strength", firstStart).await() }).isTrue()
        assertThat(runBlocking { writer.complete("strength").await() }).isTrue()
        assertThat(runBlocking { writer.restart("strength", restart).await() }).isTrue()

        val runs = runBlocking { data.database.programRunDao().findLiveForProgram("strength") }
        assertThat(runs.map { LocalDate.ofEpochDay(it.startDay) }.toSet()).isEqualTo(setOf(restart, firstStart))
        val latest = runs.maxWith(compareBy({ it.createdAt }, { it.id }))
        val active =
            runBlocking {
                data.database
                    .programRunDao()
                    .observeCurrentActive()
                    .first()
                    .single()
            }
        assertThat(active.runId).isEqualTo(latest.id)
        assertThat(active.startDay).isEqualTo(restart.toEpochDay())
    }

    @Test
    fun aFailedRunInsertRollsBackTheLifecycleChange() {
        data.insert(programRow("strength", "Strength"))
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_runs BEFORE INSERT ON program_run BEGIN SELECT RAISE(ABORT, 'full'); END",
        )

        assertThat(runBlocking { writer.start("strength", LocalDate.of(2026, 12, 21)).await() }).isFalse()

        assertThat(lifecycle("strength")).isEqualTo("draft")
        assertThat(runBlocking { data.database.programRunDao().findLiveForProgram("strength") }).isEmpty()
    }

    @Test
    fun backfillUsesTheLifecycleDateAndDoesNotCreateAnotherRun() {
        data.insert(programRow("strength", "Strength", "active"))

        runBlocking {
            writer.backfillRuns().await()
            writer.backfillRuns().await()
        }

        val runs = runBlocking { data.database.programRunDao().findLiveForProgram("strength") }
        assertThat(runs.size).isEqualTo(1)
        assertThat(runs.single().startDay).isEqualTo(LocalDate.of(2026, 12, 20).toEpochDay())
    }

    @Test
    fun backfillUsesTheLifecycleDateInTheInjectedClockZone() {
        val activatedAt = Instant.parse("2026-12-21T00:30:00Z")
        val zone = ZoneId.of("America/Los_Angeles")
        data.insert(programRow("strength", "Strength", "active").copy(lifecycleChangedAt = activatedAt))
        val localWriter = PlanWriter(data.database, data.queue, Clock.fixed(activatedAt, zone), data.ids)

        runBlocking { localWriter.backfillRuns().await() }

        val run =
            runBlocking {
                data.database
                    .programRunDao()
                    .findLiveForProgram("strength")
                    .single()
            }
        assertThat(run.startDay).isEqualTo(LocalDate.of(2026, 12, 20).toEpochDay())
    }

    @Test
    fun severalProgramsCanBeActive() {
        data.insert(programRow("strength", "Strength", "active"))
        data.insert(programRow("running", "Running"))

        runBlocking { writer.start("running").await() }

        assertThat(lifecycle("strength")).isEqualTo("active")
        assertThat(lifecycle("running")).isEqualTo("active")
    }

    @Test
    fun aCompletedProgramStaysEditableAndRestartMakesItActiveAgain() {
        data.insertPlanned()
        assertThat(runBlocking { writer.complete("strength").await() }).isTrue()
        assertThat(lifecycle("strength")).isEqualTo("completed")
        assertThat(summaries().single().lifecycle).isEqualTo(Lifecycle.Known.COMPLETED)
        assertThat(write("strength", PlanEdit.SetProgramName("Strength 2"))).isTrue()

        assertThat(runBlocking { writer.restart("strength").await() }).isTrue()

        assertThat(lifecycle("strength")).isEqualTo("active")
    }

    @Test
    fun aForeverProgramStaysActiveAsTimePasses() {
        data.insertPlanned()
        val later =
            PlanWriter(data.database, data.queue, Clock.fixed(NOW + Duration.ofDays(900), ZoneOffset.UTC), data.ids)
        val peak =
            checkNotNull(tree("strength")).phases.last()
        runBlocking {
            later
                .write(
                    "strength",
                    PlanEdit.SetPhaseLength(peak.id, dk.rohden.denz.domain.program.PhaseLength.Forever),
                ).await()
        }

        assertThat(checkNotNull(tree("strength")).lifecycle).isEqualTo(Lifecycle.Known.ACTIVE)
        assertThat(lifecycle("strength")).isEqualTo("active")
    }

    @Test
    fun anActionThatDoesNotFitTheLifecycleStoresNothing() {
        val draft = programRow("draft", "Draft")
        val completed = programRow("completed", "Completed", "completed")
        val newer = programRow("newer", "Newer", "of_a_newer_version")
        val template = programRow("template", "Starter").copy(defaultKey = "program.starter")
        val deleted = programRow("deleted", "Gone").copy(deletedAt = NOW)
        listOf(draft, completed, newer, template, deleted).forEach(data::insert)

        runBlocking {
            assertThat(writer.restart("draft").await()).isFalse()
            assertThat(writer.complete("draft").await()).isFalse()
            assertThat(writer.start("completed").await()).isFalse()
            assertThat(writer.start("newer").await()).isFalse()
            assertThat(writer.start("template").await()).isFalse()
            assertThat(writer.start("deleted").await()).isFalse()
            assertThat(writer.delete("template").await()).isNull()
            assertThat(writer.delete("deleted").await()).isNull()
            assertThat(writer.copy("deleted").await()).isNull()
        }

        listOf(draft, completed, newer, template, deleted).forEach {
            assertThat(data.programRow(it.id), it.id).isEqualTo(it)
        }
    }

    @Test
    fun aCopyIsADraftWithEverythingUnderNewIdsAndKeepsTheCredit() {
        data.insertPlanned()

        val id = checkNotNull(copy("strength"))

        val original = checkNotNull(tree("strength"))
        val copied = checkNotNull(tree(id))
        assertThat(copied.name).isEqualTo("Strength (copy)")
        assertThat(copied.lifecycle).isEqualTo(Lifecycle.Known.DRAFT)
        assertThat(copied.creditName).isEqualTo("Coach Kim")
        assertThat(copied.defaultKey).isNull()
        assertThat(copied.allIds().intersect(original.allIds())).isEmpty()
        assertThat(copied.allIds().size).isEqualTo(original.allIds().size)
        assertThat(copied.phases.map { it.name }).isEqualTo(original.phases.map { it.name })
        val sessions = copied.firstDay().sessions
        assertThat(sessions.map { it.name }).isEqualTo(listOf("Push", "Pull"))
        assertThat(sessions.first().blocks.map { it.exerciseId })
            .isEqualTo(listOf("press-exercise", "fly-exercise"))
        assertThat(
            sessions
                .first()
                .blocks
                .first()
                .sets
                .map { it.reps to it.weightKg },
        ).isEqualTo(List(3) { 8 to 60.0 })
    }

    @Test
    fun startingACatalogueProgramCopiesItActivatesTheCopyAndStoresItsChosenRunDate() {
        data.insertPlanned()
        data.update(checkNotNull(data.programRow("strength")).copy(defaultKey = "demo"))
        val sourceLifecycle = checkNotNull(data.programRow("strength")).lifecycle
        val startDay = LocalDate.of(2026, 12, 23)

        val copyId = checkNotNull(copy("strength", start = true, startDay = startDay))

        val copied = checkNotNull(data.programRow(copyId))
        val run =
            runBlocking {
                data.database
                    .programRunDao()
                    .findLiveForProgram(copyId)
                    .single()
            }
        assertThat(copied.defaultKey).isNull()
        assertThat(copied.lifecycle).isEqualTo("active")
        assertThat(run.startDay).isEqualTo(startDay.toEpochDay())
        assertThat(copied.lifecycleChangedAt).isEqualTo(run.createdAt)
        assertThat(checkNotNull(data.programRow("strength")).lifecycle).isEqualTo(sourceLifecycle)
        assertThat(checkNotNull(data.programRow("strength")).defaultKey).isEqualTo("demo")
    }

    @Test
    fun aFailedRunInsertRollsBackACatalogueCopyAndItsPlanRows() {
        data.insertPlanned()
        data.update(checkNotNull(data.programRow("strength")).copy(defaultKey = "demo"))
        val sourceLifecycle = checkNotNull(data.programRow("strength")).lifecycle
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_catalogue_runs BEFORE INSERT ON program_run BEGIN SELECT RAISE(ABORT, 'full'); END",
        )

        assertThat(copy("strength", start = true, startDay = LocalDate.of(2026, 12, 23))).isNull()

        assertThat(data.programRow("strength")?.lifecycle).isEqualTo(sourceLifecycle)
        assertThat(data.programRow("strength")?.defaultKey).isEqualTo("demo")
        assertThat(data.storedPrograms()).isEmpty()
        listOf("program_phase", "program_day", "program_session", "program_block", "program_set").forEach { table ->
            val copiedRows =
                data.database.openHelper.readableDatabase
                    .query("SELECT COUNT(*) FROM $table WHERE program_id != 'strength'")
                    .use { cursor ->
                        cursor.moveToFirst()
                        cursor.getInt(0)
                    }
            assertThat(copiedRows).isEqualTo(0)
        }
    }

    @Test
    fun editsToACopyAndToItsSourceDoNotReachEachOther() {
        data.insertPlanned()
        val id = checkNotNull(copy("strength"))
        val before = checkNotNull(tree("strength"))

        assertThat(write(id, PlanEdit.MakeRest(checkNotNull(tree(id)).firstDay().id))).isTrue()

        val copied = checkNotNull(tree(id))
        assertThat(copied.name).isEqualTo("Strength (copy)")
        assertThat(copied.lifecycle).isEqualTo(Lifecycle.Known.DRAFT)
        assertThat(copied.firstDay().rest).isTrue()
        assertThat(tree("strength")).isEqualTo(before)

        write("strength", PlanEdit.DeletePhase("peak"))

        assertThat(tree(id)).isEqualTo(copied)
    }

    @Test
    fun whatWasDeletedIsNotCopied() {
        data.insertPlanned()
        write("strength", PlanEdit.DeletePhase("peak"))

        val id = checkNotNull(copy("strength"))

        assertThat(checkNotNull(tree(id)).phases.map { it.name }).isEqualTo(listOf("Base"))
    }

    @Test
    fun deletingAProgramTombstonesItWithEverythingAndUndoBringsAllOfItBack() {
        data.insertPlanned()
        runBlocking { writer.backfillRuns().await() }
        val before = checkNotNull(tree("strength"))
        val runBefore =
            runBlocking {
                data.database
                    .programRunDao()
                    .findLiveForProgram("strength")
                    .single()
            }
        val decision = addScheduleDecision(runBefore)

        val deleted = checkNotNull(delete("strength"))

        assertThat(deleted.name).isEqualTo("Strength")
        assertThat(deleted.rowIds).isEqualTo(before.allIds())
        assertThat(checkNotNull(data.programRow("strength")).deletedAt).isNotNull()
        assertThat(liveRows()).isEmpty()
        assertThat(summaries()).isEmpty()
        assertThat(tree("strength")).isNull()
        assertThat(deleted.runIds).containsExactlyInAnyOrder(runBefore.id)
        assertThat(deleted.scheduleDecisionIds).containsExactlyInAnyOrder(decision.id)
        assertThat(
            runBlocking {
                data.database
                    .programRunDao()
                    .findByIdIncludingDeleted(runBefore.id)!!
                    .deletedAt
            },
        ).isNotNull()
        assertScheduleDecisionIsDeleted(decision.id)

        assertThat(restore(deleted)).isTrue()

        assertThat(tree("strength")).isEqualTo(before)
        assertThat(checkNotNull(data.programRow("strength")).deletedAt).isNull()
        assertThat(liveRows()).isEqualTo(before.allIds())
        val restoredRun =
            checkNotNull(runBlocking { data.database.programRunDao().findByIdIncludingDeleted(runBefore.id) })
        assertThat(restoredRun.id to restoredRun.startDay).isEqualTo(runBefore.id to runBefore.startDay)
        assertThat(restoredRun.deletedAt).isNull()
        assertScheduleDecisionIsRestored(decision)
    }

    private fun addScheduleDecision(run: ProgramRunEntity): Decision.MoveSession {
        val runStart = LocalDate.ofEpochDay(run.startDay)
        val decision =
            Decision.MoveSession(
                id = "schedule-decision",
                createdAt = NOW,
                occurrence = OccurrenceKey(run.id, SlotKey("base", 0, "base-d1"), "push"),
                targetDay = runStart.plusDays(1),
                decidedDay = runStart,
            )
        val stored =
            runBlocking {
                ScheduleWriter(data.database, data.queue, data.clock, data.planWriter)
                    .write(
                        "strength",
                        run.id,
                        ScheduleIntentPlan(listOf(decision), ScheduleInverse(setOf(decision.id))),
                    ).await()
            }
        assertThat(stored).isTrue()
        return decision
    }

    private fun assertScheduleDecisionIsDeleted(id: String) {
        val deletedAt =
            runBlocking {
                data.database
                    .scheduleDecisionDao()
                    .findByIdIncludingDeleted(id)
                    ?.deletedAt
            }
        assertThat(deletedAt).isNotNull()
    }

    private fun assertScheduleDecisionIsRestored(decision: Decision.MoveSession) {
        val restored =
            checkNotNull(runBlocking { data.database.scheduleDecisionDao().findByIdIncludingDeleted(decision.id) })
        assertThat(restored.deletedAt).isNull()
        assertThat(restored.toDecisionOrNull()).isEqualTo(decision)
    }

    @Test
    fun whatWasDeletedBeforeStaysDeletedWhenTheProgramComesBack() {
        data.insertPlanned()
        write("strength", PlanEdit.DeletePhase("peak"))

        restore(checkNotNull(delete("strength")))

        assertThat(liveRows()).doesNotContain("peak")
        assertThat(summaries().single().phases).isEqualTo(1)
    }

    @Test
    fun aDraftAndACompletedProgramCanBeDeleted() {
        data.insert(programRow("draft", "Draft"))
        data.insert(programRow("completed", "Completed", "completed"))

        delete("draft")
        delete("completed")

        assertThat(summaries()).isEmpty()
    }

    @Test
    fun aDeleteThatCannotBeStoredDeletesNothing() {
        data.insertPlanned()
        val before = checkNotNull(tree("strength"))
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_programs BEFORE UPDATE ON program BEGIN SELECT RAISE(ABORT, 'full'); END",
        )

        assertThat(delete("strength")).isNull()

        assertThat(tree("strength")).isEqualTo(before)
    }

    private fun insertDefault(name: String) =
        data.insert(programRow("template", name).copy(defaultKey = "program.demo"))

    private fun copiedName(id: String) = checkNotNull(data.programRow(checkNotNull(copy(id)))).name

    @Test
    fun copiesOfADefaultProgramAreNumberedFromTwo() {
        insertDefault("Demo")

        assertThat(copiedName("template")).isEqualTo("Demo (2)")
        assertThat(copiedName("template")).isEqualTo("Demo (3)")
    }

    @Test
    fun theNumberOfADeletedProgramIsUsedAgain() {
        insertDefault("Demo")
        val first = checkNotNull(copy("template"))
        copy("template")

        checkNotNull(delete(first))

        assertThat(copiedName("template")).isEqualTo("Demo (2)")
        assertThat(copiedName("template")).isEqualTo("Demo (4)")
    }

    @Test
    fun aNameThatAProgramOfTheUserHasIsPassedOverAndADefaultProgramHoldsNone() {
        insertDefault("Demo")
        data.insert(programRow("mine", "demo (2)"))
        data.insert(programRow("other", "Demo (3)").copy(defaultKey = "program.other"))

        assertThat(copiedName("template")).isEqualTo("Demo (3)")
    }

    @Test
    fun aNumberedNameIsCutToStayWithinTheLimitWithoutSplittingACharacter() {
        val long = "a".repeat(55) + "\uD83C\uDFCB" + "b".repeat(4)
        insertDefault(long)

        val name = copiedName("template")

        assertThat(name).isEqualTo("a".repeat(55) + "\uD83C\uDFCB (2)")
        assertThat(name.codePointCount(0, name.length)).isEqualTo(60)
    }

    @Test
    fun aCopyOfAProgramOfTheUserIsNotNumbered() {
        data.insert(programRow("mine", "Demo"))

        assertThat(copiedName("mine")).isEqualTo("Demo (copy)")
    }

    @Test
    fun aCopyThatCannotBeStoredAddsNothing() {
        data.insertPlanned()
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_sets BEFORE INSERT ON program_set BEGIN SELECT RAISE(ABORT, 'full'); END",
        )

        assertThat(copy("strength")).isNull()

        assertThat(summaries().map { it.id }).containsExactlyInAnyOrder("strength")
    }
}
