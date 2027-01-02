package dk.rohden.denz.domain.progress

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SessionStatus.DONE
import dk.rohden.denz.domain.schedule.SessionStatus.MISSED
import dk.rohden.denz.domain.schedule.SessionStatus.PLANNED
import dk.rohden.denz.domain.schedule.SessionStatus.SKIPPED
import dk.rohden.denz.domain.schedule.SessionStatus.TODAY
import dk.rohden.denz.testing.homeSchedule
import dk.rohden.denz.testing.performedWorkout
import dk.rohden.denz.testing.projectedSession
import org.junit.Test
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale

// A Wednesday, in the week from Monday the 4th in Denmark and from Sunday the 3rd in the US.
private val TODAY_DATE = LocalDate.of(2027, 1, 6)

class ConsistencyTest {
    private val regions = listOf(Locale.forLanguageTag("da-DK"), Locale.US)

    private fun week(region: Locale) = WeekWindow.of(TODAY_DATE, WeekFields.of(region).firstDayOfWeek)

    private fun session(
        day: Int,
        status: SessionStatus,
        name: String = "s$day-$status",
        time: Int? = null,
        program: String = "Strength",
        order: Int = 0,
    ) = projectedSession(
        name,
        LocalDate.of(2027, 1, day),
        program = program,
        timeOfDayMinutes = time,
        status = status,
        planOrder = order,
    )

    private fun of(
        region: Locale,
        vararg sessions: ProjectionEntry.Session,
        performed: List<Performed> = emptyList(),
    ) = Consistency.of(homeSchedule(*sessions, today = TODAY_DATE).projections, week(region), performed)

    private fun sessions(
        region: Locale,
        vararg sessions: ProjectionEntry.Session,
        performed: List<Performed> = emptyList(),
    ) = of(region, *sessions, performed = performed) as Consistency.Sessions

    private fun done(session: ProjectionEntry.Session) = performedWorkout(session, PerformedState.COMPLETED)

    private fun quick(
        logId: String,
        state: PerformedState = PerformedState.COMPLETED,
    ) = done(session(5, DONE)).copy(occurrence = null, programId = "", logId = logId, state = state)

    @Test
    fun threeOfFourWithOnePlannedTomorrow() =
        regions.forEach { region ->
            val strip =
                sessions(region, session(7, PLANNED), session(4, DONE), session(5, DONE), session(6, DONE))

            assertThat(strip.done).isEqualTo(3)
            assertThat(strip.planned).isEqualTo(4)
            assertThat(strip.segments.map { it.status }).containsExactly(DONE, DONE, DONE, PLANNED)
            assertThat(strip.extra).isEqualTo(0)
        }

    @Test
    fun skippedSessionsShowButDoNotCount() =
        regions.forEach { region ->
            val strip =
                sessions(region, session(4, DONE), session(5, MISSED), session(6, DONE), session(7, SKIPPED))

            assertThat(strip.done).isEqualTo(2)
            assertThat(strip.planned).isEqualTo(3)
            assertThat(strip.segments.map { it.status }).containsExactly(DONE, MISSED, DONE, SKIPPED)
        }

    @Test
    fun aQuickWorkoutIsExtraAndLeavesTheRatio() =
        regions.forEach { region ->
            val planned = arrayOf(session(4, DONE), session(5, DONE), session(6, DONE))
            val gone = done(session(5, DONE)).let { it.copy(occurrence = it.occurrence?.copy(runId = "ended")) }

            val strip = sessions(region, *planned, performed = planned.map(::done) + quick("q"))
            assertThat(strip.done to strip.planned).isEqualTo(3 to 3)
            assertThat(strip.extra).isEqualTo(1)
            assertThat(sessions(region, *planned, performed = listOf(gone)).extra).isEqualTo(1)
        }

    @Test
    fun aWorkoutInProgressIsNotExtraUntilFinished() {
        val planned = session(6, TODAY)

        assertThat(sessions(Locale.US, planned, performed = listOf(quick("q", PerformedState.STARTED))).extra)
            .isEqualTo(0)
        assertThat(sessions(Locale.US, planned, performed = listOf(quick("q", PerformedState.AUTO_FINISHED))).extra)
            .isEqualTo(1)
    }

    @Test
    fun withoutAnActiveProgramOnlyTheWorkoutsAreCounted() =
        regions.forEach { region ->
            assertThat(of(region, performed = listOf(quick("a"), quick("b"))))
                .isEqualTo(Consistency.WorkoutsOnly(2))
            assertThat(of(region)).isEqualTo(Consistency.Empty)
            assertThat(of(region, performed = listOf(quick("a", PerformedState.STARTED))))
                .isEqualTo(Consistency.Empty)
        }

    @Test
    fun aProgramWithNothingThisWeekAndNoWorkoutsIsEmpty() =
        assertThat(of(Locale.US, session(20, PLANNED))).isEqualTo(Consistency.Empty)

    @Test
    fun onlyTheSessionsOfTheRegionsWeekCount() {
        val sunday = session(3, MISSED)
        val nextSunday = session(10, PLANNED)

        assertThat(sessions(regions[0], sunday, nextSunday).segments.map { it.date })
            .containsExactly(LocalDate.of(2027, 1, 10))
        assertThat(sessions(regions[1], sunday, nextSunday).segments.map { it.date })
            .containsExactly(LocalDate.of(2027, 1, 3))
    }

    @Test
    fun segmentsAreInDateThenCalendarOrder() {
        val strip =
            sessions(
                Locale.US,
                session(6, PLANNED, order = 0),
                session(5, MISSED, order = 3),
                session(6, DONE, time = 18 * 60, order = 2),
                session(6, SKIPPED, time = 7 * 60, program = "Running", order = 1),
            )

        assertThat(strip.segments.map { it.status }).containsExactly(MISSED, SKIPPED, DONE, PLANNED)
    }
}
