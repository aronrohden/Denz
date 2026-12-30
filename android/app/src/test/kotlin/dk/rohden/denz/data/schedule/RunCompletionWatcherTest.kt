package dk.rohden.denz.data.schedule

import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.data.program.start
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.ScheduleDay
import dk.rohden.denz.domain.schedule.SchedulePhase
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.domain.schedule.ScheduleSession
import dk.rohden.denz.domain.schedule.ScheduleSkeleton
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.sync.data.FirstFrame
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import dk.rohden.denz.data.schedule.ScheduleDay as ScheduleSnapshotDay

@RunWith(RobolectricTestRunner::class)
class RunCompletionWatcherTest {
    private val data = MasterDataFixture()

    @After
    fun close() = data.close()

    @Test
    fun aPerformedLastSessionCompletesTheRunAfterTheFirstFrame() =
        runBlocking {
            val run = activeRun()
            val skeleton = skeleton(withSession = true)
            val source = MutableScheduleSource(snapshot(run, skeleton, performed = emptyList()))
            val firstFrame = FirstFrame()
            val watcher = RunCompletionWatcher(firstFrame, source, writer(), data.scope)

            watcher.start()
            firstFrame.report()
            assertThat(checkNotNull(data.programRow("strength")).lifecycle).isEqualTo(Lifecycle.Known.ACTIVE.code)

            source.update(snapshot(run, skeleton, performed = listOf(performed(run))))
            data.awaitWrites()

            assertThat(checkNotNull(data.programRow("strength")).lifecycle).isEqualTo(Lifecycle.Known.COMPLETED.code)
        }

    @Test
    fun aPlanEditRemovingTheRemainingSessionsCompletesTheRun() =
        runBlocking {
            val run = activeRun()
            val source = MutableScheduleSource(snapshot(run, skeleton(withSession = true), performed = emptyList()))
            val firstFrame = FirstFrame().also { it.report() }
            val watcher = RunCompletionWatcher(firstFrame, source, writer(), data.scope)
            watcher.start()
            data.awaitWrites()
            assertThat(checkNotNull(data.programRow("strength")).lifecycle).isEqualTo(Lifecycle.Known.ACTIVE.code)

            source.update(snapshot(run, skeleton(withSession = false), performed = emptyList()))
            data.awaitWrites()

            assertThat(checkNotNull(data.programRow("strength")).lifecycle).isEqualTo(Lifecycle.Known.COMPLETED.code)
        }

    private fun writer() = ScheduleWriter(data.database, data.queue, data.clock, data.planWriter)

    private suspend fun activeRun(): ProgramRun {
        val start = LocalDate.now(data.clock)
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("phase", "strength"))
        data.insertDays(dayRow("day", "strength", "phase"))
        data.insertSessions(sessionRow("session", "strength", "day", name = "Push"))
        assertThat(data.planWriter.start("strength", start).await()).isEqualTo(true)
        val row =
            data.database
                .programRunDao()
                .findLiveForProgram("strength")
                .single()
        return ProgramRun(row.id, row.programId, row.createdAt, LocalDate.ofEpochDay(row.startDay))
    }

    private fun skeleton(withSession: Boolean) =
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
                            listOf(
                                ScheduleDay(
                                    id = "day",
                                    createdAt = Instant.EPOCH,
                                    rest = !withSession,
                                    sessions =
                                        if (withSession) {
                                            listOf(ScheduleSession("session", "Push", null))
                                        } else {
                                            emptyList()
                                        },
                                ),
                            ),
                    ),
                ),
        )

    private fun snapshot(
        run: ProgramRun,
        skeleton: ScheduleSkeleton,
        performed: List<Performed>,
    ): ScheduleSnapshot {
        val today = LocalDate.now(data.clock)
        val projection =
            ScheduleProjector.project(
                skeleton = skeleton,
                run = run,
                today = today,
                horizon = today.plusDays(10),
                zone = ZoneOffset.UTC,
                performed = performed,
            )
        return ScheduleSnapshot(ScheduleSnapshotDay(today, ZoneOffset.UTC), listOf(projection))
    }

    private fun performed(run: ProgramRun) =
        Performed(
            occurrence = OccurrenceKey(run.id, SlotKey("phase", 0, "day"), "session"),
            programId = "strength",
            logId = "log",
            startedAt = LocalDate.now(data.clock).atStartOfDay(ZoneOffset.UTC).toInstant(),
            zoneId = ZoneOffset.UTC.id,
            state = PerformedState.COMPLETED,
            displayName = "Push",
            programName = "Strength",
        )

    private class MutableScheduleSource(
        snapshot: ScheduleSnapshot,
    ) : ScheduleSource {
        private val snapshots = MutableStateFlow(snapshot)

        override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> = snapshots

        fun update(snapshot: ScheduleSnapshot) {
            snapshots.value = snapshot
        }
    }
}
