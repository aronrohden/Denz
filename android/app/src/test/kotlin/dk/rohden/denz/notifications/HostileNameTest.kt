package dk.rohden.denz.notifications

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.notifications.reminders.MissedSession
import dk.rohden.denz.notifications.reminders.ReminderFacts
import dk.rohden.denz.notifications.reminders.ReminderMoment
import dk.rohden.denz.notifications.reminders.ReminderPost
import dk.rohden.denz.notifications.reminders.ReminderSession
import dk.rohden.denz.notifications.reminders.RemindersRenderer
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.PROGRAM_ID
import dk.rohden.denz.testing.PUSH_ID
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.occurrence
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.restWorkout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.time.ZoneOffset

// Line breaks, direction override, zero-width characters, a control character and, at the cut, a two-part character.
private val HOSTILE =
    "Bad\u202E\u200B\u2028\u2029\n\u0007 name " + "x".repeat(50) + "\uD83D\uDCAA" + "tail"

// A workout is stored with a shortened name, so its hostile one is short.
private const val HOSTILE_TITLE = "Bad\u202E\u200B\u2028\u2029\n\u0007 name"
private val SHOWN = "Bad name " + "x".repeat(50)
private val SHOWN_EXERCISE = "Barbell Bad name " + "x".repeat(43)

/** Each notification that holds a name, with a name that tries to change how it reads. */
@RunWith(RobolectricTestRunner::class)
class HostileNameTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val data = MasterDataFixture(MutableClock(NOW))
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val today = LocalDate.of(2026, 12, 20)
    private val moment =
        ReminderMoment(
            NOW,
            ReminderFacts(
                today,
                ZoneOffset.UTC,
                NotificationSettings(),
                emptySet(),
                emptyList(),
                startedToday = false,
                workoutActive = false,
                emptyList(),
            ),
        )
    private val session = ReminderSession(occurrence(PUSH_ID), HOSTILE, 1, null)

    @Before
    fun seed() {
        data.seed()
        data.addChestExercise("press", "Chest Press")
        // As sync can store it: the editor would refuse such a name.
        data.update(checkNotNull(data.exerciseRow("press")).copy(movement = HOSTILE))
        workouts.await {
            workouts.notificationPrefs.setSwitchedOn(NotificationCategory.MISSED_SESSIONS, true)
            workouts.notificationPrefs.setSwitchedOn(NotificationCategory.PIN_BEFORE_START, true)
        }
    }

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun reminders() =
        RemindersRenderer(context, workouts.poster(), DenzPendingIntents(context), data.programRepository)

    private fun shown(category: NotificationCategory) =
        checkNotNull(shadowOf(manager).getNotification(category.notificationId))

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun startWorkout(): String {
        val owner = workouts.await { workouts.installId.get() }
        val workout = restWorkout(owner, restEntry("press", 90.0, 90.0)).copy(name = HOSTILE_TITLE)
        workouts.await { workouts.store.start(workout).await() }
        harness.awaitTrue { "press" in workouts.restInfo.info.value }
        return workout.id
    }

    @Test
    fun aNameLosesWhatHidesBreaksOrTurnsTextAndIsCutBetweenCharacters() {
        assertThat(notificationName(HOSTILE)).isEqualTo(SHOWN)
        assertThat(notificationName("x".repeat(58) + "\uD83D\uDCAA" + "y"))
            .isEqualTo("x".repeat(58) + "\uD83D\uDCAA")
        assertThat(notificationName("Tag\uDB40\uDC41s")).isEqualTo("Tags")
    }

    @Test
    fun thePinnedCard() {
        startWorkout()

        workouts.await { workouts.pinnedSession().refresh() }

        val card = shown(NotificationCategory.PINNED_SESSION)
        assertThat(card.title()).isEqualTo("Bad name")
        assertThat(card.text()).isEqualTo("$SHOWN_EXERCISE \u00b7 Set 1 of 2")
    }

    @Test
    fun restOver() {
        val workoutId = startWorkout()
        workouts.process.leaveFront()
        val notice =
            CooldownFinishedRenderer(
                context,
                workouts.poster(),
                DenzPendingIntents(context),
                workouts.store,
                data.exerciseRepository,
                workouts.process.lifecycle,
                scope,
            )

        workouts.await { notice.post(workoutId) }

        assertThat(shown(NotificationCategory.COOLDOWN_FINISHED).text())
            .isEqualTo("Next: $SHOWN_EXERCISE \u00b7 Set 1 of 2")
    }

    @Test
    fun aReminder() {
        workouts.await { reminders().remind(ReminderPost(listOf(session), null), moment) }

        assertThat(shown(NotificationCategory.WORKOUT_REMINDERS).title()).isEqualTo("$SHOWN is planned today")
    }

    @Test
    fun aMissedSession() {
        val missed = MissedSession(occurrence(PUSH_ID), PROGRAM_ID, HOSTILE, 1, today.minusDays(1))

        workouts.await { reminders().missed(listOf(missed), moment) }

        assertThat(shown(NotificationCategory.MISSED_SESSIONS).title()).isEqualTo("Missed: $SHOWN (yesterday)")
    }

    @Test
    fun thePinBeforeStart() {
        workouts.await { reminders().pin(session, moment) }

        assertThat(shown(NotificationCategory.PIN_BEFORE_START).title()).isEqualTo("Next: $SHOWN")
    }
}
