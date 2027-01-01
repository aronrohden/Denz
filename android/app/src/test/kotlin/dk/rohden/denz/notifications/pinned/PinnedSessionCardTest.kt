package dk.rohden.denz.notifications.pinned

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.timer.RestEndHandler
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.AutoFinish
import dk.rohden.denz.domain.workout.AutoFinishReason
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.ContinueHere
import dk.rohden.denz.domain.workout.Discard
import dk.rohden.denz.domain.workout.Finish
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.SkipSet
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.notifications.CooldownFinishedRenderer
import dk.rohden.denz.notifications.DenzPendingIntents
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.sync.data.FirstFrame
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.restWorkout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowNotificationManager
import java.time.Duration

private const val WORKOUT_ID = "0f8fad5b-d9cb-469f-a165-70867728950e"
private const val RESTING_BEFORE_SET_TWO = "Rest \u00b7 Next: Barbell Chest Press \u00b7 Set 2 of 3"

/** Keeps what each post showed. */
@Implements(NotificationManager::class)
class RecordingNotificationManager : ShadowNotificationManager() {
    @Implementation
    override fun notify(
        tag: String?,
        id: Int,
        notification: Notification,
    ) {
        posted += notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        super.notify(tag, id, notification)
    }

    companion object {
        val posted = mutableListOf<String?>()
    }
}

