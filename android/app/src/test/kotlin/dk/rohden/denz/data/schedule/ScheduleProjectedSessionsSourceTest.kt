package dk.rohden.denz.data.schedule

import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionPosition
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class ScheduleProjectedSessionsSourceTest {
    private val today = LocalDate.of(2026, 12, 30)
    private val run = ProgramRun("run-strength", "strength", Instant.EPOCH, today)

    @Test
    fun returnsOnlyInRangePlannedAndTodaySessionsInCalendarOrder() =
        runBlocking {
            val source =
                ScheduleProjectedSessionsSource(
                    scheduleSource(
                        projection(
                            "strength",
                            "Strength",
                            run,
                            session("late", "Lift", today.plusDays(1), 1_110, SessionStatus.PLANNED, 0),
                            session("early", "Run", today.plusDays(1), 420, SessionStatus.PLANNED, 1),
                            session("untimed", "Walk", today.plusDays(1), null, SessionStatus.TODAY, 2),
                            session("missed", "Missed", today.plusDays(1), 360, SessionStatus.MISSED, 3),
                            session("skipped", "Skipped", today.plusDays(1), 480, SessionStatus.SKIPPED, 4),
                            session("done", "Done", today.plusDays(1), 540, SessionStatus.DONE, 5),
                            session("outside", "Outside", today.plusDays(4), 600, SessionStatus.PLANNED, 6),
                        ),
                    ),
                    Clock.fixed(today.atStartOfDay(ZoneOffset.UTC).toInstant(), ZoneOffset.UTC),
                    kotlinx.coroutines.Dispatchers.Unconfined,
                )

            val projected = source.observeUpcoming(today.plusDays(1), 3).let { it.first() }

            assertEquals(
                listOf(
                    Triple("early", today.plusDays(1), 420),
                    Triple("late", today.plusDays(1), 1_110),
                    Triple("untimed", today.plusDays(1), null),
                ),
                projected.map { Triple(it.sessionId, it.date, it.timeOfDayMinutes) },
            )
        }

    @Test
    fun extendsProjectionHorizonForARequestedRangeBeyondTheDefault() =
        runBlocking {
            var requestedHorizon = 0L
            val schedule =
                object : ScheduleSource {
                    override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> {
                        requestedHorizon = horizonDays
                        return flowOf(ScheduleSnapshot(ScheduleDay(today, ZoneOffset.UTC), emptyList()))
                    }
                }
            val source =
                ScheduleProjectedSessionsSource(
                    schedule,
                    Clock.fixed(today.atStartOfDay(ZoneOffset.UTC).toInstant(), ZoneOffset.UTC),
                    kotlinx.coroutines.Dispatchers.Unconfined,
                )

            source.observeUpcoming(today.plusDays(450), 7).first()

            assertEquals(457L, requestedHorizon)
        }

    @Test
    fun upcomingSessionsOfTwoProgramsKeepTheirProgramIdentity() =
        runBlocking {
            val running = ProgramRun("run-running", "running", Instant.EPOCH, today)
            val lift = session("lift", "Lift", today, null, SessionStatus.TODAY, 0)
            val jog =
                session("jog", "Jog", today, 420, SessionStatus.PLANNED, 0).copy(
                    programId = "running",
                    programName = "Running",
                    occurrence = OccurrenceKey(running.id, SlotKey("base", 0, "day-jog"), "jog"),
                )
            val source =
                ScheduleProjectedSessionsSource(
                    scheduleSource(
                        projection("strength", "Strength", run, lift),
                        projection("running", "Running", running, jog),
                    ),
                    Clock.fixed(today.atStartOfDay(ZoneOffset.UTC).toInstant(), ZoneOffset.UTC),
                    kotlinx.coroutines.Dispatchers.Unconfined,
                )

            val projected = source.observeUpcoming(today, 7).first()

            assertEquals(
                listOf(Triple("running", "Running", "jog"), Triple("strength", "Strength", "lift")),
                projected.map { Triple(it.programId, it.programName, it.sessionId) },
            )
        }

    @Test
    fun aRangeFarInTheFutureRequestsNoMoreThanTenYears() =
        runBlocking {
            var requestedHorizon = 0L
            val schedule =
                object : ScheduleSource {
                    override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> {
                        requestedHorizon = horizonDays
                        return flowOf(ScheduleSnapshot(ScheduleDay(today, ZoneOffset.UTC), emptyList()))
                    }
                }
            val source =
                ScheduleProjectedSessionsSource(
                    schedule,
                    Clock.fixed(today.atStartOfDay(ZoneOffset.UTC).toInstant(), ZoneOffset.UTC),
                    kotlinx.coroutines.Dispatchers.Unconfined,
                )

            source.observeUpcoming(today.plusDays(100_000), 7).first()

            assertEquals(3_652L, requestedHorizon)
        }

    private fun scheduleSource(vararg projections: Projection): ScheduleSource =
        object : ScheduleSource {
            override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> =
                flowOf(ScheduleSnapshot(ScheduleDay(today, ZoneOffset.UTC), projections.toList()))
        }

    private fun projection(
        programId: String,
        programName: String,
        programRun: ProgramRun,
        vararg entries: ProjectionEntry.Session,
    ) = Projection(
        programId = programId,
        programName = programName,
        run = programRun,
        entries = entries.toList(),
        currentPhaseId = "base",
        endDate = entries.maxOfOrNull(ProjectionEntry.Session::date),
        isComplete = false,
    )

    private fun session(
        id: String,
        name: String,
        date: LocalDate,
        timeOfDayMinutes: Int?,
        status: SessionStatus,
        planOrder: Int,
    ) = ProjectionEntry.Session(
        programId = run.programId,
        programName = "Strength",
        date = date,
        occurrence = OccurrenceKey(run.id, SlotKey("base", 0, "day-$id"), id),
        sessionId = id,
        name = name,
        timeOfDayMinutes = timeOfDayMinutes,
        status = status,
        position = SessionPosition("Strength", "base", "Base", 1, 1, 0, 1, 7),
        planOrder = planOrder,
    )
}
