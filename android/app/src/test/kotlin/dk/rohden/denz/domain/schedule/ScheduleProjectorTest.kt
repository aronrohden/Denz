package dk.rohden.denz.domain.schedule

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.program.PhaseLength
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ScheduleProjectorTest {
    private val zone = ZoneId.of("Europe/Copenhagen")
    private val start = LocalDate.of(2027, 1, 4)

    @Test
    fun datesFollowStartDateAndRestDaysConsumeOneCalendarDay() {
        val projection = project(skeleton(listOf(phase(days = listOf(training("Push"), rest(), training("Pull"))))))

        assertThat(projection.sessions.map { it.name to it.date })
            .containsExactly("Push" to start, "Pull" to start.plusDays(2))
        assertThat(
            projection.entries
                .filterIsInstance<ProjectionEntry.Rest>()
                .single()
                .date,
        ).isEqualTo(start.plusDays(1))
    }

    @Test
    fun runCoversItsFirstThroughItsLastDayAndBeginsTodayWhenTheStartDatePassedUnused() {
        val skeleton = skeleton(listOf(phase(days = listOf(training("Push"), rest()))))

        val upcoming = project(skeleton, runDate = start.plusDays(7))
        assertThat(upcoming.startDate).isEqualTo(start.plusDays(7))
        assertThat((6L..9L).map { upcoming.covers(start.plusDays(it)) }).containsExactly(false, true, true, false)

        val unused = project(skeleton, runDate = start.minusDays(3))
        assertThat(unused.startDate).isEqualTo(start)
        assertThat(unused.covers(start.minusDays(1))).isEqualTo(false)
    }

    @Test
    fun repeatedPhasesRunTheirDaysThenGapBeforeTheNextPhase() {
        val first =
            phase(
                id = "base",
                days = listOf(training("A"), rest(), training("B")),
                length = PhaseLength.Repeat(2),
                gap = 2,
            )
        val second = phase(id = "peak", days = listOf(training("Peak")))
        val projection = project(skeleton(listOf(first, second)))

        assertThat(projection.sessions.map { it.date })
            .containsExactly(start, start.plusDays(2), start.plusDays(3), start.plusDays(5), start.plusDays(8))
        assertThat(
            projection.entries.filterIsInstance<ProjectionEntry.Rest>().map { it.date },
        ).containsExactly(start.plusDays(1), start.plusDays(4), start.plusDays(6), start.plusDays(7))
    }

    @Test
    fun foreverPhaseProjectsThroughTheRequestedHorizonAndHasNoEndDate() {
        val skeleton = skeleton(listOf(phase(days = (1..7).map { training("Day $it") }, length = PhaseLength.Forever)))
        val horizon = start.plusDays(365)
        val projection = ScheduleProjector.project(skeleton, run(skeleton), start, horizon, zone)

        assertThat(projection.entries.last().date).isEqualTo(horizon)
        assertThat(projection.sessions.size).isEqualTo(366)
        assertThat(projection.endDate).isNull()
    }

    @Test
    fun skippedPhasesDoNotCountAndUnnamedPhasesUseTheNumberFallback() {
        val base = phase(id = "base", name = "Base", days = listOf(training("A")))
        val unnamed =
            phase(
                id = "unnamed",
                name = null,
                days = listOf(training("B1"), rest(), training("B3")),
            )
        val peak = phase(id = "peak", name = "Peak", days = listOf(training("C")))
        val skeleton = skeleton(listOf(base, unnamed, peak))
        val projection =
            ScheduleProjector.project(
                skeleton,
                run(skeleton),
                start,
                start.plusDays(3),
                zone,
                decisions = listOf(Decision.SkipPhase("skip", Instant.EPOCH, "base", start)),
            )

        val unnamedPosition = projection.sessions.first { it.sessionId == "B1" }.position
        // The UI shows the number as "Phase 1".
        assertThat(unnamedPosition.phaseName).isNull()
        assertThat(unnamedPosition.phaseNumber to unnamedPosition.phaseCount).isEqualTo(1 to 2)
        assertThat(unnamedPosition.dayNumber to unnamedPosition.dayCount).isEqualTo(1 to 3)
        assertThat(
            projection.sessions
                .first { it.sessionId == "B3" }
                .position
                .dayNumber,
        ).isEqualTo(3)
        assertThat(
            projection.sessions
                .last()
                .position.phaseNumber,
        ).isEqualTo(2)
    }

    @Test
    fun severalProgramsKeepTheirIndependentStartDatesAndSlots() {
        val strength = skeleton(listOf(phase(id = "strength", days = listOf(training("Push"), training("Pull")))))
        val running = skeleton(listOf(phase(id = "running", days = listOf(training("Run"), rest()))), id = "running")
        val strengthProjection = project(strength, start)
        val runningProjection = project(running, start.plusDays(2))

        assertThat(strengthProjection.sessions.map { it.date }).containsExactly(start, start.plusDays(1))
        assertThat(runningProjection.sessions.single().date).isEqualTo(start.plusDays(2))
        assertThat(strengthProjection.sessions.none { it.programId == running.programId }).isEqualTo(true)
    }

    @Test
    fun sessionsOnOneDayKeepPlanOrderAndWallClockMinutes() {
        val day =
            ScheduleDay(
                id = "day",
                createdAt = Instant.EPOCH,
                rest = false,
                sessions =
                    listOf(
                        ScheduleSession("run", "Run", 7 * 60),
                        ScheduleSession("lift", "Lift", 18 * 60 + 30),
                    ),
            )
        val skeleton = skeleton(listOf(phase(days = listOf(day))))
        val projection = project(skeleton)

        assertThat(projection.sessions.map { it.date }).containsExactly(start, start)
        assertThat(projection.sessions.map { it.timeOfDayMinutes }).containsExactly(420, 1_110)
        assertThat(projection.sessions.map { it.name }).containsExactly("Run", "Lift")
    }

    @Test
    fun aStoredTimeOfDayOutsideTheDayIsDropped() {
        val day =
            ScheduleDay(
                id = "day",
                createdAt = Instant.EPOCH,
                rest = false,
                sessions = listOf(ScheduleSession("late", "Late", 1_500)),
            )

        val projection = project(skeleton(listOf(phase(days = listOf(day)))))

        assertThat(projection.sessions.single().timeOfDayMinutes).isNull()
    }

    @Test
    fun firstPerformedSessionAnchorsLateAndEarlyStartsAndDiscardingItRestoresTheChosenDates() {
        val schedule = skeleton(listOf(phase(days = listOf(training("Push"), rest(), training("Pull")))))
        val run = run(schedule)
        val first = sessionOccurrence(run, "Push")
        val lateToday = start.plusDays(1)
        val late =
            performed(
                first,
                startedAt = lateToday.atTime(22, 30).atZone(zone).toInstant(),
                state = PerformedState.AUTO_FINISHED,
            )
        val lateProjection = project(schedule, run, lateToday, late)

        assertThat(lateProjection.sessions.map { Triple(it.name, it.date, it.status) })
            .containsExactly(
                Triple("Push", lateToday, SessionStatus.DONE),
                Triple("Pull", lateToday.plusDays(2), SessionStatus.PLANNED),
            )

        val earlyToday = start.minusDays(2)
        val early = performed(first, startedAt = earlyToday.atTime(22, 30).atZone(zone).toInstant())
        val earlyProjection = project(schedule, run, earlyToday, early)
        val afterDiscard = project(schedule, runDate = earlyToday, run = run, today = earlyToday)

        assertThat(earlyProjection.sessions.map { it.name to it.date })
            .containsExactly("Push" to earlyToday, "Pull" to earlyToday.plusDays(2))
        assertThat(afterDiscard.sessions.map { it.name to it.date })
            .containsExactly("Push" to start, "Pull" to start.plusDays(2))
    }

    @Test
    fun missedSessionsStayOnTheirDatesAndDoNotMoveLaterSessions() {
        val schedule = skeleton(listOf(phase(days = listOf(training("First"), training("Missed"), training("Later")))))
        val run = run(schedule)
        val first =
            performed(
                sessionOccurrence(run, "First"),
                start.atTime(8, 0).atZone(zone).toInstant(),
            )
        val today = start.plusDays(2)

        val projection = project(schedule, run, today, listOf(first))

        assertThat(projection.sessions.map { Triple(it.name, it.date, it.status) })
            .containsExactly(
                Triple("First", start, SessionStatus.DONE),
                Triple("Missed", start.plusDays(1), SessionStatus.MISSED),
                Triple("Later", start.plusDays(2), SessionStatus.TODAY),
            )
        assertThat(projection.pendingMissed.map { it.name }).containsExactly("Missed")
    }

    @Test
    fun performingALaterSessionDoesNotResolveAnEarlierMiss() {
        val schedule = skeleton(listOf(phase(days = listOf(training("First"), training("Missed"), training("Later")))))
        val run = run(schedule)
        val performed =
            listOf(
                performed(sessionOccurrence(run, "First"), start.atTime(8, 0).atZone(zone).toInstant()),
                performed(
                    sessionOccurrence(run, "Later"),
                    start
                        .plusDays(2)
                        .atTime(8, 0)
                        .atZone(zone)
                        .toInstant(),
                ),
            )

        val projection = project(schedule, run, start.plusDays(2), performed)

        assertThat(projection.sessions.map { Triple(it.name, it.date, it.status) })
            .containsExactly(
                Triple("First", start, SessionStatus.DONE),
                Triple("Missed", start.plusDays(1), SessionStatus.MISSED),
                Triple("Later", start.plusDays(2), SessionStatus.DONE),
            )
        assertThat(
            projection.pendingMissed
                .single()
                .occurrence.sessionId,
        ).isEqualTo("Missed")
    }

    @Test
    fun missedStateIsAvailablePerProgramAndOrderedByDate() {
        val strength = skeleton(listOf(phase(days = listOf(training("First"), training("Second"), training("Third")))))
        val strengthRun = run(strength)
        val strengthProjection =
            project(
                strength,
                strengthRun,
                start.plusDays(3),
                listOf(performed(sessionOccurrence(strengthRun, "First"), start.atStartOfDay(zone).toInstant())),
            )
        val running = skeleton(listOf(phase(id = "running", days = listOf(training("Run")))), id = "running")
        val runningProjection =
            ScheduleProjector.project(running, run(running), start.plusDays(3), start.plusDays(10), zone)

        assertThat(strengthProjection.pendingMissed.map { it.name }).containsExactly("Second", "Third")
        assertThat(runningProjection.pendingMissed).isEqualTo(emptyList())
    }

    @Test
    fun anUnperformedRunNeverShowsMissedSessionsWhenItsStartDateHasPassed() {
        val schedule = skeleton(listOf(phase(days = listOf(training("Push"), rest(), training("Pull")))))
        val today = start.plusDays(3)

        val projection = project(schedule, runDate = start, today = today)

        assertThat(projection.sessions.map { it.date to it.status })
            .containsExactly(today to SessionStatus.TODAY, today.plusDays(2) to SessionStatus.PLANNED)
        assertThat(projection.pendingMissed).isEqualTo(emptyList())
    }

    @Test
    fun aStoredDayWithAnUnrepresentableTimestampIsSkippedWithoutBreakingLaterSlots() {
        val malformed =
            ScheduleDay(
                id = "malformed-day",
                createdAt = Instant.MAX,
                rest = false,
                sessions = listOf(ScheduleSession("malformed-session", "Malformed", null)),
            )
        val schedule = skeleton(listOf(phase(days = listOf(malformed, training("Healthy")))))

        val projection = project(schedule)

        assertThat(projection.sessions.map { it.name }).containsExactly("Healthy")
        assertThat(projection.sessions.single().date).isEqualTo(start)
    }

    @Test
    fun anExtremePerformedIterationCannotResolveOrReanchorAForeverPhase() {
        val schedule = skeleton(listOf(phase(days = listOf(training("Push")), length = PhaseLength.Forever)))
        val run = run(schedule)
        val malformedPerformed =
            performed(
                OccurrenceKey(run.id, SlotKey("phase", Int.MAX_VALUE, "day-Push"), "Push"),
                start.atStartOfDay(zone).toInstant(),
            )

        val projection = project(schedule, run, start, listOf(malformedPerformed))

        assertThat(projection.sessions.first().date to projection.sessions.first().status)
            .isEqualTo(start to SessionStatus.TODAY)
        assertThat(projection.currentPhaseId).isEqualTo("phase")
        assertThat(projection.isComplete).isEqualTo(false)
        assertThat(projection.phases.single().firstUnresolvedSlot).isEqualTo(SlotKey("phase", 0, "day-Push"))
    }

    @Test
    fun aDayAddedToThePassedPartIsSkippedWithoutChangingLaterSlots() {
        val days = (1..7).map { training("Day $it") }
        val original = skeleton(listOf(phase(days = days)))
        val run = run(original)
        val first = performed(sessionOccurrence(run, "Day 1"), start.atStartOfDay(zone).toInstant())
        val today = start.plusDays(4)
        val inserted =
            ScheduleDay(
                "added-past",
                today.atStartOfDay(zone).toInstant(),
                rest = false,
                sessions = listOf(ScheduleSession("added-past-session", "Added", null)),
            )
        val edited =
            skeleton(
                listOf(
                    phase(days = days.take(2) + inserted + days.drop(2)),
                ),
            )

        val before = project(original, run, today, listOf(first))
        val after = project(edited, run, today, listOf(first))

        assertThat(after.sessions.map { it.sessionId }).isEqualTo(days.map { it.sessions.single().id })
        assertThat(after.sessions.map { it.occurrence to (it.date to it.status) })
            .isEqualTo(before.sessions.map { it.occurrence to (it.date to it.status) })
        assertThat(after.sessions.single { it.sessionId == "Day 5" }.date).isEqualTo(today)
    }

    @Test
    fun aDayAddedBeforeFutureSlotsTakesTomorrowAndMovesLaterDates() {
        val days = listOf(training("Day 1"), training("Day 2"), training("Day 3"))
        val original = skeleton(listOf(phase(days = days)))
        val run = run(original)
        val today = start.plusDays(1)
        val first = performed(sessionOccurrence(run, "Day 1"), start.atStartOfDay(zone).toInstant())
        val inserted =
            ScheduleDay(
                "added-future",
                today.atStartOfDay(zone).toInstant(),
                rest = false,
                sessions = listOf(ScheduleSession("added-future-session", "Added", null)),
            )
        val edited = skeleton(listOf(phase(days = days.take(2) + inserted + days.drop(2))))

        val projection = project(edited, run, today, listOf(first))

        assertThat(projection.sessions.map { it.name to it.date })
            .containsExactly(
                "Day 1" to start,
                "Day 2" to today,
                "Added" to today.plusDays(1),
                "Day 3" to today.plusDays(2),
            )
    }

    @Test
    fun performedDatesSurviveDeletingEarlierDaysAndChangingRepeatCounts() {
        val days = listOf(training("Push"), training("Pull"), training("Legs"))
        val original = skeleton(listOf(phase(days = days)))
        val run = run(original)
        val actualDate = start.plusDays(4)
        val performedPull =
            performed(
                sessionOccurrence(run, "Pull"),
                actualDate.atStartOfDay(zone).toInstant(),
            )
        val editedAfterDelete = skeleton(listOf(phase(days = days.drop(1))))

        val afterDelete = project(editedAfterDelete, run, start, listOf(performedPull))
        val pullAfterDelete = afterDelete.sessions.single { it.sessionId == "Pull" }

        assertThat(pullAfterDelete.date to pullAfterDelete.status).isEqualTo(actualDate to SessionStatus.DONE)

        val repeated =
            skeleton(
                listOf(
                    phase(
                        days = listOf(training("Repeat")),
                        length = PhaseLength.Repeat(3),
                    ),
                ),
            )
        val repeatedRun = run(repeated)
        val repeatedOccurrence = OccurrenceKey(repeatedRun.id, SlotKey("phase", 1, "day-Repeat"), "Repeat")
        val performedRepeat =
            performed(
                repeatedOccurrence,
                actualDate.atStartOfDay(zone).toInstant(),
            )
        val fewerRepeats =
            repeated.copy(phases = repeated.phases.map { it.copy(length = PhaseLength.Repeat(2)) })

        val afterRepeatChange = project(fewerRepeats, repeatedRun, start, listOf(performedRepeat))
        val repeatedSession = afterRepeatChange.sessions.single { it.occurrence == repeatedOccurrence }

        assertThat(repeatedSession.date to repeatedSession.status).isEqualTo(actualDate to SessionStatus.DONE)
    }

    @Test
    fun startedCompletedAndAutoFinishedRecordsAllCountAsPerformedOnTheirLoggedStartDate() {
        val schedule =
            skeleton(
                listOf(phase(days = listOf(training("Started"), training("Completed"), training("Auto")))),
            )
        val run = run(schedule)
        val records =
            listOf(
                performed(
                    sessionOccurrence(run, "Started"),
                    start.atTime(8, 0).atZone(zone).toInstant(),
                    PerformedState.STARTED,
                ),
                performed(
                    sessionOccurrence(run, "Completed"),
                    start
                        .plusDays(1)
                        .atTime(9, 0)
                        .atZone(zone)
                        .toInstant(),
                    PerformedState.COMPLETED,
                ),
                performed(
                    sessionOccurrence(run, "Auto"),
                    start
                        .plusDays(2)
                        .atTime(22, 30)
                        .atZone(zone)
                        .toInstant(),
                    PerformedState.AUTO_FINISHED,
                ),
            )

        val projection = project(schedule, run, start, records)

        assertThat(projection.sessions.map { Triple(it.name, it.date, it.status) })
            .containsExactly(
                Triple("Started", start, SessionStatus.DONE),
                Triple("Completed", start.plusDays(1), SessionStatus.DONE),
                Triple("Auto", start.plusDays(2), SessionStatus.DONE),
            )
    }

    @Test
    fun performedLocalDateIsIndependentOfTheProjectionZone() {
        val schedule = skeleton(listOf(phase(days = listOf(training("Push"), training("Pull")))))
        val run = run(schedule)
        val loggedZone = ZoneId.of("Europe/Copenhagen")
        val record =
            performed(
                sessionOccurrence(run, "Push"),
                Instant.parse("2027-01-05T00:30:00Z"),
                PerformedState.STARTED,
                zoneId = loggedZone.id,
            )
        val expectedDate = LocalDate.of(2027, 1, 5)
        val projectedDates =
            listOf("UTC", "America/New_York", "Pacific/Auckland").map { currentZone ->
                ScheduleProjector
                    .project(
                        schedule,
                        run,
                        start,
                        start.plusDays(5),
                        ZoneId.of(currentZone),
                        performed = listOf(record),
                    ).sessions
                    .first()
                    .date
            }

        assertThat(projectedDates).containsExactly(expectedDate, expectedDate, expectedDate)
    }

    @Test
    fun wallClockTimesStayOnTheirCalendarDatesAcrossBothDstTransitions() {
        assertDstDate(ZoneId.of("Europe/Copenhagen"), LocalDate.of(2027, 3, 28))
        assertDstDate(ZoneId.of("America/New_York"), LocalDate.of(2027, 3, 14))
    }

    @Test
    fun determinismMonotonicityConservationAndPrefixHoldForSeededSchedules() {
        repeat(500) { seed ->
            ScheduleGen.assertProperties(seed)
        }
    }

    @Test
    fun generatedFailureShrinkingDropsDecisionsPhasesAndDaysWhileFailureRemains() {
        val skeleton =
            skeleton(
                listOf(
                    phase("base", days = listOf(training("A"), training("B"))),
                    phase("peak", days = listOf(training("C"), training("D"))),
                ),
            )
        val original =
            ScheduleGenCase(
                skeleton = skeleton,
                startDay = start,
                decisions =
                    listOf(
                        Decision.SkipPhase("skip", Instant.EPOCH, "base", start),
                        Decision.RepeatPhase("repeat", Instant.EPOCH.plusSeconds(1), "peak", start),
                    ),
                performed = emptyList(),
            )

        val shrunk = ScheduleGen.shrink(original) { true }

        assertThat(shrunk.skeleton.phases).hasSize(1)
        assertThat(
            shrunk.skeleton.phases
                .single()
                .days,
        ).hasSize(1)
        assertThat(shrunk.decisions).isEqualTo(emptyList())
    }

    private fun project(
        skeleton: ScheduleSkeleton,
        runDate: LocalDate = start,
        run: ProgramRun = run(skeleton, runDate),
        today: LocalDate = start,
        performed: List<Performed> = emptyList(),
    ) = ScheduleProjector.project(skeleton, run, today, today.plusDays(30), zone, performed = performed)

    private fun project(
        skeleton: ScheduleSkeleton,
        run: ProgramRun,
        today: LocalDate,
        performed: Performed,
    ) = ScheduleProjector.project(skeleton, run, today, today.plusDays(30), zone, performed = listOf(performed))

    private fun project(
        skeleton: ScheduleSkeleton,
        run: ProgramRun,
        today: LocalDate,
        performed: List<Performed>,
        decisions: List<Decision> = emptyList(),
    ) = ScheduleProjector.project(skeleton, run, today, today.plusDays(30), zone, decisions, performed)

    private fun assertDstDate(
        zone: ZoneId,
        date: LocalDate,
    ) {
        val schedule =
            skeleton(
                listOf(
                    phase(
                        days =
                            listOf(
                                ScheduleDay(
                                    "dst-day",
                                    Instant.EPOCH,
                                    rest = false,
                                    sessions = listOf(ScheduleSession("run", "Run", 7 * 60)),
                                ),
                                training("Next"),
                            ),
                    ),
                ),
            )
        val projection =
            ScheduleProjector.project(
                schedule,
                run(schedule, date),
                date.minusDays(1),
                date.plusDays(1),
                zone,
            )

        assertThat(projection.sessions.map { it.date to it.timeOfDayMinutes })
            .containsExactly(date to 420, date.plusDays(1) to null)
    }

    private fun sessionOccurrence(
        run: ProgramRun,
        sessionId: String,
    ) = OccurrenceKey(run.id, SlotKey("phase", 0, "day-$sessionId"), sessionId)

    private fun performed(
        occurrence: OccurrenceKey,
        startedAt: Instant,
        state: PerformedState = PerformedState.COMPLETED,
        zoneId: String = zone.id,
    ) = Performed(
        occurrence = occurrence,
        programId = "strength",
        logId = "log-${occurrence.sessionId}",
        startedAt = startedAt,
        zoneId = zoneId,
        state = state,
        displayName = occurrence.sessionId,
        programName = "Strength",
    )

    private fun run(
        skeleton: ScheduleSkeleton,
        day: LocalDate = start,
    ) = ProgramRun("run-${skeleton.programId}", skeleton.programId, Instant.EPOCH, day)

    private fun skeleton(
        phases: List<SchedulePhase>,
        id: String = "strength",
    ) = ScheduleSkeleton(id, id.replaceFirstChar(Char::uppercase), phases)

    private fun phase(
        id: String = "phase",
        name: String? = id.replaceFirstChar(Char::uppercase),
        days: List<ScheduleDay>,
        length: PhaseLength = PhaseLength.Once,
        gap: Int = 0,
    ) = SchedulePhase(id, name, length, gap, days)

    private fun training(name: String) =
        ScheduleDay("day-$name", Instant.EPOCH, false, listOf(ScheduleSession(name, name, null)))

    private fun rest() = ScheduleDay("rest", Instant.EPOCH, true, emptyList())
}
