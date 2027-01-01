package dk.rohden.denz.notifications.pinned

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.Finish
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.sync.data.FirstFrame
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.restWorkout
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.UUID

private const val WORKOUT_ID = "0f8fad5b-d9cb-469f-a165-70867728950e"
private const val OLDER_WORKOUT_ID = "7c9e6679-7425-40de-944b-e07fc1f90ae7"
private val EMPTY = SetValues()

/** A set id as the app makes them, for the set a test calls [name]. */
private fun id(name: String) = UUID.nameUUIDFromBytes(name.toByteArray()).toString()

private fun entry(
    exerciseId: String,
    vararg cooldowns: Double?,
    position: Int = 0,
    values: SetValues = SetValues(reps = 8, weightKg = 60.0),
): WorkoutExercise {
    val entry = restEntry(exerciseId, *cooldowns, position = position)
    return entry.copy(sets = entry.sets.map { it.copy(id = id(it.id), values = values) })
}

/** The buttons of the pinned card over the real storage, logging, rest timer and notification posting. */
@RunWith(RobolectricTestRunner::class)
class PinnedActionTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val clock = MutableClock(NOW)
    private val data = MasterDataFixture(clock)
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val firstFrame = FirstFrame()
    private val store get() = workouts.store
    private val rest get() = workouts.rest

    @Before
    fun seed() {
        data.seed()
        data.addChestExercise("press", "Chest Press")
        data.addChestExercise("row", "Cable Row")
    }

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun publisher() =
        workouts.pinnedSession(firstFrame, dispatcher = Dispatchers.Main, posterDispatcher = Dispatchers.Main)

    private fun newWorkout(
        vararg entries: WorkoutExercise,
        workoutId: String = WORKOUT_ID,
    ): Workout {
        val owner = workouts.await { workouts.installId.get() }
        return restWorkout(owner, *entries, id = workoutId)
    }

    private fun startWorkout(vararg entries: WorkoutExercise) {
        val workout = newWorkout(*entries)
        workouts.await { store.start(workout).await() }
        harness.awaitTrue { entries.first().exerciseId in workouts.restInfo.info.value }
        refresh()
    }

    private fun refresh() = workouts.await { publisher().refresh() }

    private fun shown(): Notification =
        checkNotNull(shadowOf(manager).getNotification(NotificationCategory.PINNED_SESSION.notificationId))

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun Notification.labels() = actions.orEmpty().map { it.title.toString() }

    /** What the button [label] of the card as it is now sends. */
    private fun intentOf(label: String): Intent {
        val button = shown().actions.single { it.title.toString() == label }
        return Intent(shadowOf(button.actionIntent).savedIntent)
    }

    private fun deliver(intent: Intent) {
        val request = checkNotNull(PinnedActionRequest.from(intent))
        workouts.await { workouts.pinnedActions(publisher()).handle(request) }
    }

    private fun press(label: String) = deliver(intentOf(label))

    private fun stored(name: String) =
        checkNotNull(workouts.stored(WORKOUT_ID))
            .toWorkout()
            .exercises
            .flatMap { it.sets }
            .single { it.id == id(name) }

    private fun complete(name: String) {
        store.apply(CompleteSet(id(name), SetValues(reps = 8, weightKg = 60.0)))
        harness.runCurrent()
        data.awaitWrites()
        refresh()
    }

    private fun startAtSetTwoOfThree() {
        startWorkout(entry("press", 90.0, 90.0, 90.0))
        complete("press-1")
        rest.skip()
        harness.runCurrent()
        refresh()
    }

    @Test
    fun setDoneLogsThePrefilledSetStartsTheRestAndTheCardShowsIt() {
        startAtSetTwoOfThree()
        assertThat(shown().text()).isEqualTo("Barbell Chest Press · Set 2 of 3")

        press("Set done")

        assertThat(stored("press-2").status).isEqualTo(SetStatus.Known.COMPLETED)
        assertThat(stored("press-2").values).isEqualTo(SetValues(reps = 8, weightKg = 60.0))
        assertThat(stored("press-2").completedAt).isEqualTo(NOW)
        assertThat(rest.state.value?.setId).isEqualTo(id("press-2"))
        assertThat(rest.state.value?.lengthSeconds).isEqualTo(90)
        assertThat(shown().text()).isEqualTo("Rest · Next: Barbell Chest Press · Set 3 of 3")
        assertThat(shown().extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)).isTrue()
        assertThat(shadowOf(alarms).scheduledAlarms.single().triggerAtMs)
            .isEqualTo(NOW.plusSeconds(90).toEpochMilli())
        assertThat(workouts.await { workouts.restTimers.load(NOW) }).isEqualTo(rest.state.value)
    }

    @Test
    fun setDoneLogsTheValuesOfTheLastWorkout() {
        val older = newWorkout(restEntry("press", 90.0).copy(id = "older-entry"), workoutId = OLDER_WORKOUT_ID)
        workouts.await { store.start(older).await() }
        store.apply(CompleteSet("press-1", SetValues(reps = 6, weightKg = 72.5)))
        store.apply(Finish())
        harness.runCurrent()
        data.awaitWrites()
        startWorkout(entry("press", 90.0, values = EMPTY))

        press("Set done")

        assertThat(stored("press-1").values).isEqualTo(SetValues(reps = 6, weightKg = 72.5))
    }

    @Test
    fun skipRestEndsTheRestWithoutAnAlertAndTheCardShowsTheSet() {
        startWorkout(entry("press", 90.0, 90.0, 90.0))
        workouts.process.leaveFront()
        press("Set done")
        clock.advance(Duration.ofSeconds(40))
        refresh()

        press("Skip rest")

        assertThat(rest.state.value).isNull()
        assertThat(shadowOf(alarms).scheduledAlarms).isEmpty()
        assertThat(shown().text()).isEqualTo("Barbell Chest Press · Set 2 of 3")
        assertThat(shown().labels()).containsExactly("Set done", "Skip set")
        assertThat(
            shadowOf(manager).getNotification(NotificationCategory.COOLDOWN_FINISHED.notificationId),
        ).isNull()
    }

    @Test
    fun skipSetSkipsTheCurrentSetAndTheCardShowsTheNextOne() {
        startWorkout(entry("row", 90.0, 90.0, 90.0), entry("press", 90.0, position = 1))
        complete("row-1")
        complete("row-2")
        rest.skip()
        harness.runCurrent()
        refresh()
        assertThat(shown().text()).isEqualTo("Barbell Cable Row · Set 3 of 3")

        press("Skip set")

        assertThat(stored("row-3").status).isEqualTo(SetStatus.Known.SKIPPED)
        assertThat(rest.state.value).isNull()
        assertThat(shown().text()).isEqualTo("Barbell Chest Press · Set 1 of 1")
    }

    @Test
    fun withoutValuesThereIsNoSetDoneAndTheTapOpensTheWorkout() {
        startWorkout(entry("press", 90.0, values = EMPTY))

        assertThat(shown().labels()).containsExactly("Skip set")
        assertThat(
            shadowOf(shown().contentIntent).savedIntent.getStringExtra("dk.rohden.denz.extra.ROUTE"),
        ).isEqualTo("workout/$WORKOUT_ID")

        deliver(Intent().also { PinnedActionRequest(PinnedAction.SET_DONE, WORKOUT_ID, id("press-1")).writeTo(it) })

        assertThat(stored("press-1").status).isEqualTo(SetStatus.Known.PENDING)
    }

    @Test
    fun aSetDoneOfAnEarlierCardLogsNothingAndTheCardShowsTheCurrentState() {
        startAtSetTwoOfThree()
        val earlier = intentOf("Set done")
        store.apply(CompleteSet(id("press-2"), SetValues(reps = 5, weightKg = 50.0)))
        harness.runCurrent()
        data.awaitWrites()

        deliver(earlier)

        assertThat(stored("press-2").values).isEqualTo(SetValues(reps = 5, weightKg = 50.0))
        assertThat(stored("press-3").status).isEqualTo(SetStatus.Known.PENDING)
        assertThat(shown().text()).isEqualTo("Rest · Next: Barbell Chest Press · Set 3 of 3")
    }

    @Test
    fun buttonsOfAnotherWorkoutSetOrRestChangeNothing() {
        startWorkout(entry("press", 90.0, 90.0, 90.0))
        press("Set done")
        val running = rest.state.value
        val stale =
            listOf(
                PinnedActionRequest(PinnedAction.SKIP_SET, OLDER_WORKOUT_ID, id("press-2")),
                PinnedActionRequest(PinnedAction.SKIP_SET, WORKOUT_ID, id("press-1")),
                PinnedActionRequest(PinnedAction.SET_DONE, OLDER_WORKOUT_ID, id("press-2")),
                PinnedActionRequest(PinnedAction.SKIP_REST, WORKOUT_ID, timerId = "${id("press-1")}:1"),
            )

        stale.forEach { request -> deliver(Intent().also(request::writeTo)) }

        assertThat(stored("press-2").status).isEqualTo(SetStatus.Known.PENDING)
        assertThat(rest.state.value).isEqualTo(running)
    }

    private fun startInANewProcess(vararg entries: WorkoutExercise) {
        startWorkout(*entries)
        workouts.process.leaveFront()
        workouts.endProcess()
    }

    @Test
    fun setDoneInANewProcessLogsTheSetAndUpdatesTheCard() {
        startInANewProcess(entry("press", 90.0, 90.0, 90.0))

        press("Set done")

        assertThat(stored("press-1").status).isEqualTo(SetStatus.Known.COMPLETED)
        assertThat(rest.state.value?.setId).isEqualTo(id("press-1"))
        assertThat(shown().text()).isEqualTo("Rest · Next: Barbell Chest Press · Set 2 of 3")
    }

    @Test
    fun aSetDoneInANewProcessGetsTheRestTheNextExerciseCallsFor() {
        startInANewProcess(entry("press", 120.0), entry("row", 90.0, position = 1))

        press("Set done")

        // A rest between exercises is only given once the muscles of both are read.
        assertThat(rest.state.value?.lengthSeconds).isEqualTo(120)
    }

    @Test
    fun skipRestInANewProcessEndsTheStoredRest() {
        startWorkout(entry("press", 90.0, 90.0))
        workouts.process.leaveFront()
        press("Set done")
        workouts.endProcess()

        press("Skip rest")

        assertThat(shadowOf(alarms).scheduledAlarms).isEmpty()
        assertThat(shown().text()).isEqualTo("Barbell Chest Press · Set 2 of 2")
    }

    private fun assertButtonsAskForUnlock() {
        startWorkout(entry("press", 90.0, 90.0, 90.0))
        assertThat(shown().labels()).containsExactly("Set done", "Skip set")
        assertThat(shown().actions.all { it.isAuthenticationRequired }).isTrue()
        assertThat(shown().actions.all { shadowOf(it.actionIntent).isImmutable }).isTrue()
        assertThat(
            shown()
                .publicVersion.actions
                .orEmpty()
                .toList(),
        ).isEmpty()

        press("Set done")

        assertThat(shown().labels()).containsExactly("Set done", "Skip rest")
        assertThat(shown().actions.all { it.isAuthenticationRequired }).isTrue()
    }

    @Test
    fun theButtonsAskForTheDeviceToBeUnlocked() = assertButtonsAskForUnlock()

    @Test
    @Config(sdk = [34])
    fun onAndroidFourteenTheCardHasTheSameButtons() = assertButtonsAskForUnlock()

    @Test
    fun aButtonThatIsUsedLeavesAnUndoForTheWorkoutScreenOnlyAfterSetDone() {
        startWorkout(entry("press", 90.0, 90.0, 90.0))

        press("Skip set")
        assertThat(workouts.interactions.pendingUndo.value).isNull()

        press("Set done")
        assertThat(workouts.interactions.pendingUndo.value).isNotNull()
    }

    @Test
    fun extrasTheCardCannotHaveSentAreRefused() {
        val set = id("press-1")
        val valid = PinnedActionRequest(PinnedAction.SET_DONE, WORKOUT_ID, set)

        fun intent(change: Intent.() -> Unit) = Intent().also(valid::writeTo).apply(change)

        assertThat(PinnedActionRequest.from(intent {})).isEqualTo(valid)
        val refused =
            listOf(
                Intent(),
                intent { putExtra(PinnedActionRequest.EXTRA_ACTION, "finish") },
                intent { removeExtra(PinnedActionRequest.EXTRA_ACTION) },
                intent { putExtra(PinnedActionRequest.EXTRA_WORKOUT_ID, "resting") },
                intent { putExtra(PinnedActionRequest.EXTRA_WORKOUT_ID, "x".repeat(10_000)) },
                intent { removeExtra(PinnedActionRequest.EXTRA_SET_ID) },
                intent { putExtra(PinnedActionRequest.EXTRA_SET_ID, "$set$set") },
                intent { putExtra(PinnedActionRequest.EXTRA_SET_ID, 7) },
                intent { putExtra(PinnedActionRequest.EXTRA_ACTION, PinnedAction.SKIP_REST.code) },
                intent {
                    putExtra(PinnedActionRequest.EXTRA_ACTION, PinnedAction.SKIP_REST.code)
                    putExtra(PinnedActionRequest.EXTRA_TIMER_ID, "$set:soon")
                },
            )

        assertThat(refused.mapNotNull(PinnedActionRequest::from)).isEmpty()
    }
}
