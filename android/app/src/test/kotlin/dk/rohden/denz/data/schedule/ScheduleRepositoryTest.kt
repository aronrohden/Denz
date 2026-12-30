package dk.rohden.denz.data.schedule

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import assertk.assertions.isSameInstanceAs
import dk.rohden.denz.calendar.ui.toCalendarUiState
import dk.rohden.denz.data.program.start
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.schedule.Decision
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.ScheduleIntentPlan
import dk.rohden.denz.domain.schedule.ScheduleInverse
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.testing.FakeWorkoutLoggingBridge
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SharingScopes
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class ScheduleRepositoryTest {
    private val data = MasterDataFixture()
    private val sharing = SharingScopes()

    @Before
    @OptIn(ExperimentalCoroutinesApi::class)
    fun useUnconfinedMainForTickerLifecycleEvents() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    @OptIn(ExperimentalCoroutinesApi::class)
    fun close() {
        sharing.close()
        Dispatchers.resetMain()
        data.close()
    }

    @Test
    fun projectionUsesThePersistedRunAndChangesWhenTheProgramSkeletonChanges() =
        runTest {
            val startDay = LocalDate.of(2026, 12, 21)
            insertStrengthProgram()
            assertThat(data.planWriter.start("strength", startDay).await()).isEqualTo(true)

            val repository = repository()
            repository.observeProjections(10).test {
                val first = awaitItem()
                assertThat(first.today.date).isEqualTo(LocalDate.of(2026, 12, 20))
                assertThat(
                    first.projections
                        .single()
                        .sessions
                        .map { it.name to it.date },
                ).containsExactly("Push" to startDay)

                val run = storedRun()
                val skeleton = checkNotNull(data.programRepository.observeSkeleton("strength").first())
                val fresh =
                    ScheduleProjector.project(
                        skeleton,
                        run,
                        first.today.date,
                        first.today.date.plusDays(10),
                        first.today.zone,
                    )
                assertThat(
                    repository
                        .observeProjections(10)
                        .first()
                        .projections
                        .single(),
                ).isEqualTo(fresh)

                assertThat(data.planWriter.write("strength", PlanEdit.SetSessionName("session", "Pull")).await())
                    .isEqualTo(true)

                val updated = awaitItem()
                assertThat(
                    updated.projections
                        .single()
                        .sessions
                        .map { it.name to it.date },
                ).containsExactly("Pull" to startDay)
                val updatedSkeleton = checkNotNull(data.programRepository.observeSkeleton("strength").first())
                assertThat(updated.projections.single())
                    .isEqualTo(
                        ScheduleProjector.project(
                            updatedSkeleton,
                            run,
                            updated.today.date,
                            updated.today.date.plusDays(10),
                            updated.today.zone,
                        ),
                    )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun noWorkoutLoggingContributesNoPerformedRecordsAndCannotStart() {
        val bridge = NoWorkoutLogging()

        assertThat(runBlocking { bridge.observePerformed(setOf("run")).first() }).isEqualTo(emptyList())
        assertThat(runBlocking { bridge.observePerformedInRange(0L, 365L).first() }).isEqualTo(emptyList())
        assertThat(runBlocking { bridge.activeWorkout.first() }).isEqualTo(false)
        assertThat(bridge.canStart).isEqualTo(false)
        assertThat(bridge.logDestination("log")).isEqualTo(null)
    }

    @Test(timeout = 30_000)
    fun performedRecordsFromTheBridgeMoveTheRunAndDiscardingTheLogRestoresItsDates() =
        runTest {
            val startDay = LocalDate.of(2026, 12, 21)
            insertStrengthProgramWithTwoSessions()
            assertThat(data.planWriter.start("strength", startDay).await()).isEqualTo(true)
            val run = storedRun()
            val bridge = FakeWorkoutLoggingBridge()
            val repository = repository(bridge)

            repository.observeProjections(10).test {
                val initial = awaitItem().projections.single()
                assertThat(initial.sessions.map { it.name to it.date })
                    .containsExactly("Push" to startDay, "Pull" to startDay.plusDays(1))

                bridge.performedRecords.value =
                    listOf(
                        Performed(
                            occurrence = OccurrenceKey(run.id, SlotKey("base", 0, "day"), "session"),
                            programId = "strength",
                            logId = "log-push",
                            startedAt = LocalDate.of(2026, 12, 20).atTime(22, 30).toInstant(ZoneOffset.UTC),
                            zoneId = ZoneOffset.UTC.id,
                            state = PerformedState.STARTED,
                            displayName = "Push snapshot",
                            programName = "Strength snapshot",
                            exerciseIds = setOf("bench"),
                        ),
                    )
                val performed = awaitItem().projections.single()
                assertThat(performed.sessions.map { it.date to it.status })
                    .containsExactly(
                        LocalDate.of(2026, 12, 20) to SessionStatus.DONE,
                        LocalDate.of(2026, 12, 21) to SessionStatus.PLANNED,
                    )

                bridge.performedRecords.value = emptyList()
                val discarded = awaitItem().projections.single()
                assertThat(discarded.sessions.map { it.name to it.date })
                    .containsExactly("Push" to startDay, "Pull" to startDay.plusDays(1))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun changingOneProgramReusesTheOtherMemoizedProjectionAndMatchesFreshCalculation() =
        runTest {
            val startDay = LocalDate.of(2026, 12, 21)
            insertStrengthProgram()
            insertRunningProgram()
            assertThat(data.planWriter.start("strength", startDay).await()).isEqualTo(true)
            assertThat(data.planWriter.start("running", startDay.plusDays(1)).await()).isEqualTo(true)

            val repository = repository()
            repository.observeProjections(10).test {
                val initial = awaitItem()
                val initialRunning = initial.projections.single { it.programId == "running" }

                assertThat(data.planWriter.write("strength", PlanEdit.SetSessionName("session", "Pull")).await())
                    .isEqualTo(true)

                val updated = awaitItem()
                val running = updated.projections.single { it.programId == "running" }
                val strength = updated.projections.single { it.programId == "strength" }
                assertThat(running).isSameInstanceAs(initialRunning)
                assertThat(strength.sessions.single().name).isEqualTo("Pull")

                val runningSkeleton = checkNotNull(data.programRepository.observeSkeleton("running").first())
                val freshRunning =
                    ScheduleProjector.project(
                        runningSkeleton,
                        storedRun("running"),
                        updated.today.date,
                        updated.today.date.plusDays(10),
                        updated.today.zone,
                    )
                assertThat(running).isEqualTo(freshRunning)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun projectionRecalculationRunsAwayFromTheMainThread() =
        runTest {
            val startDay = LocalDate.of(2026, 12, 21)
            insertStrengthProgram()
            assertThat(data.planWriter.start("strength", startDay).await()).isEqualTo(true)
            val projectionThreads = CopyOnWriteArrayList<Thread>()
            val repository =
                repository(
                    projector = { skeleton, run, today, horizon, zone, decisions, performed ->
                        projectionThreads += Thread.currentThread()
                        ScheduleProjector.project(skeleton, run, today, horizon, zone, decisions, performed)
                    },
                )

            repository.observeProjections(10).first()

            assertThat(projectionThreads).isNotEmpty()
            assertThat(projectionThreads.none { it === Looper.getMainLooper().thread }).isEqualTo(true)
        }

    @Test
    fun planEditsWaitForAnActiveWorkoutButPerformedAndDecisionChangesApplyImmediately() =
        runTest {
            val startDay = LocalDate.of(2026, 12, 21)
            insertStrengthProgramWithTwoSessions()
            assertThat(data.planWriter.start("strength", startDay).await()).isEqualTo(true)
            val run = storedRun()
            val bridge = FakeWorkoutLoggingBridge()
            val repository = repository(bridge)
            val targetDay = startDay.plusDays(3)

            repository.observeProjections(10).test {
                val initial = awaitItem().projections.single()
                assertThat(initial.sessions.map { it.name to it.date })
                    .containsExactly("Push" to startDay, "Pull" to startDay.plusDays(1))

                bridge.activeWorkout.value = true
                assertThat(data.planWriter.write("strength", PlanEdit.SetSessionName("session-2", "Deadlift")).await())
                    .isEqualTo(true)

                bridge.performedRecords.value =
                    listOf(
                        Performed(
                            occurrence = OccurrenceKey(run.id, SlotKey("base", 0, "day"), "session"),
                            programId = "strength",
                            logId = "log-push",
                            startedAt = startDay.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            zoneId = ZoneOffset.UTC.id,
                            state = PerformedState.STARTED,
                            displayName = "Push snapshot",
                            programName = "Strength snapshot",
                        ),
                    )
                val performedSnapshot = awaitItem().projections.single()
                assertThat(performedSnapshot.sessions.map { it.name to (it.date to it.status) })
                    .containsExactly(
                        "Push" to (startDay to SessionStatus.DONE),
                        "Pull" to (startDay.plusDays(1) to SessionStatus.PLANNED),
                    )

                val decision =
                    Decision.MoveSession(
                        "move-pull",
                        data.clock.instant(),
                        OccurrenceKey(run.id, SlotKey("base", 0, "day-2"), "session-2"),
                        targetDay,
                        startDay,
                    )
                val stored =
                    ScheduleWriter(data.database, data.queue, data.clock, data.planWriter)
                        .write(
                            "strength",
                            run.id,
                            ScheduleIntentPlan(listOf(decision), ScheduleInverse(setOf(decision.id))),
                        ).await()
                assertThat(stored).isEqualTo(true)
                val decisionSnapshot = awaitItem().projections.single()
                assertThat(decisionSnapshot.sessions.map { it.name to it.date })
                    .containsExactly("Push" to startDay, "Pull" to targetDay)

                bridge.activeWorkout.value = false
                val afterWorkout = awaitItem().projections.single()
                assertThat(afterWorkout.sessions.map { it.name to it.date })
                    .containsExactly("Push" to startDay, "Deadlift" to targetDay)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun negativeAndExtremeSyncedRunStartDaysDoNotProduceProjections() =
        runTest {
            val startDay = LocalDate.of(2026, 12, 21)
            insertStrengthProgram()
            assertThat(data.planWriter.start("strength", startDay).await()).isEqualTo(true)
            val storedRun =
                data.database
                    .programRunDao()
                    .findLiveForProgram("strength")
                    .single()
            val repository = repository()

            data.database.programRunDao().update(storedRun.copy(startDay = -1L))
            assertThat(repository.observeProjections(10).first().projections).isEqualTo(emptyList())

            data.database.programRunDao().update(storedRun.copy(startDay = Long.MAX_VALUE))
            assertThat(repository.observeProjections(10).first().projections).isEqualTo(emptyList())
        }

    @Test(timeout = 30_000)
    fun allCollectorsShareOneCalculationAndTheHorizonFollowsTheCurrentOnes() =
        runTest {
            insertStrengthProgram()
            assertThat(data.planWriter.start("strength", LocalDate.of(2026, 12, 21)).await()).isEqualTo(true)
            val horizons = CopyOnWriteArrayList<LocalDate>()
            val repository =
                repository(
                    projector = { skeleton, run, today, horizon, zone, decisions, performed ->
                        horizons += horizon
                        ScheduleProjector.project(skeleton, run, today, horizon, zone, decisions, performed)
                    },
                )
            val today = LocalDate.of(2026, 12, 20)

            repository.observeProjections(10).test {
                val first = awaitItem()
                assertThat(repository.observeProjections(10).first()).isSameInstanceAs(first)
                assertThat(horizons).containsExactly(today.plusDays(10))

                repository.observeProjections(20).first()
                repository.observeProjections(10).first()
                // The longer collector has left: its projection still reaches far enough, so nothing is calculated.
                assertThat(horizons).containsExactly(today.plusDays(10), today.plusDays(20))
                // The next change is calculated only as far as the collector that is left wants.
                assertThat(data.planWriter.write("strength", PlanEdit.SetSessionName("session", "Pull")).await())
                    .isEqualTo(true)
                var renamed = awaitItem()
                while (renamed.projections
                        .single()
                        .sessions
                        .single()
                        .name != "Pull"
                ) {
                    renamed = awaitItem()
                }

                assertThat(horizons).containsExactly(today.plusDays(10), today.plusDays(20), today.plusDays(10))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun theHorizonIsCappedSoThatAFarRequestCannotGrowWithoutBound() =
        runTest {
            insertStrengthProgram()
            assertThat(data.planWriter.start("strength", LocalDate.of(2026, 12, 21)).await()).isEqualTo(true)
            val horizons = CopyOnWriteArrayList<LocalDate>()
            val repository =
                repository(
                    projector = { skeleton, run, today, horizon, zone, decisions, performed ->
                        horizons += horizon
                        ScheduleProjector.project(skeleton, run, today, horizon, zone, decisions, performed)
                    },
                )

            repository.observeProjections(Long.MAX_VALUE).first()

            assertThat(horizons).containsExactly(LocalDate.of(2026, 12, 20).plusDays(37_000))
        }

    @Test(timeout = 30_000)
    fun anOpenCalendarThatPassesMidnightMarksTheSessionMissedAndMovesToday() =
        runTest {
            val today = LocalDate.of(2026, 12, 20)
            insertStrengthProgramWithTwoSessions()
            assertThat(data.planWriter.start("strength", today).await()).isEqualTo(true)
            // Push is trained, so Pull stays on its day. The app is opened on that day.
            val bridge = FakeWorkoutLoggingBridge()
            bridge.performedRecords.value =
                listOf(
                    Performed(
                        occurrence = OccurrenceKey(storedRun().id, SlotKey("base", 0, "day"), "session"),
                        programId = "strength",
                        logId = "log-push",
                        startedAt = data.clock.instant(),
                        zoneId = ZoneOffset.UTC.id,
                        state = PerformedState.COMPLETED,
                        displayName = "Push",
                        programName = "Strength",
                    ),
                )
            val clock = MutableClock(data.clock.instant() + Duration.ofDays(1))
            val resumes = CopyOnWriteArrayList<() -> Unit>()
            val repository =
                repository(
                    workoutLogging = bridge,
                    clock = clock,
                    resumes =
                        ScheduleResumeEvents { resume ->
                            resumes += resume
                            { resumes -= resume }
                        },
                )

            repository.observeProjections(10).test {
                val before = awaitItem()
                assertThat(
                    before.projections
                        .single()
                        .sessions
                        .last()
                        .status,
                ).isEqualTo(SessionStatus.TODAY)

                clock.advance(Duration.ofDays(1))
                resumes.forEach { it() }

                val after = awaitItem()
                assertThat(
                    after.projections
                        .single()
                        .sessions
                        .last()
                        .status,
                ).isEqualTo(SessionStatus.MISSED)
                val days =
                    after
                        .toCalendarUiState(DayOfWeek.MONDAY)
                        .monthModels
                        .flatMap { it.days }
                assertThat(days.filter { it.isToday }.map { it.date }.distinct()).containsExactly(today.plusDays(2))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test(timeout = 30_000)
    fun aZoneChangeThatMovesTheDateMakesTomorrowsSessionTodays() =
        runTest {
            val tomorrow = LocalDate.of(2026, 12, 21)
            insertStrengthProgram()
            assertThat(data.planWriter.start("strength", tomorrow).await()).isEqualTo(true)
            var zone: ZoneId = ZoneOffset.UTC
            val repository = repository(zones = { zone })

            repository.observeProjections(10).test {
                assertThat(
                    awaitItem()
                        .projections
                        .single()
                        .sessions
                        .single()
                        .status,
                ).isEqualTo(SessionStatus.PLANNED)

                // 08:00 UTC on the 20th is already the 21st at UTC+18.
                zone = ZoneOffset.ofHours(18)
                val context = ApplicationProvider.getApplicationContext<Context>()
                context.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED).setPackage(context.packageName))
                shadowOf(Looper.getMainLooper()).idle()

                val changed = awaitItem()
                assertThat(changed.today.date).isEqualTo(tomorrow)
                assertThat(
                    changed.projections
                        .single()
                        .sessions
                        .single()
                        .status,
                ).isEqualTo(SessionStatus.TODAY)
                cancelAndIgnoreRemainingEvents()
            }
        }

    private suspend fun insertStrengthProgram() {
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("base", "strength", name = "Base"))
        data.insertDays(dayRow("day", "strength", "base"))
        data.insertSessions(sessionRow("session", "strength", "day", name = "Push"))
    }

    private suspend fun insertRunningProgram() {
        data.insert(programRow("running", "Running"))
        data.insertPhases(phaseRow("running-phase", "running", name = "Easy"))
        data.insertDays(dayRow("running-day", "running", "running-phase"))
        data.insertSessions(sessionRow("running-session", "running", "running-day", name = "Run"))
    }

    private suspend fun insertStrengthProgramWithTwoSessions() {
        insertStrengthProgram()
        data.insertDays(dayRow("day-2", "strength", "base", position = 1))
        data.insertSessions(sessionRow("session-2", "strength", "day-2", name = "Pull"))
    }

    private suspend fun storedRun(programId: String = "strength"): ProgramRun {
        val stored =
            data.database
                .programRunDao()
                .findLiveForProgram(programId)
                .single()
        return ProgramRun(stored.id, stored.programId, stored.createdAt, LocalDate.ofEpochDay(stored.startDay))
    }

    private fun repository(
        workoutLogging: WorkoutLoggingBridge = NoWorkoutLogging(),
        projector: ProjectionCalculator? = null,
        clock: Clock = data.clock,
        zones: ScheduleZoneProvider = ScheduleZoneProvider { ZoneOffset.UTC },
        resumes: ScheduleResumeEvents = ScheduleResumeEvents { {} },
    ) = ScheduleRepository(
        database = data.database,
        programs = data.programRepository,
        ticker = DayTicker(ApplicationProvider.getApplicationContext(), clock, Dispatchers.Default, zones, resumes),
        workoutLogging = workoutLogging,
        dispatcher = Dispatchers.Default,
        calculateProjection =
            projector ?: { skeleton, run, today, horizon, zone, decisions, performed ->
                ScheduleProjector.project(skeleton, run, today, horizon, zone, decisions, performed)
            },
        sharingScope = sharing.create(),
    )
}
