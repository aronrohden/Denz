package dk.rohden.denz.data.timer

import android.content.Context
import android.media.AudioManager
import android.net.ConnectivityManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.Finish
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.RecordingRingtone
import dk.rohden.denz.testing.RecordingRingtoneManager
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.forgetVibrations
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.restWorkout
import dk.rohden.denz.testing.vibratedAsNotification
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** The rest across the background and the end of the process, and how its end is signalled. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [RecordingRingtone::class, RecordingRingtoneManager::class])
class RestTimerEndTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clock = MutableClock(NOW)
    private val data = MasterDataFixture(clock)
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val store get() = workouts.store
    private val rest get() = workouts.rest
    private var passed = 0L

    @Before
    fun seed() {
        RecordingRingtone.reset()
        data.seed()
        data.addChestExercise("press", "Bench press")
    }

    @After
    fun close() {
        harness.close()
        data.close()
    }

    /** A workout with sets of 90 s rest, the first of them just completed. */
    private fun startResting() {
        start()
        complete("press-1")
        assertThat(timer()).isNotNull()
    }

    private fun start() {
        val owner = workouts.await { workouts.installId.get() }
        workouts.await { store.start(restWorkout(owner, restEntry("press", 90.0, 90.0, 90.0))).await() }
        harness.awaitTrue { "press" in workouts.restInfo.info.value }
    }

    private fun complete(setId: String) {
        store.apply(CompleteSet(setId, SetValues(reps = 8, weightKg = 60.0)))
        harness.runCurrent()
    }

    private fun timer(): RestTimer? = rest.state.value

    private fun secondsLeft() = timer()?.let { rest.millisLeft(it) / 1_000 }

    /** Moves the device clock and the waiting on it together. */
    private fun pass(seconds: Long) {
        clock.advance(Duration.ofSeconds(seconds))
        passed += seconds
        harness.advanceBy(passed * 1_000)
        harness.runCurrent()
    }

    private fun stored() = runBlocking { workouts.deviceState.data.first()[RestTimerStore.KEY] }

    private fun restartAfter(seconds: Long) {
        workouts.endProcess()
        clock.advance(Duration.ofSeconds(seconds))
    }

    private fun ringer(mode: Int) {
        context.getSystemService(AudioManager::class.java).ringerMode = mode
    }

    private fun soundOn() = runBlocking { workouts.device.setRestEndSound(true) }

    private fun assertSignals(
        vibrated: Boolean,
        sounds: Int,
    ) {
        assertThat(vibratedAsNotification()).isEqualTo(vibrated)
        assertThat(RecordingRingtone.played).isEqualTo(sounds)
    }

    @Test
    fun byDefaultTheEndVibratesOnceAndPlaysNoSound() {
        startResting()
        pass(89)
        assertSignals(vibrated = false, sounds = 0)

        pass(1)

        assertThat(timer()).isNull()
        assertSignals(vibrated = true, sounds = 0)
        forgetVibrations()
        pass(600)
        assertSignals(vibrated = false, sounds = 0)
    }

    @Test
    fun withSoundOnAndANormalRingerTheEndPlaysOneSound() {
        ringer(AudioManager.RINGER_MODE_NORMAL)
        soundOn()
        startResting()

        pass(90)

        assertSignals(vibrated = true, sounds = 1)
    }

    @Test
    fun aSilentOrVibratingRingerPlaysNoSound() {
        soundOn()
        startResting()
        ringer(AudioManager.RINGER_MODE_SILENT)
        pass(90)
        assertThat(RecordingRingtone.played).isEqualTo(0)

        complete("press-2")
        ringer(AudioManager.RINGER_MODE_VIBRATE)
        pass(90)

        assertThat(timer()).isNull()
        assertThat(RecordingRingtone.played).isEqualTo(0)
    }

    @Test
    fun withBothOffTheRestStillEndsAndNothingIsSignalled() {
        runBlocking { workouts.device.setRestEndVibrate(false) }
        startResting()

        pass(90)

        assertThat(timer()).isNull()
        assertSignals(vibrated = false, sounds = 0)
    }

    @Test
    fun soundTurnedOnCountsForTheNextEndWithoutARestart() {
        startResting()
        pass(90)
        assertThat(RecordingRingtone.played).isEqualTo(0)

        soundOn()
        complete("press-2")
        pass(90)

        assertThat(RecordingRingtone.played).isEqualTo(1)
    }

    @Test
    fun aSetLoggedOrTheRestSkippedBeforeTheEndIsNotSignalled() {
        soundOn()
        startResting()
        pass(60)
        val first = timer()

        complete("press-2")

        assertThat(timer()?.setId).isEqualTo("press-2")
        assertThat(timer()?.id == first?.id).isFalse()
        assertSignals(vibrated = false, sounds = 0)

        rest.skip()
        harness.runCurrent()
        pass(90)
        assertSignals(vibrated = false, sounds = 0)
    }

    @Test
    fun comingBackDuringTheRestShowsTheTimeThatIsLeft() {
        startResting()
        workouts.process.leaveFront()
        harness.runCurrent()
        // The device slept: the clock moved on and no wait ran.
        clock.advance(Duration.ofSeconds(60))

        workouts.process.comeToFront()
        harness.runCurrent()

        assertThat(secondsLeft()).isEqualTo(30)
        assertSignals(vibrated = false, sounds = 0)
        pass(30)
        assertSignals(vibrated = true, sounds = 0)
    }

    @Test
    fun aRestThatEndedWhileDenzWasNotOnScreenIsGoneOnReturnWithoutASignal() {
        startResting()
        workouts.process.leaveFront()
        harness.runCurrent()
        pass(300)
        assertSignals(vibrated = false, sounds = 0)

        workouts.process.comeToFront()
        harness.runCurrent()

        assertThat(timer()).isNull()
        assertThat(stored()).isNull()
        assertSignals(vibrated = false, sounds = 0)
    }

    @Test
    fun aSignalledRestIsNotSignalledAgainOnReturnOrAfterTheProcessEnded() {
        startResting()
        pass(90)
        forgetVibrations()

        workouts.process.leaveFront()
        harness.runCurrent()
        workouts.process.comeToFront()
        pass(1)
        restartAfter(1)
        workouts.await { store.ensureLoaded() }
        pass(600)

        assertThat(timer()).isNull()
        assertSignals(vibrated = false, sounds = 0)
    }

    @Test
    fun aRestIsBackAfterTheProcessEndedWithTheSameTimeLeft() {
        start()
        complete("press-1")
        rest.extendBy30()
        harness.runCurrent()
        val running = timer()

        restartAfter(45)
        harness.awaitTrue { timer() != null }

        assertThat(timer()).isEqualTo(running)
        assertThat(secondsLeft()).isEqualTo(75)
    }

    @Test
    fun aRestThatEndedWhileTheProcessWasGoneIsNotShownAgain() {
        startResting()

        restartAfter(300)
        harness.awaitTrue { stored() == null }

        assertThat(timer()).isNull()
        assertSignals(vibrated = false, sounds = 0)
    }

    @Test
    fun aStoredRestOfAWorkoutThatIsNoLongerThisDevicesActiveOneIsDropped() {
        startResting()
        val left = checkNotNull(stored())
        store.apply(Finish())
        harness.runCurrent()
        harness.awaitTrue { stored() == null }
        data.awaitWrites()

        // As if the process had ended before the removal was stored.
        workouts.endProcess(
            whileGone = {
                runBlocking {
                    workouts.deviceState.updateData {
                        it.toMutablePreferences().apply { set(RestTimerStore.KEY, left) }
                    }
                }
            },
        )
        harness.awaitTrue { stored() == null }

        assertThat(timer()).isNull()
    }

    @Test
    fun aClockMovedBackNeverShowsMoreThanTheWholeRest() {
        startResting()

        clock.advance(Duration.ofHours(-1))
        assertThat(secondsLeft()).isEqualTo(90)

        restartAfter(0)
        harness.awaitTrue { stored() == null }
        assertThat(timer()).isNull()
    }

    @Test
    fun inAirplaneModeAndSignedOutTheRestRunsCanBeChangedAndIsSignalled() {
        Settings.Global.putInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 1)
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        ringer(AudioManager.RINGER_MODE_NORMAL)
        soundOn()
        startResting()

        rest.extendBy30()
        harness.runCurrent()
        assertThat(secondsLeft()).isEqualTo(120)
        rest.skip()
        harness.runCurrent()
        assertThat(timer()).isNull()

        complete("press-2")
        pass(90)

        assertThat(timer()).isNull()
        assertThat(vibratedAsNotification()).isTrue()
        assertThat(RecordingRingtone.played).isEqualTo(1)
    }
}
