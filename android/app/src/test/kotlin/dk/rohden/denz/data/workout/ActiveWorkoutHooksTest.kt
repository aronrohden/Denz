package dk.rohden.denz.data.workout

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.AddSet
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.Finish
import dk.rohden.denz.domain.workout.Rename
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.UndoComplete
import dk.rohden.denz.domain.workout.WorkoutEvent
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/** What other features are told of the running workout. */
@RunWith(RobolectricTestRunner::class)
class ActiveWorkoutHooksTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val store = workouts.store

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun startPush(): String {
        val occurrence = workouts.startStrength()
        val id = checkNotNull(workouts.await { workouts.starter.startPlanned(occurrence) })
        harness.awaitTrue { workouts.stored(id)?.sets?.size == 3 }
        return id
    }

    private fun sets() =
        checkNotNull(store.workout.value)
            .exercises
            .flatMap { it.sets }

    private fun complete(setId: String) = store.apply(CompleteSet(setId, SetValues(reps = 8, weightKg = 60.0)))

    @Test
    fun theSnapshotNamesTheExercisesAndSetsWithTheirStatusAndCooldown() {
        val id = startPush()
        val workout = checkNotNull(store.workout.value)
        val press = workout.exercises.first()

        complete(press.sets.first().id)

        val snapshot = checkNotNull(store.active.value)
        assertThat(snapshot.workoutId).isEqualTo(id)
        assertThat(snapshot.name).isEqualTo("Push")
        assertThat(snapshot.startedAt).isEqualTo(NOW)
        assertThat(snapshot.currentExerciseId).isEqualTo(press.id)
        assertThat(snapshot.currentSetId).isEqualTo(press.sets[1].id)
        assertThat(snapshot.exercises.map { it.entryId }).isEqualTo(workout.exercises.map { it.id })
        assertThat(snapshot.exercises.map { it.exerciseId }).containsExactly("press", "fly")
        assertThat(snapshot.exercises.map { it.optionId }).isEqualTo(workout.exercises.map { it.optionId })
        assertThat(snapshot.exercises.map { it.status })
            .containsExactly(ExerciseStatus.CURRENT, ExerciseStatus.PENDING)
        val logged = snapshot.exercises.first().sets
        assertThat(logged.map { it.id }).isEqualTo(press.sets.map { it.id })
        assertThat(logged.map { it.kind }).containsExactly(SetKind.Known.WORKING, SetKind.Known.WORKING)
        assertThat(logged.map { it.status }).containsExactly(SetStatus.Known.COMPLETED, SetStatus.Known.PENDING)
        assertThat(logged.map { it.cooldownSeconds }).isEqualTo(press.sets.map { it.cooldownSeconds })
        assertThat(logged.first().cooldownSeconds).isNotNull()
    }

    @Test
    fun aCompletedAnUndoneAndAFinishedSetAreToldOnce() {
        val id = startPush()
        val first = sets().first()

        runBlocking {
            store.events.test {
                complete(first.id)
                assertThat(awaitItem())
                    .isEqualTo(WorkoutEvent.SetCompleted(first.id, "press", first.cooldownSeconds, NOW))

                // A second tap and a rename have nothing to tell.
                complete(first.id)
                store.apply(Rename("Hotel gym"))
                expectNoEvents()

                store.apply(UndoComplete(first.id))
                assertThat(awaitItem()).isEqualTo(WorkoutEvent.SetUndone(first.id))

                store.apply(Finish())
                assertThat(awaitItem()).isEqualTo(WorkoutEvent.Finished(id, NOW))
                expectNoEvents()
            }
        }
        assertThat(store.active.value).isNull()
    }

    @Test
    fun aNewProcessHandsOutTheStoredWorkoutOnDemand() {
        val id = startPush()
        val first = sets().first()
        complete(first.id)
        val before = store.active.value

        workouts.endProcess()
        val restored = workouts.store
        assertThat(restored.active.value).isNull()
        workouts.await { restored.ensureLoaded() }

        val snapshot = checkNotNull(restored.active.value)
        assertThat(snapshot).isEqualTo(before)
        assertThat(snapshot.workoutId).isEqualTo(id)
        assertThat(
            snapshot.exercises
                .first()
                .sets
                .first()
                .status,
        ).isEqualTo(SetStatus.Known.COMPLETED)
        assertThat(snapshot.currentSetId).isEqualTo(
            snapshot.exercises
                .first()
                .sets[1]
                .id,
        )
    }

    @Test
    fun aConsumerThatNeverKeepsUpDoesNotDelayLogging() {
        val id = startPush()
        val first = sets().first()
        val stuck = data.scope.launch { store.events.collect { awaitCancellation() } }

        // Far more events than are buffered: every one is applied while the consumer still holds the first.
        repeat(100) {
            complete(first.id)
            assertThat(sets().first().status).isEqualTo(SetStatus.Known.COMPLETED)
            store.apply(UndoComplete(first.id))
            assertThat(sets().first().status).isEqualTo(SetStatus.Known.PENDING)
        }
        complete(first.id)
        store.apply(AddSet(checkNotNull(store.workout.value).exercises.first().id, first.copy(id = "added")))

        harness.awaitTrue { workouts.stored(id)?.sets?.any { it.id == "added" } == true }
        assertThat(
            checkNotNull(workouts.stored(id))
                .sets
                .single { it.id == first.id }
                .status,
        ).isEqualTo("completed")
        stuck.cancel()
    }

    @Test
    fun theLatestFinishedTimeIsThatOfTheLatestFinishedWorkoutStillThere() {
        val id = startPush()
        val latest = { workouts.first(workouts.repository.observeLatestFinishedAt()) }
        assertThat(latest()).isNull()

        val log = checkNotNull(workouts.stored(id)).log
        val yesterday = Instant.parse("2026-12-19T18:00:00Z")

        fun add(
            logId: String,
            state: String,
            finishedAt: Instant,
            deletedAt: Instant? = null,
        ) = workouts.await {
            data.database.workoutDao().insert(
                log.copy(id = logId, state = state, finishedAt = finishedAt, deletedAt = deletedAt),
            )
        }
        add("older", "completed", yesterday.minusSeconds(3_600))
        add("yesterday", "auto_finished", yesterday)
        add("discarded", "completed", NOW, deletedAt = NOW)

        assertThat(latest()).isEqualTo(yesterday)
    }
}
