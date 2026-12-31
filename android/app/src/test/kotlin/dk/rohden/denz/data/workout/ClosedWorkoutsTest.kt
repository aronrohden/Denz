package dk.rohden.denz.data.workout

import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.data.schedule.DayTicker
import dk.rohden.denz.data.schedule.ScheduleRepository
import dk.rohden.denz.data.schedule.ScheduleResumeEvents
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.sessionRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneOffset

/** Finishing and discarding through the store and writer, read back from storage. */
@RunWith(RobolectricTestRunner::class)
class ClosedWorkoutsTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val store = workouts.store
    private val closed = ClosedWorkouts(store)
    private val sharing = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun close() {
        sharing.cancel()
        harness.close()
        data.close()
    }

    /** "Push" with one set of the press done. */
    private fun startPush(): String {
        val occurrence = workouts.startStrength()
        val id = checkNotNull(workouts.await { workouts.starter.startPlanned(occurrence) })
        val first =
            store.workout.value!!
                .exercises
                .first()
                .sets
                .first()
        store.apply(CompleteSet(first.id, SetValues(reps = 8, weightKg = 60.0)))
        harness.awaitTrue { stored(id)?.statuses()?.first() == SetStatus.Known.COMPLETED }
        return id
    }

    private fun stored(id: String): Workout? = workouts.stored(id)?.toWorkout()

    private fun Workout.statuses() = exercises.flatMap { entry -> entry.sets.map { it.status } }

    @Test
    fun finishingSkipsThePendingSetsAndUndoMakesTheSameOnesPendingAgain() {
        val id = startPush()

        closed.finish()

        assertThat(store.workout.value).isNull()
        harness.awaitTrue { stored(id)?.finishedAt != null }
        val (done, skipped) = SetStatus.Known.COMPLETED to SetStatus.Known.SKIPPED
        assertThat(stored(id)!!.state.code).isEqualTo("completed")
        assertThat(stored(id)!!.statuses()).isEqualTo(listOf(done, skipped, skipped))

        closed.undo(closed.undoable.value!!.id)

        harness.awaitTrue { stored(id)!!.state.code == "active" }
        val pending = SetStatus.Known.PENDING
        assertThat(stored(id)!!.statuses()).isEqualTo(listOf(done, pending, pending))
        assertThat(stored(id)!!.finishedAt).isNull()
        assertThat(store.workout.value?.id).isEqualTo(id)
        assertThat(closed.undoable.value).isNull()
    }

    @Test
    fun aDiscardedWorkoutIsGoneAndUndoBringsItBackUnchanged() {
        val id = startPush()
        val before = stored(id)!!

        closed.discard()

        harness.awaitTrue { stored(id)?.discardedAt != null }
        assertThat(store.workout.value).isNull()
        assertThat(closed.undoable.value?.discarded).isEqualTo(true)

        closed.undo(closed.undoable.value!!.id)

        harness.awaitTrue { stored(id)?.discardedAt == null }
        assertThat(stored(id)!!.copy(lastActivityAt = before.lastActivityAt)).isEqualTo(before)
    }

    @Test
    fun nothingIsUndoneWhileAnotherWorkoutIsActive() {
        val id = startPush()
        closed.finish()
        harness.awaitTrue { stored(id)?.finishedAt != null }
        val next = checkNotNull(workouts.await { workouts.starter.startQuick() })

        closed.undo(closed.undoable.value!!.id)

        data.awaitWrites()
        assertThat(stored(id)!!.state.code).isEqualTo("completed")
        assertThat(store.workout.value?.id).isEqualTo(next)
    }

    @Test
    fun discardingAWorkoutStartedADayEarlyReturnsItsSessionToItsPlannedDate() {
        val today = LocalDate.now(data.clock)
        val occurrence = workouts.startStrength(startDay = today.plusDays(1))
        data.insertDays(dayRow("pull-day", "strength", "base", position = 2))
        data.insertSessions(sessionRow("pull", "strength", "pull-day", name = "Pull"))
        assertThat(dateOfPush()).isEqualTo(today.plusDays(1))
        val id = checkNotNull(workouts.await { workouts.starter.startPlanned(occurrence) })
        harness.awaitTrue { stored(id) != null }
        assertThat(dateOfPush()).isEqualTo(today)

        closed.discard()
        harness.awaitTrue { stored(id)?.discardedAt != null }

        assertThat(dateOfPush()).isEqualTo(today.plusDays(1))
        assertThat(closed.undoable.value).isNotNull()
    }

    /** As the calendar shows it: projected over the plan and what the bridge reports as performed. */
    private fun dateOfPush(): LocalDate {
        val schedules =
            ScheduleRepository(
                database = data.database,
                programs = data.programRepository,
                ticker =
                    DayTicker(
                        ApplicationProvider.getApplicationContext(),
                        data.clock,
                        Dispatchers.Default,
                        ScheduleZoneProvider { ZoneOffset.UTC },
                        ScheduleResumeEvents { {} },
                    ),
                workoutLogging = workouts.bridge,
                dispatcher = Dispatchers.Default,
                calculateProjection = { skeleton, run, today, horizon, zone, decisions, performed ->
                    ScheduleProjector.project(skeleton, run, today, horizon, zone, decisions, performed)
                },
                sharingScope = sharing,
            )
        val snapshot = workouts.first(schedules.observeProjections(HORIZON_DAYS))
        return snapshot.projections
            .single()
            .entries
            .filterIsInstance<ProjectionEntry.Session>()
            .first { it.sessionId == "push" }
            .date
    }

    private companion object {
        const val HORIZON_DAYS = 30L
    }
}
