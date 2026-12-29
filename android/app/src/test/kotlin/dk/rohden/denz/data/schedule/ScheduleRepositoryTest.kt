package dk.rohden.denz.data.schedule

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import assertk.assertions.isSameInstanceAs
import dk.rohden.denz.data.program.start
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class ScheduleRepositoryTest {
    private val data = MasterDataFixture()

    @After
    fun close() = data.close()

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
                repository { skeleton, run, today, horizon, zone, performed ->
                    projectionThreads += Thread.currentThread()
                    ScheduleProjector.project(skeleton, run, today, horizon, zone, performed = performed)
                }

            repository.observeProjections(10).first()

            assertThat(projectionThreads).isNotEmpty()
            assertThat(projectionThreads.none { it === Looper.getMainLooper().thread }).isEqualTo(true)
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

    private suspend fun storedRun(programId: String = "strength"): ProgramRun {
        val stored =
            data.database
                .programRunDao()
                .findLiveForProgram(programId)
                .single()
        return ProgramRun(stored.id, stored.programId, stored.createdAt, LocalDate.ofEpochDay(stored.startDay))
    }

    private fun repository(projector: ProjectionCalculator? = null) =
        ScheduleRepository(
            database = data.database,
            programs = data.programRepository,
            ticker =
                DayTicker(
                    ApplicationProvider.getApplicationContext(),
                    data.clock,
                    Dispatchers.Default,
                    ScheduleZoneProvider { ZoneOffset.UTC },
                ),
            workoutLogging = NoWorkoutLogging(),
            dispatcher = Dispatchers.Default,
            calculateProjection =
                projector ?: { skeleton, run, today, horizon, zone, performed ->
                    ScheduleProjector.project(skeleton, run, today, horizon, zone, performed = performed)
                },
        )
}
