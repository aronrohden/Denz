package dk.rohden.denz.data.timer

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.notifications.DenzPendingIntents
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.restWorkout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * The application scope of the controller is held here, so that what is left to it does not run until the test lets it,
 * as it does off the main thread in the app.
 */
@RunWith(RobolectricTestRunner::class)
class RestTimerStorageThreadTest {
    private val data = MasterDataFixture()
    private val workouts = WorkoutFixture(data)
    private val scheduler = TestCoroutineScheduler()
    private val background = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))

    @After
    fun close() {
        background.cancel()
        scheduler.runCurrent()
        data.close()
    }

    @Test
    fun theTimerIsShownAtOnceButStoredOnlyByTheApplicationScope() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        val owner = workouts.await { workouts.installId.get() }
        // A store of its own, as the fixture's controller follows the fixture's and would store the rest as well.
        val store = workouts.newStore()
        runBlocking { store.start(restWorkout(owner, restEntry("press", 90.0, 90.0))) }
        val info = RestInfoSource(store, data.exerciseRepository, Dispatchers.Default, data.scope)
        while (info.info.value.isEmpty()) idle()
        var writes = 0
        workouts.deviceState.beforeWrite = { writes++ }
        val rest = controller(store, info)
        rest.start()
        scheduler.runCurrent()
        idle()
        scheduler.runCurrent()
        writes = 0

        store.apply(CompleteSet("press-1", SetValues(reps = 8, weightKg = 60.0)))
        idle()

        assertThat(rest.state.value?.setId).isEqualTo("press-1")
        assertThat(writes).isEqualTo(0)
        assertThat(stored()).isNull()

        scheduler.runCurrent()

        assertThat(stored()).isEqualTo(rest.state.value)

        rest.skip()
        idle()

        assertThat(stored()?.setId).isEqualTo("press-1")

        scheduler.runCurrent()

        assertThat(
            runBlocking {
                workouts.deviceState.data
                    .first()
                    .asMap()
                    .keys
            },
        ).isEmpty()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(1)
    }

    private fun stored() = runBlocking { workouts.restTimers.load(data.clock.instant()) }

    private fun controller(
        store: ActiveWorkoutStore,
        info: RestInfoSource,
    ): RestTimerController {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        return RestTimerController(
            store,
            info,
            workouts.restTimers,
            RestAlerter(context, workouts.device, Dispatchers.Unconfined),
            RestEndAlarm(context, DenzPendingIntents(context), data.clock),
            data.clock,
            workouts.process.lifecycle,
            background,
        )
    }
}
