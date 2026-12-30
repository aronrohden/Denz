package dk.rohden.denz.data.schedule

import assertk.assertThat
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.program.start
import dk.rohden.denz.data.sync.isDirty
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.schedule.Decision
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.ScheduleDay
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.ScheduleIntentPlan
import dk.rohden.denz.domain.schedule.ScheduleIntents
import dk.rohden.denz.domain.schedule.ScheduleInverse
import dk.rohden.denz.domain.schedule.SchedulePhase
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.ScheduleSession
import dk.rohden.denz.domain.schedule.ScheduleSkeleton
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.observeForRun
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class ScheduleWriterTest {
    private val data = MasterDataFixture()

    @After
    fun close() = data.close()

    @Test
    fun writeStoresAndUndoTombstonesTheExactDecision() {
        runBlocking {
            val start = LocalDate.now(data.clock)
            val run = activeProgram(start)
            val occurrence = OccurrenceKey(run.id, SlotKey("phase", 0, "day"), "session")
            val writer = ScheduleWriter(data.database, data.queue, data.clock, data.planWriter)
            val plan =
                ScheduleIntents.plan(
                    projection = project(start, run.id),
                    intent = ScheduleIntent.Push(occurrence, ScheduleScope.SESSION),
                    today = start,
                    createdAt = data.clock.instant(),
                    newId = { "move" },
                )!!

            assertThat(writer.write("strength", run.id, plan).await()).isTrue()

            val stored =
                checkNotNull(data.database.scheduleDecisionDao().findByIdIncludingDeleted(plan.decisions.single().id))
            assertThat(stored.kind).isEqualTo("move_session")
            assertThat(stored.programId to stored.runId).isEqualTo("strength" to run.id)
            assertThat(stored.targetDay).isEqualTo(start.plusDays(1).toEpochDay())
            assertThat(stored.isDirty()).isTrue()

            assertThat(writer.undo("strength", plan.inverse).await()).isTrue()

            val tombstoned =
                checkNotNull(data.database.scheduleDecisionDao().findByIdIncludingDeleted(plan.decisions.single().id))
            assertThat(tombstoned.deletedAt).isNotNull()
            assertThat(tombstoned.localRevision).isEqualTo(2L)
            assertThat(tombstoned.isDirty()).isTrue()
            assertThat(
                data.database
                    .scheduleDecisionDao()
                    .observeForRun(run.id)
                    .first(),
            ).isEqualTo(emptyList())
        }
    }

    @Test
    fun startAheadChoiceStoresItsReorderAndSkipDecisionsAndUndoRestoresBoth() {
        runBlocking {
            val today = LocalDate.now(data.clock)
            val run = activeProgram(today, sessions = listOf("Pull", "Legs", "Next"))
            val skeleton = startAheadSkeleton()
            val projection =
                ScheduleProjector.project(
                    skeleton,
                    run,
                    today,
                    today.plusDays(5),
                    java.time.ZoneOffset.UTC,
                )
            val target = projection.sessions.single { it.name == "Legs" }
            var nextId = 0
            val plan =
                checkNotNull(
                    ScheduleIntents.plan(
                        projection,
                        ScheduleIntent.StartAhead(
                            target.occurrence,
                            dk.rohden.denz.domain.schedule.StartAheadChoice.SKIP_SKIPPED_OVER,
                        ),
                        today,
                        data.clock.instant(),
                    ) { "ahead-${nextId++}" },
                )
            val writer = ScheduleWriter(data.database, data.queue, data.clock, data.planWriter)

            assertThat(writer.write("strength", run.id, plan).await()).isTrue()

            val stored = data.database.scheduleDecisionDao().findLiveForProgram("strength")
            assertThat(stored.map { it.kind }.toSet()).isEqualTo(setOf("start_ahead", "skip_session"))
            val startAhead = stored.single { it.kind == "start_ahead" }
            assertThat(startAhead.dayId to startAhead.beforeDayId).isEqualTo("day-Legs" to "day-Pull")
            assertThat(stored.single { it.kind == "skip_session" }.sessionId).isEqualTo("Pull")
            assertThat(stored.single { it.kind == "skip_session" }.targetDay)
                .isEqualTo(
                    projection.sessions
                        .single { it.name == "Pull" }
                        .date
                        .toEpochDay(),
                )

            assertThat(writer.undo("strength", plan.inverse).await()).isTrue()
            assertThat(data.database.scheduleDecisionDao().findLiveForProgram("strength")).isEqualTo(emptyList())
            for (row in stored) {
                assertThat(checkNotNull(data.database.scheduleDecisionDao().findByIdIncludingDeleted(row.id)).deletedAt)
                    .isNotNull()
            }
        }
    }

    private fun startAheadSkeleton() =
        ScheduleSkeleton(
            programId = "strength",
            programName = "Strength",
            phases =
                listOf(
                    SchedulePhase(
                        id = "phase",
                        name = "Base",
                        length = PhaseLength.Once,
                        gapDays = 0,
                        days =
                            listOf("Pull", "Legs", "Next").map { name ->
                                ScheduleDay(
                                    id = "day-$name",
                                    createdAt = java.time.Instant.EPOCH,
                                    rest = false,
                                    sessions = listOf(ScheduleSession(name, name, null)),
                                )
                            },
                    ),
                ),
        )

    @Test
    fun aRejectedMultiDecisionIntentLeavesNoRowsBehind() {
        runBlocking {
            val start = LocalDate.now(data.clock)
            val run = activeProgram(start, sessions = listOf("First", "Second"))
            val first = OccurrenceKey(run.id, SlotKey("phase", 0, "day-First"), "First")
            val second = OccurrenceKey(run.id, SlotKey("phase", 0, "day-Second"), "Second")
            val decisions =
                listOf(
                    Decision.SkipSession("skip-first", data.clock.instant(), first, start),
                    Decision.SkipSession("skip-second", data.clock.instant(), second, start),
                )
            data.database.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER fail_schedule_decisions BEFORE INSERT ON schedule_decision " +
                    "BEGIN SELECT RAISE(ABORT, 'full'); END",
            )

            val stored =
                ScheduleWriter(data.database, data.queue, data.clock, data.planWriter)
                    .write(
                        "strength",
                        run.id,
                        ScheduleIntentPlan(
                            decisions,
                            ScheduleInverse(decisions.mapTo(mutableSetOf(), Decision::id)),
                        ),
                    ).await()

            assertThat(stored).isFalse()
            assertThat(data.database.scheduleDecisionDao().findLiveForProgram("strength")).isEqualTo(emptyList())
        }
    }

    @Test
    fun skippingTheLastFiniteSessionCompletesTheProgramAndUndoRestoresIt() {
        runBlocking {
            val start = LocalDate.now(data.clock)
            val run = activeProgram(start)
            val occurrence = OccurrenceKey(run.id, SlotKey("phase", 0, "day"), "session")
            val projection = project(start, run.id)
            val plan =
                checkNotNull(
                    ScheduleIntents.plan(
                        projection,
                        ScheduleIntent.Skip(occurrence, ScheduleScope.SESSION),
                        start,
                        data.clock.instant(),
                    ) { "skip" },
                )

            assertThat(plan.completesRun).isTrue()
            val revisionBefore = data.database.planRevision.get()
            val writer = ScheduleWriter(data.database, data.queue, data.clock, data.planWriter)
            assertThat(writer.write("strength", run.id, plan).await()).isTrue()
            assertThat(checkNotNull(data.programRow("strength")).lifecycle).isEqualTo(Lifecycle.Known.COMPLETED.code)
            assertThat(data.database.planRevision.get()).isEqualTo(revisionBefore + 1)

            assertThat(writer.undo("strength", plan.inverse).await()).isTrue()

            assertThat(checkNotNull(data.programRow("strength")).lifecycle).isEqualTo(Lifecycle.Known.ACTIVE.code)
            assertThat(data.database.planRevision.get()).isEqualTo(revisionBefore + 2)
            assertThat(checkNotNull(data.database.scheduleDecisionDao().findByIdIncludingDeleted("skip")).deletedAt)
                .isNotNull()
            val liveDecisions =
                data.database
                    .scheduleDecisionDao()
                    .observeForRun(run.id)
                    .first()
                    .mapNotNull { it.toDecisionOrNull() }
            val restored = project(start, run.id, liveDecisions)
            assertThat(restored.sessions.single().occurrence).isEqualTo(occurrence)
            assertThat(restored.sessions.single().status).isEqualTo(SessionStatus.TODAY)
        }
    }

    @Test
    fun endingTheLastPhaseCompletesTheProgramAndUndoRestoresIt() {
        runBlocking {
            val today = LocalDate.now(data.clock)
            val run = activeProgram(today)
            val plan =
                checkNotNull(
                    ScheduleIntents.plan(
                        project(today, run.id),
                        ScheduleIntent.EndPhase("phase"),
                        today,
                        data.clock.instant(),
                    ) { "end" },
                )
            val writer = ScheduleWriter(data.database, data.queue, data.clock, data.planWriter)

            assertThat(plan.completesRun).isTrue()
            assertThat(plan.inverse.runId).isEqualTo(run.id)
            assertThat(writer.write("strength", run.id, plan).await()).isTrue()
            assertThat(checkNotNull(data.programRow("strength")).lifecycle).isEqualTo(Lifecycle.Known.COMPLETED.code)
            assertThat(
                data.database
                    .scheduleDecisionDao()
                    .findLiveForProgram("strength")
                    .single()
                    .kind,
            ).isEqualTo("end_phase")

            assertThat(writer.undo("strength", plan.inverse).await()).isTrue()

            assertThat(checkNotNull(data.programRow("strength")).lifecycle).isEqualTo(Lifecycle.Known.ACTIVE.code)
            assertThat(data.database.scheduleDecisionDao().findLiveForProgram("strength")).isEqualTo(emptyList())
        }
    }

    @Test
    fun aCompletionCalculatedBeforeAnUndoDoesNotCompleteTheRunAgain() {
        runBlocking {
            val start = LocalDate.now(data.clock)
            val run = activeProgram(start)
            val plan =
                checkNotNull(
                    ScheduleIntents.plan(
                        project(start, run.id),
                        ScheduleIntent.EndPhase("phase"),
                        start,
                        data.clock.instant(),
                    ) { "end" },
                )
            val writer = ScheduleWriter(data.database, data.queue, data.clock, data.planWriter)
            assertThat(writer.write("strength", run.id, plan).await()).isTrue()
            assertThat(writer.undo("strength", plan.inverse).await()).isTrue()

            assertThat(writer.completeFromProjection("strength", run.id, setOf("end")).await()).isFalse()

            assertThat(checkNotNull(data.programRow("strength")).lifecycle).isEqualTo(Lifecycle.Known.ACTIVE.code)
        }
    }

    @Test
    fun aRunCannotStartOnAPastDate() {
        runBlocking {
            data.insert(programRow("strength", "Strength"))
            data.insertPhases(phaseRow("phase", "strength"))
            data.insertDays(dayRow("day", "strength", "phase"))
            data.insertSessions(sessionRow("session", "strength", "day", name = "Push"))

            val started = data.planWriter.start("strength", LocalDate.now(data.clock).minusDays(1)).await()

            assertThat(started).isFalse()
            assertThat(data.database.programRunDao().findLiveForProgram("strength")).isEqualTo(emptyList())
            assertThat(checkNotNull(data.programRow("strength")).lifecycle).isEqualTo(Lifecycle.Known.DRAFT.code)
        }
    }

    private suspend fun activeProgram(
        start: LocalDate,
        sessions: List<String> = listOf("session"),
    ): ProgramRun {
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("phase", "strength"))
        sessions.forEachIndexed { index, sessionId ->
            val dayId = if (sessions.size == 1) "day" else "day-$sessionId"
            data.insertDays(dayRow(dayId, "strength", "phase", position = index))
            data.insertSessions(sessionRow(sessionId, "strength", dayId, position = 0, name = sessionId))
        }
        assertThat(data.planWriter.start("strength", start).await()).isTrue()
        val row =
            data.database
                .programRunDao()
                .findLiveForProgram("strength")
                .single()
        return ProgramRun(row.id, row.programId, row.createdAt, LocalDate.ofEpochDay(row.startDay))
    }

    private fun project(
        start: LocalDate,
        runId: String,
        decisions: List<Decision> = emptyList(),
    ) = ScheduleProjector.project(
        skeleton =
            ScheduleSkeleton(
                "strength",
                "Strength",
                listOf(
                    SchedulePhase(
                        "phase",
                        "Base",
                        PhaseLength.Once,
                        0,
                        listOf(
                            ScheduleDay(
                                "day",
                                java.time.Instant.EPOCH,
                                false,
                                listOf(ScheduleSession("session", "Push", null)),
                            ),
                        ),
                    ),
                ),
            ),
        run = ProgramRun(runId, "strength", data.clock.instant(), start),
        today = start,
        horizon = start.plusDays(5),
        zone = java.time.ZoneOffset.UTC,
        decisions = decisions,
    )
}
