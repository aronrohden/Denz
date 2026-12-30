package dk.rohden.denz.data.workout

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.data.masterdata.ExerciseReferences
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.domain.workout.Discard
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WorkoutExerciseReferenceCheckTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)

    /** As the app has it, without the checks of other features. */
    private val exercises =
        ExerciseRepository(
            ApplicationProvider.getApplicationContext<Context>(),
            data.database,
            data.queue,
            data.clock,
            setOf(WorkoutExerciseReferenceCheck(data.database)),
        )

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun logPush(): String {
        val occurrence = workouts.startStrength()
        val id = checkNotNull(workouts.await { workouts.starter.startPlanned(occurrence) })
        harness.awaitTrue { workouts.stored(id)?.sets?.size == 3 }
        return id
    }

    private fun references(id: String) = runBlocking { exercises.observeReferences(id).first() }

    private fun delete(id: String) = workouts.await { exercises.delete(id) }

    @Test
    fun aLoggedExerciseAndItsOptionCanOnlyBeArchived() {
        logPush()
        data.addChestExercise("unused", "Dip")

        assertThat(references("press"))
            .isEqualTo(ExerciseReferences(exercise = true, optionIds = setOf("press-option")))
        assertThat(delete("press")).isNull()
        assertThat(data.exerciseRow("press")?.deletedAt).isNull()
        assertThat(references("unused")).isEqualTo(ExerciseReferences())
        assertThat(delete("unused")).isNotNull()
    }

    @Test
    fun aDiscardedWorkoutRefersToNothing() {
        val id = logPush()

        workouts.store.apply(Discard())
        harness.awaitTrue { workouts.stored(id)?.log?.deletedAt != null }

        assertThat(references("press")).isEqualTo(ExerciseReferences())
    }
}
