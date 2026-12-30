package dk.rohden.denz.domain.schedule

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.program.PhaseLength
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** Synced or oddly dated plans must never keep the walk from ending. */
class ScheduleWalkBoundsTest : ScheduleIntentsTestFixture() {
    @Test(timeout = 10_000)
    fun aForeverPhaseWithoutLiveDaysEndsTheWalkAndLetsTheNextPhaseShow() {
        val schedule =
            skeleton(
                listOf(
                    phase("empty", emptyList(), PhaseLength.Forever),
                    phase("next", listOf(training("Push"))),
                ),
            )

        val projection = project(schedule, start)

        assertThat(projection.sessions.map { it.name to it.date }).containsExactly("Push" to start)
        assertThat(projection.endDate).isNull()
    }

    @Test(timeout = 10_000)
    fun daysDatedAfterTodayByADeviceClockThatRunsBehindAreStillScheduled() {
        val schedule =
            skeleton(listOf(phase("forever", listOf(createdOn("Push", start.plusDays(30))), PhaseLength.Forever)))

        val projection = project(schedule, start)

        assertThat(projection.sessions.first().date).isEqualTo(start)
        assertThat(projection.sessions.size).isEqualTo(41)
    }

    @Test(timeout = 10_000)
    fun aFinitePhaseDatedAfterTodayStillShowsBeforeTheLaterPhase() {
        val schedule =
            skeleton(
                listOf(
                    phase("base", listOf(createdOn("Push", start.plusDays(30)))),
                    phase("peak", listOf(training("Peak"))),
                ),
            )

        val projection = project(schedule, start)

        assertThat(projection.sessions.map { it.name to it.date })
            .containsExactly("Push" to start, "Peak" to start.plusDays(1))
    }

    @Test(timeout = 10_000)
    fun aForeverPhaseWhoseDaysWereAllReplacedLaterStartsOnTheDayTheyWereAdded() {
        val added = start.plusDays(10)
        val schedule = skeleton(listOf(phase("forever", listOf(createdOn("Push", added)), PhaseLength.Forever)))

        // The run started ten days before the replacement, and the chosen start day is already past.
        val performed = listOf(performedElsewhere(schedule, start))
        val projection = project(schedule, added.plusDays(2), performed = performed)

        assertThat(projection.sessions.first().date).isEqualTo(added)
        assertThat(projection.sessions.last().date).isEqualTo(added.plusDays(42))
    }

    @Test(timeout = 10_000)
    fun skipThemPastAForeverPhaseOfRestDaysEndsTheWalk() {
        val schedule =
            skeleton(
                listOf(
                    phase("rest", listOf(rest()), PhaseLength.Forever),
                    phase("after", listOf(training("Push"))),
                ),
            )
        val occurrence = OccurrenceKey("run-strength", SlotKey("after", 0, "push"), "Push")
        val decisions =
            listOf(
                Decision.StartAhead(
                    "ahead",
                    java.time.Instant.EPOCH,
                    occurrence.slot,
                    SlotKey("rest", 0, "rest-0"),
                    start,
                    start,
                ),
                Decision.SkipSession("skip", java.time.Instant.EPOCH, occurrence, start, start),
            )

        val projection = project(schedule, start, decisions = decisions)

        assertThat(projection.sessions.map { it.name }).containsExactly("Push")
        assertThat(projection.calculatedThrough).isEqualTo(start.plusDays(40))
    }

    @Test(timeout = 10_000)
    fun theWalkStopsWhenTheCallerIsInterrupted() {
        val schedule = skeleton(listOf(phase("forever", listOf(training("Push")), PhaseLength.Forever)))
        Thread.currentThread().interrupt()

        val failure =
            runCatching {
                ScheduleProjector.project(schedule, run(schedule), start, start.plusDays(36_000), ZoneOffset.UTC)
            }.exceptionOrNull()

        assertThat(failure is InterruptedException).isEqualTo(true)
        assertThat(Thread.interrupted()).isEqualTo(false)
    }

    @Test(timeout = 10_000)
    fun aPhaseWithoutDaysOrLengthAddsNoEntries() {
        val schedule = skeleton(listOf(phase("empty", emptyList(), PhaseLength.Forever)))

        assertThat(project(schedule, start).entries).isEmpty()
    }

    @Test
    fun aPerformedRecordWithAnUnreadableZoneIsIgnored() {
        val schedule = skeleton(listOf(phase("base", listOf(training("Push")))))
        val record = performed(run(schedule), schedule, "Push", start).copy(zoneId = "Not/AZone")

        val projection = project(schedule, start, performed = listOf(record))

        assertThat(projection.sessions.single().status).isEqualTo(SessionStatus.TODAY)
    }

    @Test(timeout = 10_000)
    fun anEndedPhaseThatLostItsDaysStillHoldsTheNextPhaseBackToTheDayItWasEnded() {
        val schedule =
            skeleton(
                listOf(
                    phase("empty", emptyList(), PhaseLength.Forever, gapDays = 2),
                    phase("next", listOf(training("Push"))),
                ),
            )
        val ended = start.plusDays(5)
        val decision = Decision.EndPhase("end", java.time.Instant.EPOCH, SlotKey("empty", 0, "gone"), ended)

        // The run has been performed in and today is later than the end day, so neither today nor the start dates Push.
        val projection =
            project(
                schedule,
                start.plusDays(10),
                performed = listOf(performedElsewhere(schedule, start)),
                decisions = listOf(decision),
            )

        assertThat(projection.entries.filterIsInstance<ProjectionEntry.Rest>().map { it.date })
            .containsExactly(start.plusDays(5), start.plusDays(6))
        assertThat(projection.sessions.map { it.name to it.date }).containsExactly("Push" to start.plusDays(7))
        assertThat(projection.endDate).isEqualTo(start.plusDays(7))
        assertThat(projection.isComplete).isEqualTo(false)
    }

    private fun createdOn(
        session: String,
        date: LocalDate,
    ) = training(session).copy(createdAt = date.atStartOfDay(zone).toInstant())

    /** A performed record of a day that is no longer in the plan still dates the run. */
    private fun performedElsewhere(
        schedule: ScheduleSkeleton,
        date: LocalDate,
    ) = Performed(
        occurrence = OccurrenceKey(run(schedule).id, SlotKey("forever", 0, "removed"), "removed"),
        programId = schedule.programId,
        logId = "log",
        startedAt = date.atTime(8, 0).atZone(zone).toInstant(),
        zoneId = zone.id,
        state = PerformedState.COMPLETED,
        displayName = "Removed",
        programName = schedule.programName,
    )
}
