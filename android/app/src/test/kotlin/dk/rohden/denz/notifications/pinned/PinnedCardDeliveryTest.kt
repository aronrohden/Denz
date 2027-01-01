package dk.rohden.denz.notifications.pinned

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dk.rohden.denz.MainActivity
import dk.rohden.denz.R
import dk.rohden.denz.data.timer.RestTimerController
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.InstallId
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.restWorkout
import dk.rohden.denz.testing.string
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.UUID
import javax.inject.Inject

private const val WAIT_MILLIS = 10_000L

/** The card of the app's own graph: its tap and its swipe, through the intents Android would send. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
class PinnedCardDeliveryTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val rule = createEmptyComposeRule()

    // The device state file is one for the whole test run, so each test has its own workout.
    private val workoutId = UUID.randomUUID().toString()
    private val setIds = List(2) { UUID.randomUUID().toString() }
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Inject
    lateinit var store: ActiveWorkoutStore

    @Inject
    lateinit var installId: InstallId

    @Inject
    lateinit var rest: RestTimerController

    @Inject
    lateinit var publisher: PinnedSessionPublisher

    @Inject
    lateinit var dismissal: PinnedDismissal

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
        shadowOf(manager).getNotification(NotificationCategory.PINNED_SESSION.notificationId)

    private fun dismissedId(): String? {
        val read = scope.async { dismissal.workoutId.first() }
        await { read.isCompleted }
        return read.getCompleted()
    }

    private fun card(): Notification {
        val owner = scope.async { installId.get() }
        await { owner.isCompleted }
        val press = restEntry("press", 90.0, 90.0)
        val sets = press.sets.zip(setIds) { set, id -> set.copy(id = id) }
        val workout = restWorkout(owner.getCompleted(), press.copy(sets = sets), id = workoutId)
        rest.start()
        val started = scope.async { store.start(workout).await() }
        await { started.isCompleted && store.active.value != null }
        // As a process that already shows the card, which does not wait for a frame.
        val refreshed = scope.async { publisher.refresh() }
        await { refreshed.isCompleted }
        await { shown() != null }
        publisher.start()
        return checkNotNull(shown())
    }

    @Test
    fun aTapStartsDenzOnTheWorkoutScreenAtTheCurrentSet() {
        val tapped: Intent = shadowOf(card().contentIntent).savedIntent

        ActivityScenario.launch<MainActivity>(tapped).use {
            rule.waitUntil(WAIT_MILLIS) {
                rule.onAllNodesWithText(string(R.string.workout_set_done)).fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    @Test
    fun theDeleteIntentOfASwipeRemembersTheWorkoutAndTheCardStaysAway() {
        val delete = card().deleteIntent
        manager.cancel(NotificationCategory.PINNED_SESSION.notificationId)

        delete.send()

        await { dismissedId() == workoutId }
        val refreshed = scope.async { publisher.refresh() }
        await { refreshed.isCompleted }
        assertThat(shown()).isNull()
    }

    private fun statusOfTheFirstSet() =
        store.workout.value
            ?.set(setIds.first())
            ?.status

    @Test
    fun theSetDoneButtonLogsTheSet() {
        val button = card().actions.single { it.title.toString() == string(R.string.notification_pinned_set_done) }

        button.actionIntent.send()

        await { statusOfTheFirstSet() == SetStatus.Known.COMPLETED }
        await { rest.state.value?.setId == setIds.first() }
    }

    @Test
    fun aButtonBroadcastWithForeignExtrasChangesNothing() {
        card()

        listOf("resting", "x".repeat(10_000)).forEach { id ->
            context.sendBroadcast(
                Intent(context, PinnedActionReceiver::class.java)
                    .putExtra(PinnedActionRequest.EXTRA_ACTION, PinnedAction.SKIP_SET.code)
                    .putExtra(PinnedActionRequest.EXTRA_WORKOUT_ID, workoutId)
                    .putExtra(PinnedActionRequest.EXTRA_SET_ID, id),
            )
        }
        shadowOf(Looper.getMainLooper()).idle()

        assertThat(statusOfTheFirstSet()).isEqualTo(SetStatus.Known.PENDING)
    }

    @Test
    fun aSwipeThatNamesNoWorkoutIdChangesNothing() {
        card()
        val before = dismissedId()

        listOf(null, "", "resting", "x".repeat(10_000)).forEach { id ->
            context.sendBroadcast(
                Intent(context, PinnedDismissReceiver::class.java)
                    .putExtra(PinnedDismissReceiver.EXTRA_WORKOUT_ID, id),
            )
        }
        shadowOf(Looper.getMainLooper()).idle()

        assertThat(dismissedId()).isEqualTo(before)
    }
}
