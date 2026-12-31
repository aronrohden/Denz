package dk.rohden.denz.data.workout

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.Discard
import dk.rohden.denz.domain.workout.RemoveSet
import dk.rohden.denz.domain.workout.Rename
import dk.rohden.denz.domain.workout.Restore
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ActiveWorkoutStoreTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val store = workouts.store

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun startQuick(): String = checkNotNull(workouts.await { workouts.starter.startQuick() })

    private fun startPush(): String {
        val occurrence = workouts.startStrength()
        return checkNotNull(workouts.await { workouts.starter.startPlanned(occurrence) })
    }

    private fun log(id: String) = checkNotNull(workouts.stored(id)).log

    /** Holds every later write back until the gate is opened. */
    private fun gate(): CompletableDeferred<Unit> {
        val gate = CompletableDeferred<Unit>()
        data.queue.enqueue { gate.await() }
        return gate
    }

    @Test
    fun anEditShowsAtOnceAndEditsAreStoredInOrder() {
        val id = startQuick()
        harness.awaitTrue { workouts.stored(id) != null }
        val gate = gate()

        store.apply(Rename("First"))
        store.apply(Rename("Hotel gym"))

        assertThat(store.workout.value?.name).isEqualTo("Hotel gym")
        assertThat(log(id).name).isEqualTo("Quick workout")

        gate.complete(Unit)
        harness.awaitTrue { log(id).name == "Hotel gym" }
        assertThat(log(id).nameChangedAt > NOW).isTrue()
        assertThat(log(id).noteChangedAt).isEqualTo(NOW)
        assertThat(log(id).localRevision > 1L).isTrue()
    }

    @Test
    fun rowsThatArriveWhileAnEditIsUnstoredKeepTheEditOnTop() {
        val id = startQuick()
        harness.awaitTrue { workouts.stored(id) != null }
        val gate = gate()
        store.apply(Rename("Hotel gym"))

        // As sync would, past the queue.
        runBlocking { data.database.workoutDao().update(log(id).copy(note = "From the tablet")) }

        harness.awaitTrue { store.workout.value?.note == "From the tablet" }
        assertThat(store.workout.value?.name).isEqualTo("Hotel gym")

        gate.complete(Unit)
        harness.awaitTrue { log(id).name == "Hotel gym" }
        assertThat(log(id).note).isEqualTo("From the tablet")
    }

    @Test
    fun aNewProcessReadsTheActiveWorkoutBack() {
        val id = startPush()
        harness.awaitTrue { workouts.stored(id)?.sets?.size == 3 }

        val restored = workouts.newStore()
        workouts.await { restored.ensureLoaded() }

        assertThat(restored.workout.value).isEqualTo(store.workout.value)
        assertThat(restored.workout.value?.id).isEqualTo(id)
    }

    @Test
    fun readingWithNoWorkoutMakesNoInstallId() {
        workouts.await { store.ensureLoaded() }

        assertThat(store.workout.value).isNull()
        assertThat(workouts.await { workouts.installId.find() }).isNull()
    }

    @Test
    fun aRejectedWriteDropsTheEditAndSaysSo() {
        val id = startQuick()
        harness.awaitTrue { workouts.stored(id) != null }
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER rejects BEFORE UPDATE ON workout_log BEGIN SELECT RAISE(ABORT, 'full'); END",
        )

        store.apply(Rename("Hotel gym"))

        harness.awaitTrue { store.writeFailed.value }
        assertThat(store.workout.value?.name).isEqualTo("Quick workout")
        assertThat(log(id).name).isEqualTo("Quick workout")
        store.writeFailureShown()
        assertThat(store.writeFailed.value).isFalse()
    }

    @Test
    fun loggedSetsAreStoredWithTheirValues() {
        val id = startPush()
        val set =
            checkNotNull(store.workout.value)
                .exercises
                .first()
                .sets
                .first()

        store.apply(CompleteSet(set.id, SetValues(reps = 8, weightKg = 60.0)))

        harness.awaitTrue { workouts.stored(id)?.sets?.any { it.status == "completed" } == true }
        val row = checkNotNull(workouts.stored(id)).sets.single { it.id == set.id }
        assertThat(row.reps).isEqualTo(8)
        assertThat(row.completedAt).isNotNull()
        assertThat(
            store.workout.value
                ?.set(set.id)
                ?.status,
        ).isEqualTo(SetStatus.Known.COMPLETED)
    }

    @Test
    fun discardingTombstonesTheRowsAndRestoringKeepsARemovedSetAway() {
        val id = startPush()
        val removed =
            checkNotNull(store.workout.value)
                .exercises
                .first()
                .sets
                .first()
                .id
        store.apply(RemoveSet(removed))
        harness.awaitTrue { workouts.stored(id)?.sets?.any { it.deletedAt != null } == true }

        store.apply(Discard())
        harness.awaitTrue { workouts.stored(id)?.log?.deletedAt != null }

        assertThat(store.workout.value).isNull()
        val discarded = checkNotNull(workouts.stored(id))
        assertThat(discarded.sets.all { it.deletedAt != null }).isTrue()
        assertThat(discarded.exercises.all { it.deletedAt == discarded.log.deletedAt }).isTrue()

        store.apply(Restore)

        harness.awaitTrue { workouts.stored(id)?.log?.deletedAt == null }
        val restored = checkNotNull(workouts.stored(id))
        assertThat(restored.sets.filter { it.deletedAt != null }.map { it.id }).isEqualTo(listOf(removed))
        harness.awaitTrue {
            store.workout.value
                ?.exercises
                ?.sumOf { it.sets.size } == 2
        }
    }
}
