package dk.rohden.denz.data.schedule

import dk.rohden.denz.data.schedule.WorkoutLogDestination
import dk.rohden.denz.domain.recovery.Moment
import dk.rohden.denz.domain.recovery.PerformedRecoverySession
import dk.rohden.denz.domain.recovery.RecoveryCandidate
import dk.rohden.denz.domain.recovery.RecoveryExecutionCheck
import dk.rohden.denz.domain.recovery.RecoveryInputs
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.recovery.RecoverySessionReference
import dk.rohden.denz.domain.recovery.RecoveryWarning
import dk.rohden.denz.domain.recovery.RecoveryWarningDirection
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionPosition
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class ScheduleRecoveryAdapterTest {
    private val data = MasterDataFixture()
    private val today = LocalDate.of(2026, 12, 30)
    private val chestId = MasterDataFixture.defaultId("chest")

    @Before
    fun setUp() {
        data.seed()
        data.addChestExercise("press", "Chest Press")
        data.update(checkNotNull(data.row(chestId)).copy(recoverySeconds = 48.0 * SECONDS_PER_HOUR))
        data.insert(programRow("strength", "Strength", "active"))
        data.insertPhases(phaseRow("strength-phase", "strength"))
        data.insertDays(dayRow("strength-day", "strength", "strength-phase"))
        data.insertSessions(sessionRow("press-session", "strength", "strength-day", name = "Press"))
        data.insertBlocks(blockRow("press-block", "strength", "press-session", "press"))
        data.insert(programRow("running", "Running", "active"))
        data.insertPhases(phaseRow("running-phase", "running"))
        data.insertDays(dayRow("running-day", "running", "running-phase"))
        data.insertSessions(sessionRow("run-session", "running", "running-day", name = "Run"))
        data.insertBlocks(blockRow("run-block", "running", "run-session", "press"))
    }

    @After
    fun close() = data.close()

    @Test
    fun suppliesTimedAndUntimedCandidatesAllOtherPlannedSessionsAndPhoneZonePerformedTimes() =
        runBlocking {
            val performedAt = Instant.parse("2026-12-30T01:00:00Z")
            val bridge = RecordingWorkoutLogging(listOf(performed("log-1", performedAt, "Pacific/Honolulu")))
            val calls = mutableListOf<CheckCall>()
            val adapter =
                adapter(bridge) { candidate, performed, planned, inputs, crossProgram ->
                    calls += CheckCall(candidate, performed, planned, inputs, crossProgram)
                    emptyList()
                }
            val snapshot =
                snapshot(
                    ZoneId.of("America/Los_Angeles"),
                    session("strength", "press-session", "Press", today, 1_080, SessionStatus.TODAY, 0),
                    session("running", "run-session", "Run", today.plusDays(1), null, SessionStatus.PLANNED, 1),
                )

            adapter.observeWarnings(flowOf(snapshot)).first()

            val pressCall = calls.single { it.candidate.sessionId == "press-session" }
            assertEquals(listOf("press"), pressCall.candidate.exerciseIds)
            assertEquals(
                Moment.at(today, java.time.LocalTime.of(18, 0), ZoneId.of("America/Los_Angeles")),
                pressCall.candidate.moment,
            )
            assertEquals(listOf("run-session"), pressCall.planned.map { it.sessionId })
            assertTrue(
                pressCall.planned
                    .single()
                    .muscles
                    .contains(checkNotNull(pressCall.inputs.muscleIndex(chestId))),
            )
            assertEquals(Moment.at(performedAt, ZoneId.of("America/Los_Angeles")), pressCall.performed.single().moment)
            assertEquals(true, pressCall.crossProgram)
            assertEquals(today.minusDays(7).toEpochDay() to today.toEpochDay(), bridge.requestedRange)

            val runCall = calls.single { it.candidate.sessionId == "run-session" }
            assertEquals(Moment.dateOnly(today.plusDays(1)), runCall.candidate.moment)
            assertEquals(listOf("press-session"), runCall.planned.map { it.sessionId })
        }

    @Test
    fun returnsRecoveryWarningsEvenInRefuseModeAndReturnsNoneWhenOff() =
        runBlocking {
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val warning =
                RecoveryWarning(
                    muscleId = chestId,
                    otherRef =
                        RecoverySessionReference.Performed(
                            "log-1",
                            "Previous Press",
                            "strength",
                            "Strength",
                            Moment.at(Instant.parse("2026-12-29T08:00:00Z"), ZoneOffset.UTC),
                        ),
                    direction = RecoveryWarningDirection.BEFORE,
                    elapsed = Duration.ofHours(24),
                    required = Duration.ofHours(48),
                )
            var invocationCount = 0
            val snapshot =
                snapshot(
                    ZoneOffset.UTC,
                    session("strength", "press-session", "Press", today, 540, SessionStatus.TODAY, 0),
                )
            val adapter =
                adapter(RecordingWorkoutLogging()) { _, _, _, _, _ ->
                    invocationCount++
                    listOf(warning)
                }

            val refuseState = adapter.observeWarnings(flowOf(snapshot)).first()
            assertEquals(listOf(warning), refuseState.warningsByOccurrence.values.single())

            data.preferences.setRecoveryMode(RecoveryMode.OFF)
            data.awaitWrites()
            val offState = adapter.observeWarnings(flowOf(snapshot)).first()
            assertTrue(offState.warningsByOccurrence.isEmpty())
            assertEquals(1, invocationCount)
        }

    @Test
    fun executionCheckFindingsAreReturnedForAnEnabledCrossProgramConflict() =
        runBlocking {
            data.preferences.setCrossProgramRecovery(true)
            data.awaitWrites()
            val snapshot =
                snapshot(
                    ZoneOffset.UTC,
                    session("strength", "press-session", "Press", today, 540, SessionStatus.TODAY, 0),
                    session("running", "run-session", "Run", today.plusDays(1), null, SessionStatus.PLANNED, 1),
                )
            val adapter =
                ScheduleRecoveryAdapter(
                    data.programRepository,
                    data.recoveryInputsReader,
                    RecordingWorkoutLogging(),
                    Dispatchers.Unconfined,
                    RecoveryExecutionCheck::check,
                )

            val state = adapter.observeWarnings(flowOf(snapshot)).first()

            val strengthOccurrence =
                snapshot.projections
                    .first { it.programId == "strength" }
                    .sessions
                    .single()
                    .occurrence
            assertTrue(state.warningsByOccurrence.getValue(strengthOccurrence).isNotEmpty())
            assertEquals(true, state.inputs.crossProgramRecovery)
        }

    private fun adapter(
        bridge: RecordingWorkoutLogging,
        check: ScheduleRecoveryCheck,
    ) = ScheduleRecoveryAdapter(
        programs = data.programRepository,
        recoveryInputs = data.recoveryInputsReader,
        workoutLogging = bridge,
        dispatcher = Dispatchers.Unconfined,
        check = check,
    )

    private fun snapshot(
        zone: ZoneId,
        vararg entries: ProjectionEntry.Session,
    ): ScheduleSnapshot {
        val projections =
            entries.groupBy(ProjectionEntry.Session::programId).map { (programId, sessions) ->
                val run = ProgramRun("run-$programId", programId, Instant.EPOCH, today)
                Projection(
                    programId = programId,
                    programName = sessions.first().programName,
                    run = run,
                    entries = sessions,
                    currentPhaseId = "$programId-phase",
                    endDate = sessions.maxOfOrNull(ProjectionEntry.Session::date),
                    isComplete = false,
                )
            }
        return ScheduleSnapshot(ScheduleDay(today, zone), projections)
    }

    private fun session(
        programId: String,
        sessionId: String,
        name: String,
        date: LocalDate,
        timeOfDayMinutes: Int?,
        status: SessionStatus,
        order: Int,
    ) = ProjectionEntry.Session(
        programId = programId,
        programName = if (programId == "strength") "Strength" else "Running",
        date = date,
        occurrence = OccurrenceKey("run-$programId", SlotKey("$programId-phase", 0, "$programId-day"), sessionId),
        sessionId = sessionId,
        name = name,
        timeOfDayMinutes = timeOfDayMinutes,
        status = status,
        position = SessionPosition("Program", "$programId-phase", "Base", 1, 1, 0, 1, 1),
        planOrder = order,
    )

    private fun performed(
        id: String,
        startedAt: Instant,
        recordZone: String,
    ) = Performed(
        occurrence = null,
        programId = "strength",
        logId = id,
        startedAt = startedAt,
        zoneId = recordZone,
        state = PerformedState.COMPLETED,
        displayName = "Completed workout",
        programName = "Strength",
        exerciseIds = setOf("press"),
    )

    private data class CheckCall(
        val candidate: RecoveryCandidate,
        val performed: List<PerformedRecoverySession>,
        val planned: List<dk.rohden.denz.domain.recovery.PlannedRecoverySession>,
        val inputs: RecoveryInputs,
        val crossProgram: Boolean,
    )

    private class RecordingWorkoutLogging(
        private val records: List<Performed> = emptyList(),
    ) : WorkoutLoggingBridge {
        var requestedRange: Pair<Long, Long>? = null
            private set

        override fun observePerformed(runIds: Set<String>): Flow<List<Performed>> = flowOf(emptyList())

        override fun observePerformedInRange(
            fromEpochDay: Long,
            throughEpochDay: Long,
        ): Flow<List<Performed>> {
            requestedRange = fromEpochDay to throughEpochDay
            return flowOf(records)
        }

        override val activeWorkout: Flow<Boolean> = flowOf(false)
        override val canStart = false

        override suspend fun start(occurrence: OccurrenceKey): String? = null

        override fun logDestination(logId: String): WorkoutLogDestination? = null
    }

    private companion object {
        const val SECONDS_PER_HOUR = 3_600.0
    }
}
