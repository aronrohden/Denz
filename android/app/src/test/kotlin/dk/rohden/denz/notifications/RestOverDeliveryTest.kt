package dk.rohden.denz.notifications

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import assertk.assertThat
import assertk.assertions.isEqualTo
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dk.rohden.denz.MainActivity
import dk.rohden.denz.R
import dk.rohden.denz.data.timer.RestEndAlarm
import dk.rohden.denz.data.timer.RestTimerController
import dk.rohden.denz.data.timer.RestTimerStore
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.InstallId
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.restWorkout
import dk.rohden.denz.testing.string
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import javax.inject.Inject

private const val WORKOUT_ID = "0f8fad5b-d9cb-469f-a165-70867728950e"
private const val WAIT_MILLIS = 10_000L

/** From the system alarm through the receiver to the notification, and from its tap to the workout screen. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
class RestOverDeliveryTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val rule = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Inject
    lateinit var store: ActiveWorkoutStore

    @Inject
    lateinit var installId: InstallId

    @Inject
    lateinit var rest: RestTimerController

    @Inject
    lateinit var timers: RestTimerStore

    @Inject
    lateinit var alarm: RestEndAlarm

    @Inject
    lateinit var clock: Clock

    @Inject
    @ApplicationScope
    lateinit var scope: CoroutineScope

    @Before
    fun inject() = hiltRule.inject()

    @After
    fun stop() = checkNotNull(scope.coroutineContext[Job]).cancel()

    private fun await(condition: () -> Boolean) {
        val until = System.currentTimeMillis() + WAIT_MILLIS
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Nothing happened" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun shown(): Notification? =
        shadowOf(manager).getNotification(NotificationCategory.COOLDOWN_FINISHED.notificationId)

    /**
     * The notification of a rest that ended while Denz's process was gone: what was stored is read by the process the
     * alarm starts. The clock of the test graph stands still, at the end of that rest.
     */
    private fun restOver(): Notification {
        val owner = scope.async { installId.get() }
        await { owner.isCompleted }
        val workout = restWorkout(owner.getCompleted(), restEntry("press", 90.0, 90.0), id = WORKOUT_ID)
        val started = scope.async { store.start(workout).await() }
        await { started.isCompleted && store.active.value != null }
        val end = clock.instant()
        val timer = RestTimer("press-1:1", WORKOUT_ID, "press-1", end.minusSeconds(90), end, 90)
        val saved = scope.async { timers.save(timer) }
        await { saved.isCompleted }
        alarm.set(timer.endsAt, timer.id)
        val scheduled = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.single()
        rest.start()

        checkNotNull(scheduled.operation).send()

        await { shown() != null }
        return checkNotNull(shown())
    }

    private fun tapped(notification: Notification): Intent = shadowOf(notification.contentIntent).savedIntent

    private fun awaitWorkoutScreen() =
        rule.waitUntil(WAIT_MILLIS) {
            rule.onAllNodesWithText(string(R.string.workout_set_done)).fetchSemanticsNodes().isNotEmpty()
        }

    @Test
    fun theAlarmPostsRestOverAndItsTapStartsDenzOnTheWorkoutScreen() {
        val notification = restOver()
        assertThat(notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString()).isEqualTo("Rest over")

        ActivityScenario.launch<MainActivity>(tapped(notification)).use { awaitWorkoutScreen() }
    }

    @Test
    fun theTapWithDenzAlreadyStartedShowsTheWorkoutScreenInTheSameActivity() {
        val notification = restOver()
        val launcher = Intent(context, MainActivity::class.java)

        ActivityScenario.launch<MainActivity>(launcher).use { scenario ->
            rule.waitForIdle()
            scenario.onActivity {
                InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, tapped(notification))
            }

            awaitWorkoutScreen()
        }
    }
}
