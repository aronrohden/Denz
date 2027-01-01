package dk.rohden.denz.notifications

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.timer.RestEndHandler
import dk.rohden.denz.data.timer.RestEndReceiver
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.Finish
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.UndoComplete
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.forgetVibrations
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.restWorkout
import dk.rohden.denz.testing.vibratedAsNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Duration

private const val LENGTH_SECONDS = 90L

/** The alarm at the end of a rest, and the "Rest over" notification it leads to. */
@RunWith(RobolectricTestRunner::class)
class CooldownFinishedTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val clock = MutableClock(NOW)
    private val data = MasterDataFixture(clock)
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private var passed = 0L

    @Before
    fun seed() {
        data.seed()
        data.addChestExercise("press", "Chest Press")
    }

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private val rest get() = workouts.rest

    private fun poster() =
        NotificationPoster(
            context,
            workouts.notificationPrefs,
            workouts.notificationGate,
            NotificationChannels(context),
            Dispatchers.Default,
        )

    private fun renderer() =
        CooldownFinishedRenderer(
            context,
            poster(),
            DenzPendingIntents(context),
            workouts.store,
            data.exerciseRepository,
            workouts.process.lifecycle,
            scope,
        )

    /** As the receiver does, in the process there is now. */
    private fun deliver(timerId: String) =
        workouts.await { RestEndHandler(workouts.rest, renderer(), workouts.pinnedSession(), clock).handle(timerId) }

    private fun startResting(): RestTimer {
        val owner = workouts.await { workouts.installId.get() }
        val workout = restWorkout(owner, restEntry("press", 90.0, 90.0, 90.0, 90.0))
        workouts.await { workouts.store.start(workout).await() }
        harness.awaitTrue { "press" in workouts.restInfo.info.value }
        complete("press-1")
        return checkNotNull(rest.state.value)
    }

    private fun complete(setId: String) {
        workouts.store.apply(CompleteSet(setId, SetValues(reps = 8, weightKg = 60.0)))
        harness.runCurrent()
    }

    /** Moves the device clock alone, as while the device sleeps. */
    private fun sleep(seconds: Long) = clock.advance(Duration.ofSeconds(seconds))

    /** Moves the device clock and the waiting on it together. */
    private fun pass(seconds: Long) {
        sleep(seconds)
        passed += seconds
        harness.advanceBy(passed * 1_000)
        harness.runCurrent()
    }

    private fun leaveDenz() {
        workouts.process.leaveFront()
        harness.runCurrent()
    }

    private fun openDenz() {
        workouts.process.comeToFront()
        harness.runCurrent()
    }

    private fun scheduled(): List<ShadowAlarmManager.ScheduledAlarm> {
        harness.runCurrent()
        return shadowOf(alarms).scheduledAlarms
    }

    private fun ShadowAlarmManager.ScheduledAlarm.timerId() =
        shadowOf(operation).savedIntent.getStringExtra(RestEndReceiver.EXTRA_TIMER_ID)

    private fun shown(): Notification? =
        shadowOf(manager).getNotification(NotificationCategory.COOLDOWN_FINISHED.notificationId)

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun route(intent: PendingIntent) =
        shadowOf(intent).savedIntent.getStringExtra(DenzPendingIntents.EXTRA_ROUTE)

    @Test
    fun theAlarmIsInexactAtTheEndOfTheRestAndReachesTheReceiverOfDenzOnly() {
        val timer = startResting()

        val alarm = scheduled().single()

        assertThat(alarm.triggerAtMs).isEqualTo(timer.endsAt.toEpochMilli())
        assertThat(alarm.type).isEqualTo(AlarmManager.RTC_WAKEUP)
        assertThat(alarm.isAllowWhileIdle).isTrue()
        assertThat(alarm.windowLengthMs).isEqualTo(-1L)
        assertThat(alarm.alarmClockInfo).isNull()
        assertThat(alarm.timerId()).isEqualTo(timer.id)
        val operation = shadowOf(alarm.operation)
        assertThat(operation.isBroadcast).isTrue()
        assertThat(operation.isImmutable).isTrue()
        assertThat(operation.savedIntent.component?.className).isEqualTo(RestEndReceiver::class.java.name)
    }

    @Test
    fun theAlarmIsMovedAndCancelledWithTheRest() {
        val first = startResting()

        rest.extendBy30()
        assertThat(scheduled().single().triggerAtMs).isEqualTo(first.endsAt.plusSeconds(30).toEpochMilli())

        sleep(10)
        complete("press-2")
        assertThat(scheduled().single().timerId()).isEqualTo(rest.state.value?.id)

        rest.skip()
        assertThat(scheduled()).isEqualTo(emptyList<Any>())

        sleep(1)
        complete("press-3")
        assertThat(scheduled().size).isEqualTo(1)
        workouts.store.apply(UndoComplete("press-3"))
        assertThat(scheduled()).isEqualTo(emptyList<Any>())

        complete("press-3")
        workouts.store.apply(Finish())
        assertThat(scheduled()).isEqualTo(emptyList<Any>())
    }

    @Test
    fun aRestThatEndsWithTheScreenOffIsToldWithTheNextSetAndVibration() {
        val timer = startResting()
        leaveDenz()
        sleep(LENGTH_SECONDS)

        deliver(timer.id)

        val notification = checkNotNull(shown())
        assertThat(notification.title()).isEqualTo("Rest over")
        assertThat(notification.text()).isEqualTo("Next: Barbell Chest Press · Set 2 of 4")
        assertThat(notification.visibility).isEqualTo(Notification.VISIBILITY_PRIVATE)
        assertThat(notification.publicVersion.title()).isEqualTo("Rest over")
        assertThat(notification.publicVersion.text()).isNull()
        assertThat(route(notification.contentIntent)).isEqualTo("workout/resting")
        assertThat(notification.flags and Notification.FLAG_AUTO_CANCEL != 0).isTrue()
        val channel = manager.getNotificationChannel(notification.channelId)
        assertThat(channel.id).isEqualTo("cooldown_finished")
        assertThat(channel.shouldVibrate()).isTrue()
        assertThat(channel.sound).isNull()
        assertThat(rest.state.value).isNull()
    }

    @Test
    fun anAlarmThatComesBeforeTheEndTellsNothing() {
        val timer = startResting()
        leaveDenz()
        sleep(LENGTH_SECONDS - 1)

        deliver(timer.id)

        assertThat(shown()).isNull()
        assertThat(rest.state.value).isEqualTo(timer)
    }

    @Test
    fun withDenzOnScreenTheAlarmFirstLeavesTheEndToTheInAppAlert() {
        val timer = startResting()
        sleep(LENGTH_SECONDS)

        deliver(timer.id)

        assertThat(shown()).isNull()
        assertThat(vibratedAsNotification()).isFalse()
        assertThat(rest.state.value).isEqualTo(timer)
        pass(LENGTH_SECONDS)
        assertThat(vibratedAsNotification()).isTrue()
        assertThat(shown()).isNull()
    }

    @Test
    fun anAlarmAfterTheInAppEndTellsNothing() {
        val timer = startResting()
        pass(LENGTH_SECONDS)
        assertThat(vibratedAsNotification()).isTrue()
        leaveDenz()

        deliver(timer.id)

        assertThat(shown()).isNull()
    }

    @Test
    fun aRestToldByTheAlarmIsNotSignalledAgainAndItsNotificationGoesWhenDenzIsOpened() {
        renderer().start()
        val timer = startResting()
        leaveDenz()
        sleep(LENGTH_SECONDS)
        deliver(timer.id)
        assertThat(shown()).isNotNull()
        forgetVibrations()

        openDenz()
        pass(LENGTH_SECONDS)

        harness.awaitTrue { shown() == null }
        assertThat(vibratedAsNotification()).isFalse()
        leaveDenz()
        deliver(timer.id)
        assertThat(shown()).isNull()
    }

    @Test
    fun theNotificationGoesWhenTheNextSetIsLogged() {
        renderer().start()
        harness.runCurrent()
        val timer = startResting()
        leaveDenz()
        sleep(LENGTH_SECONDS)
        deliver(timer.id)
        assertThat(shown()).isNotNull()

        // As from the pinned card, without Denz being opened.
        complete("press-2")

        harness.awaitTrue { shown() == null }
    }

    @Test
    fun aSkippedRestIsNeverTold() {
        val timer = startResting()
        leaveDenz()

        rest.skipIfId(timer.id)

        assertThat(scheduled()).isEqualTo(emptyList<Any>())
        sleep(LENGTH_SECONDS)
        deliver(timer.id)
        assertThat(shown()).isNull()
    }

    @Test
    fun fiveMinutesAfterTheEndTheRestIsStillTold() {
        val timer = startResting()
        leaveDenz()
        sleep(LENGTH_SECONDS + 300)

        deliver(timer.id)

        assertThat(shown()).isNotNull()
    }

    @Test
    fun sevenMinutesAfterTheEndNothingIsPosted() {
        val timer = startResting()
        leaveDenz()
        sleep(LENGTH_SECONDS + 420)

        deliver(timer.id)

        assertThat(shown()).isNull()
        assertThat(rest.state.value).isNull()
    }

    @Test
    fun anAlarmThatStartsTheProcessAgainTellsTheRest() {
        val timer = startResting()
        leaveDenz()
        workouts.endProcess()
        sleep(LENGTH_SECONDS + 1)

        deliver(timer.id)

        assertThat(shown()?.text()).isEqualTo("Next: Barbell Chest Press · Set 2 of 4")
    }

    @Test
    fun aLateAlarmThatStartsTheProcessAgainTellsNothing() {
        val timer = startResting()
        leaveDenz()
        workouts.endProcess()
        sleep(LENGTH_SECONDS + 420)

        deliver(timer.id)

        assertThat(shown()).isNull()
    }

    @Test
    fun anUnknownTimerTellsNothingAndLeavesTheRest() {
        val timer = startResting()
        leaveDenz()
        sleep(LENGTH_SECONDS)

        deliver("press-9:1")

        assertThat(shown()).isNull()
        assertThat(rest.state.value).isEqualTo(timer)
    }

    @Test
    fun withTheChannelTurnedOffInAndroidNothingIsPosted() {
        NotificationChannels(context).ensure()
        manager.getNotificationChannel("cooldown_finished").importance = NotificationManager.IMPORTANCE_NONE
        val timer = startResting()
        leaveDenz()
        sleep(LENGTH_SECONDS)

        deliver(timer.id)

        assertThat(shown()).isNull()
    }

    @Test
    fun withCooldownFinishedOffNothingIsPosted() {
        runBlocking { workouts.notificationPrefs.setSwitchedOn(NotificationCategory.COOLDOWN_FINISHED, false) }
        val timer = startResting()
        leaveDenz()
        sleep(LENGTH_SECONDS)

        deliver(timer.id)

        assertThat(shown()).isNull()
    }

    @Test
    fun aSyncedNameIsCutAndHasNoControlCharacters() {
        assertThat(notificationName("Bench\n\u0007press" + "x".repeat(80))).isEqualTo("Benchpress" + "x".repeat(50))
    }
}
