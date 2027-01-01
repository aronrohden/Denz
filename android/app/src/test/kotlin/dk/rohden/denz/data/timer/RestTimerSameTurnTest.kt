package dk.rohden.denz.data.timer

import android.os.Looper
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.UndoComplete
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.restWorkout
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** On the app's own main dispatcher, nothing has to run between a logged set and its rest timer. */
@RunWith(RobolectricTestRunner::class)
class RestTimerSameTurnTest {
    private val data = MasterDataFixture()
    private val workouts = WorkoutFixture(data)

    @After
    fun close() = data.close()

    @Test
    fun theStateChangesInTheSameDispatcherTurnAsTheEdit() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        val owner = workouts.await { workouts.installId.get() }
        runBlocking { workouts.store.start(restWorkout(owner, restEntry("press", 90.0, 90.0))) }
        while (workouts.restInfo.info.value
                .isEmpty()
        ) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        assertThat(
            workouts.rest.state.value,
        ).isNull()

        workouts.store.apply(CompleteSet("press-1", SetValues(reps = 8, weightKg = 60.0)))
        assertThat(
            workouts.rest.state.value
                ?.setId,
        ).isEqualTo("press-1")

        workouts.store.apply(UndoComplete("press-1"))
        assertThat(workouts.rest.state.value).isNull()
    }
}