/** The pinned card over the real storage, logging, rest timer and notification posting. */
@RunWith(RobolectricTestRunner::class)
class PinnedSessionCardTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val clock = MutableClock(NOW)
    private val data = MasterDataFixture(clock)
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val firstFrame = FirstFrame()
    private var passed = 0L

    @Before
    fun seed() {
        data.seed()
        data.addChestExercise("press", "Chest Press")
        (2..6).forEach { data.addChestExercise("e$it", "Other $it") }
    }

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private val rest get() = workouts.rest
    private val store get() = workouts.store

    private fun card() =
        workouts.pinnedSession(firstFrame, dispatcher = Dispatchers.Main, posterDispatcher = Dispatchers.Main)

    private fun sixExercises(): Array<WorkoutExercise> =
        arrayOf(restEntry("press", 90.0, 90.0, 90.0)) +
            (2..6).map { restEntry("e$it", 90.0, 90.0, 90.0, position = it) }

    private fun newWorkout(vararg entries: WorkoutExercise): Workout {
        val owner = workouts.await { workouts.installId.get() }
        return restWorkout(owner, *entries, id = WORKOUT_ID)
    }

    /** As after the app has started, with a workout the user then starts. */
    private fun startWorkout(vararg entries: WorkoutExercise = sixExercises()): PinnedSessionPublisher {
        val publisher = card()
        publisher.start()
        firstFrame.report()
        val workout = newWorkout(*entries)
        workouts.await { store.start(workout).await() }
        harness.awaitTrue { "press" in workouts.restInfo.info.value }
        awaitCard { true }
        return publisher
    }

    private fun complete(setId: String) {
        store.apply(CompleteSet(setId, SetValues(reps = 8, weightKg = 60.0)))
        harness.runCurrent()
    }

    /** Moves the device clock and the waiting on it together. */
    private fun pass(millis: Long) {
        clock.advance(Duration.ofMillis(millis))
        passed += millis
        harness.advanceBy(millis)
    }

    private fun shown(): Notification? =
        shadowOf(manager).getNotification(NotificationCategory.PINNED_SESSION.notificationId)

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun Notification.subText() = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()

    private fun Notification.counts() = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)

    private fun Notification.countsDown() = extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)

    /** Past the throttle, so that the latest state is shown. */
    private fun settle() = pass(1_000)

    private fun awaitCard(condition: (Notification) -> Boolean) {
        harness.awaitTrue {
            // Lets the settling before an update pass, without moving the device clock.
            harness.advanceBy(1)
            shown()?.let(condition) == true
        }
    }

    private fun awaitGone() {
        harness.awaitTrue {
            harness.advanceBy(1)
            shown() == null
        }
    }

    private fun swipeAway() {
        val notification = checkNotNull(shown())
        val id =
            shadowOf(notification.deleteIntent).savedIntent.getStringExtra(PinnedDismissReceiver.EXTRA_WORKOUT_ID)
        manager.cancel(NotificationCategory.PINNED_SESSION.notificationId)
        workouts.await { workouts.dismissal.dismiss(checkNotNull(id)) }
        harness.runCurrent()
    }

    @Test
    fun duringASetItShowsTheWorkoutTheSetTheProgressAndTheElapsedTime() {
        startWorkout()

        val notification = checkNotNull(shown())

        assertThat(notification.title()).isEqualTo("Push")
        assertThat(notification.text()).isEqualTo("Barbell Chest Press · Set 1 of 3")
        assertThat(notification.subText()).isEqualTo("0 of 6 exercises done")
        assertThat(notification.counts()).isTrue()
        assertThat(notification.countsDown()).isFalse()
        assertThat(notification.`when`).isEqualTo(NOW.toEpochMilli())
        assertThat(notification.flags and Notification.FLAG_ONGOING_EVENT != 0).isTrue()
        assertThat(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0).isTrue()
        val channel = manager.getNotificationChannel(notification.channelId)
        assertThat(channel.id).isEqualTo("pinned_session")
        assertThat(channel.importance).isEqualTo(NotificationManager.IMPORTANCE_LOW)
        assertThat(channel.sound).isNull()
    }

    @Test
    fun theFirstChangeAfterAQuietSecondShowsAtOnce() {
        startWorkout()
        settle()

        complete("press-1")
        pass(100)

        assertThat(shown()?.text()).isEqualTo("Rest · Next: Barbell Chest Press · Set 2 of 3")
    }

    @Test
    fun duringARestItShowsTheNextSetAndCountsDown() {
        startWorkout()

        complete("press-1")
        settle()

        val notification = checkNotNull(shown())
        assertThat(notification.text()).isEqualTo("Rest · Next: Barbell Chest Press · Set 2 of 3")
        assertThat(notification.countsDown()).isTrue()
        assertThat(notification.`when`).isEqualTo(NOW.plusSeconds(90).toEpochMilli())
    }

    @Test
    fun whenTheRestEndsOrIsSkippedItShowsTheSetAndTheElapsedTimeAgain() {
        startWorkout()
        complete("press-1")
        settle()
        awaitCard { it.countsDown() }

        pass(90_000)
        settle()

        assertThat(shown()?.text()).isEqualTo("Barbell Chest Press · Set 2 of 3")
        assertThat(shown()?.countsDown()).isEqualTo(false)
        assertThat(shown()?.`when`).isEqualTo(NOW.toEpochMilli())

        complete("press-2")
        settle()
        assertThat(shown()?.countsDown()).isEqualTo(true)
        rest.skip()
        settle()
        assertThat(shown()?.text()).isEqualTo("Barbell Chest Press · Set 3 of 3")
        assertThat(shown()?.countsDown()).isEqualTo(false)
    }

    @Test
    fun aRestThatEndsWhileDenzIsAwayIsNotCountedDownPastItsEnd() {
        startWorkout()
        workouts.process.leaveFront()
        complete("press-1")
        settle()
        awaitCard { it.countsDown() }

        pass(90_000)
        settle()

        // The alarm has not fired yet, so the timer is still there.
        assertThat(rest.state.value).isNotNull()
        assertThat(shown()?.countsDown()).isEqualTo(false)
    }

    @Test
    fun theAlarmOfARestBringsTheCardUpToDateInANewProcess() {
        startWorkout()
        workouts.process.leaveFront()
        complete("press-1")
        settle()
        awaitCard { it.countsDown() }
        val timer: RestTimer = checkNotNull(rest.state.value)
        workouts.endProcess()
        clock.advance(Duration.ofSeconds(91))
        val notice =
            CooldownFinishedRenderer(
                context,
                workouts.poster(Dispatchers.Main),
                DenzPendingIntents(context),
                store,
                data.exerciseRepository,
                workouts.process.lifecycle,
                CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            )

        // Not started: a broadcast only asks it to refresh.
        workouts.await { RestEndHandler(rest, notice, card(), clock).handle(timer.id) }

        assertThat(shown()?.text()).isEqualTo("Barbell Chest Press · Set 2 of 3")
        assertThat(shown()?.countsDown()).isEqualTo(false)
    }

    private fun assertRemovedBy(end: () -> Unit) {
        startWorkout()

        end()
        settle()

        awaitGone()
    }

    @Test
    fun finishingRemovesIt() = assertRemovedBy { store.apply(Finish()) }

    @Test
    fun anAutoFinishRemovesIt() =
        assertRemovedBy {
            store.apply(AutoFinish(at = clock.instant(), reason = AutoFinishReason.Known.INACTIVITY))
        }

    @Test
    fun discardingRemovesIt() = assertRemovedBy { store.apply(Discard()) }

    @Test
    fun aContinueHereOnAnotherDeviceThatArrivesRemovesIt() =
        assertRemovedBy {
            val edit = ContinueHere("tablet")
            // As sync does: the stored rows change without the store being told.
            workouts.await {
                workouts.writer
                    .write(
                        WORKOUT_ID,
                        edit,
                        clock.instant(),
                        workouts.writer.nextSequence(),
                    ).await()
            }
        }

    @Test
    fun turningPinnedSessionOffRemovesItAndOnShowsItAgain() {
        startWorkout()

        workouts.await { workouts.notificationPrefs.setSwitchedOn(NotificationCategory.PINNED_SESSION, false) }
        settle()
        awaitGone()

        workouts.await { workouts.notificationPrefs.setSwitchedOn(NotificationCategory.PINNED_SESSION, true) }
        settle()
        awaitCard { true }
    }

    @Test
    fun withoutPermissionThereIsNoCard() {
        shadowOf(manager).setNotificationsEnabled(false)
        card().start()
        firstFrame.report()
        val workout = newWorkout(*sixExercises())
        workouts.await { store.start(workout).await() }

        settle()
        settle()

        assertThat(shown()).isNull()
    }

    @Test
    fun fiveSetsInThreeSecondsUpdateItAtMostFourTimesAndItEndsUpToDate() {
        startWorkout(restEntry("press", 90.0, 90.0, 90.0, 90.0, 90.0, 90.0))
        settle()
        var last = checkNotNull(shown())
        var updates = 0

        fun step() {
            pass(100)
            val now = checkNotNull(shown())
            if (now !== last) updates++
            last = now
        }

        repeat(5) { set ->
            complete("press-${set + 1}")
            val since = checkNotNull(shown())
            if (since !== last) updates++
            last = since
            repeat(6) { step() }
        }
        repeat(30) { step() }

        assertThat(updates <= 4).isTrue()
        assertThat(updates >= 3).isTrue()
        assertThat(last.text()).isEqualTo("Rest · Next: Barbell Chest Press · Set 6 of 6")
    }

    @Test
    fun aSwipedAwayCardStaysAwayWhenARestLaterEndsInTheBackground() {
        startWorkout()
        complete("press-1")
        settle()
        awaitCard { it.countsDown() }
        swipeAway()
        workouts.process.leaveFront()

        pass(90_000)
        settle()
        rest.skip()
        settle()

        assertThat(shown()).isNull()
        assertThat(runBlocking { workouts.dismissal.workoutId.first() }).isEqualTo(WORKOUT_ID)
    }

    @Test
    fun aSwipedAwayCardStaysAwayInANewProcess() {
        startWorkout()
        swipeAway()
        workouts.endProcess()

        workouts.await { card().refresh() }

        assertThat(shown()).isNull()
    }

    @Test
    fun aSwipedAwayCardComesBackWithTheNextInteraction() {
        startWorkout()
        swipeAway()

        complete("press-1")
        workouts.interactions.signal()
        settle()

        awaitCard { true }
        assertThat(shown()?.text()).isEqualTo("Rest · Next: Barbell Chest Press · Set 2 of 3")
    }

    @Test
    fun aLockedScreenShowsOnlyWorkoutInProgressAndTheClock() {
        startWorkout()
        complete("press-1")
        settle()

        val notification = checkNotNull(shown())

        assertThat(notification.visibility).isEqualTo(Notification.VISIBILITY_PRIVATE)
        val public = notification.publicVersion
        assertThat(public.title()).isEqualTo("Workout in progress")
        assertThat(public.text()).isNull()
        assertThat(public.subText()).isNull()
        assertThat(public.counts()).isTrue()
        assertThat(public.countsDown()).isTrue()
        assertThat(public.`when`).isEqualTo(notification.`when`)
    }

    @Test
    fun aTapAsksForTheWorkoutScreen() {
        startWorkout()

        val tap = shadowOf(checkNotNull(shown()).contentIntent)

        assertThat(tap.isImmutable).isTrue()
        assertThat(tap.savedIntent.getStringExtra(DenzPendingIntents.EXTRA_ROUTE)).isEqualTo("workout/$WORKOUT_ID")
        val swipe = shadowOf(checkNotNull(shown()).deleteIntent)
        assertThat(swipe.isImmutable).isTrue()
        assertThat(swipe.savedIntent.component?.className).isEqualTo(PinnedDismissReceiver::class.java.name)
    }

    private fun eighteenSets(): Array<WorkoutExercise> =
        arrayOf(restEntry("press", 90.0, 90.0, 90.0)) +
            (2..6).map { restEntry("e$it", 90.0, 90.0, 90.0, position = it) }

    @Test
    @Config(sdk = [34])
    fun onAndroidFourteenItIsAnOngoingNotificationWithABarOfSets() {
        startWorkout(*eighteenSets())
        (1..3).forEach { complete("press-$it") }
        (1..3).forEach { complete("e2-$it") }
        store.apply(SkipSet(setOf("e3-1")))
        settle()

        val notification = checkNotNull(shown())

        assertThat(notification.title()).isEqualTo("Push")
        assertThat(notification.text()?.endsWith("Set 2 of 3")).isEqualTo(true)
        assertThat(notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX)).isEqualTo(18)
        assertThat(notification.extras.getInt(Notification.EXTRA_PROGRESS)).isEqualTo(7)
        assertThat(notification.counts()).isTrue()
        assertThat(notification.flags and Notification.FLAG_ONGOING_EVENT != 0).isTrue()
        assertThat(notification.extras.getString(Notification.EXTRA_TEMPLATE)).isNull()
        assertThat(NotificationCompat.isRequestPromotedOngoing(notification)).isFalse()
    }

    /** Two exercises done, one skipped, the fourth current. */
    private fun startAtTheFourthExercise() {
        startWorkout()
        (1..3).forEach { complete("press-$it") }
        (1..3).forEach { complete("e2-$it") }
        store.apply(SkipSet((1..3).map { "e3-$it" }.toSet()))
        harness.runCurrent()
        rest.skip()
        settle()
    }

    @Test
    fun onAndroidSixteenItAsksForPromotionWithASegmentForEachExercise() {
        startAtTheFourthExercise()

        val notification = checkNotNull(shown())

        assertThat(NotificationCompat.isRequestPromotedOngoing(notification)).isTrue()
        assertThat(notification.extras.getString(Notification.EXTRA_TEMPLATE))
            .isEqualTo(Notification.ProgressStyle::class.java.name)
        val style =
            Notification.Builder.recoverBuilder(context, notification).style as Notification.ProgressStyle
        assertThat(style.isStyledByProgress).isFalse()
        assertThat(style.progressSegments.map { it.length }).containsExactly(300, 300, 300, 300, 300, 300)
        assertThat(style.progressSegments.map { it.color }).containsExactly(
            context.getColor(R.color.denz_pinned_completed),
            context.getColor(R.color.denz_pinned_completed),
            context.getColor(R.color.denz_pinned_skipped),
            context.getColor(R.color.denz_pinned_current),
            context.getColor(R.color.denz_pinned_pending),
            context.getColor(R.color.denz_pinned_pending),
        )
        assertThat(style.progressPoints.map { it.position }).containsExactly(900)
        assertThat(style.progress).isEqualTo(900)
        assertThat(style.progressTrackerIcon).isNotNull()
        // No short text, which would take the chronometer's place in the status bar chip.
        assertThat(notification.shortCriticalText).isNull()
        assertThat(notification.counts()).isTrue()
        assertThat(notification.flags and Notification.FLAG_ONGOING_EVENT != 0).isTrue()
    }

    @Test
    fun theProgressIsAlsoStatedInText() {
        startAtTheFourthExercise()

        assertThat(shown()?.subText()).isEqualTo("2 of 6 exercises done, 1 skipped")
    }

    @Test
    fun theFirstExercisesMarkerLiesInsideTheBar() {
        startWorkout()

        val style =
            Notification.Builder.recoverBuilder(context, checkNotNull(shown())).style as Notification.ProgressStyle

        assertThat(style.progressPoints.map { it.position }).containsExactly(1)
    }

    @Test
    @Config(qualifiers = "da-rDK")
    fun theTextReadsTheSameWithDanishRegionalSettings() {
        startAtTheFourthExercise()

        assertThat(shown()?.subText()).isEqualTo("2 of 6 exercises done, 1 skipped")
        assertThat(shown()?.text()?.endsWith("Set 1 of 3")).isEqualTo(true)
    }

    private fun startRecording(): PinnedSessionPublisher {
        val publisher = startWorkout()
        settle()
        RecordingNotificationManager.posted.clear()
        return publisher
    }

    @Test
    @Config(shadows = [RecordingNotificationManager::class])
    fun setDoneOnTheCardPostsEachStateOnce() {
        val actions = workouts.pinnedActions(startRecording())
        val setDone = PinnedActionRequest(PinnedAction.SET_DONE, WORKOUT_ID, setId = "press-1")

        workouts.await { actions.handle(setDone) }
        settle()
        settle()

        assertThat(RecordingNotificationManager.posted).containsExactly(RESTING_BEFORE_SET_TWO)
    }

    @Test
    @Config(shadows = [RecordingNotificationManager::class])
    fun anUpdateThatChangesNothingDoesNotPostTheCardAgain() {
        val publisher = startRecording()

        workouts.await { publisher.refresh() }
        settle()

        assertThat(RecordingNotificationManager.posted).isEmpty()
    }

    @Test
    @Config(shadows = [RecordingNotificationManager::class])
    fun aRefreshPostsAtOnceAndTheNextChangeWaitsOutTheSecondAfterIt() {
        val publisher = startRecording()
        complete("press-1")

        workouts.await { publisher.refresh() }
        assertThat(RecordingNotificationManager.posted).containsExactly(RESTING_BEFORE_SET_TWO)
        rest.skip()
        pass(900)
        assertThat(RecordingNotificationManager.posted).containsExactly(RESTING_BEFORE_SET_TWO)
        pass(200)

        awaitCard { !it.countsDown() }
        assertThat(RecordingNotificationManager.posted)
            .containsExactly(RESTING_BEFORE_SET_TWO, "Barbell Chest Press \u00b7 Set 2 of 3")
    }

    @Test
    fun everySetResolvedShowsTheProgressAlone() {
        startWorkout(restEntry("press", 90.0))

        complete("press-1")
        settle()

        assertThat(shown()?.text()).isNull()
        assertThat(shown()?.subText()).isEqualTo("1 of 1 exercise done")
        assertThat(
            store.workout.value
                ?.set("press-1")
                ?.status,
        ).isEqualTo(SetStatus.Known.COMPLETED)
    }
}
