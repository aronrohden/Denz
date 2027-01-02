package dk.rohden.denz.notifications.reminders

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.StrictMode
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import dk.rohden.denz.MainActivity
import dk.rohden.denz.R
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.program.PlanWriter
import dk.rohden.denz.data.program.start
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.InstallId
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.DataStoreModule
import dk.rohden.denz.di.DeviceState
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.Finish
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.home.ui.HOME_VIEW_TOGGLE_TAG
import dk.rohden.denz.navigation.planTab
import dk.rohden.denz.notifications.DenzPendingIntents
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.notifications.NotificationPrefs
import dk.rohden.denz.notifications.NotificationRoutes
import dk.rohden.denz.notifications.pinned.PinnedDismissReceiver
import dk.rohden.denz.testing.DAY_ID
import dk.rohden.denz.testing.HookedDataStore
import dk.rohden.denz.testing.MOBILITY_ID
import dk.rohden.denz.testing.MemoryDataStore
import dk.rohden.denz.testing.PHASE_ID
import dk.rohden.denz.testing.PROGRAM_ID
import dk.rohden.denz.testing.PUSH_ID
import dk.rohden.denz.testing.RUN_SESSION_ID
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.restWorkout
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.string
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

private const val SECOND_DAY_ID = "0f8fad5b-d9cb-469f-a165-000000000005"
private const val WAIT_MILLIS = 20_000L

/** From the posted notification to the screen its tap opens, and from a swipe to what is remembered of it. */
@HiltAndroidTest
@UninstallModules(DataStoreModule::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
class ReminderTapTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val rule = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Inject
    lateinit var database: DenzDatabase

    @Inject
    lateinit var planWriter: PlanWriter

    @Inject
    lateinit var scheduler: ReminderScheduler

    @Inject
    lateinit var prefs: NotificationPrefs

    @Inject
    lateinit var ledgers: ReminderLedgerStore

    // Stores of this test alone: an application that an earlier test of this JVM left running follows the real ones
    // and would withdraw what is posted here.
    @BindValue
    @DeviceState
    @JvmField
    val deviceState: DataStore<Preferences> = HookedDataStore(MemoryDataStore())

    @BindValue
    @JvmField
    val devicePreferences: DataStore<Preferences> = MemoryDataStore()

    @Inject
    lateinit var store: ActiveWorkoutStore

    @Inject
    lateinit var installId: InstallId

    @Inject
    lateinit var clock: Clock

    @Inject
    @ApplicationScope
    lateinit var scope: CoroutineScope

    private val zone = ZoneId.systemDefault()
    private val today: LocalDate get() = clock.instant().atZone(zone).toLocalDate()
    private val minutesNow: Int get() = LocalTime.ofInstant(clock.instant(), zone).toSecondOfDay() / 60

    @Before
    fun inject() {
        hiltRule.inject()
        // StrictMode can be left on by an earlier test of this JVM, and setting up WorkManager writes a file.
        val policy = StrictMode.allowThreadDiskWrites()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            androidx.work.Configuration
                .Builder()
                .setExecutor(SynchronousExecutor())
                .setTaskExecutor(SynchronousExecutor())
                .build(),
        )
        StrictMode.setThreadPolicy(policy)
        runBlocking { prefs.setReminderMinutes(minutesNow) }
    }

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

    private fun <T> done(block: suspend () -> T) {
        val result = scope.async { block() }
        await { result.isCompleted }
        runBlocking { result.await() }
    }

    /** A program of today's sessions by name, then "Run" tomorrow. */
    private fun plan(
        vararg names: String,
        timeMinutes: Int? = null,
        startDaysAgo: Long = 0,
    ) {
        done {
            database.programDao().insert(programRow(PROGRAM_ID, "Strength"))
            database.planDao().insertPhases(listOf(phaseRow(PHASE_ID, PROGRAM_ID)))
            // A day added after the run passed its place takes no date, so the days are older than the run.
            val added = clock.instant() - Duration.ofDays(startDaysAgo + 1)
            database.planDao().insertDays(
                listOf(
                    dayRow(DAY_ID, PROGRAM_ID, PHASE_ID).copy(createdAt = added),
                    dayRow(SECOND_DAY_ID, PROGRAM_ID, PHASE_ID, position = 1).copy(createdAt = added),
                ),
            )
            database.planDao().insertSessions(
                names.mapIndexed { index, name ->
                    sessionRow(
                        if (index ==
                            0
                        ) {
                            PUSH_ID
                        } else {
                            MOBILITY_ID
                        },
                        PROGRAM_ID,
                        DAY_ID,
                        index,
                        name,
                    ).copy(timeOfDayMinutes = timeMinutes)
                } + sessionRow(RUN_SESSION_ID, PROGRAM_ID, SECOND_DAY_ID, name = "Run"),
            )
            check(planWriter.start(PROGRAM_ID, today).await())
            // A run cannot be started in the past, so an older one is made by moving this one back.
            val started = database.programRunDao().findLiveForProgram(PROGRAM_ID).single()
            database.programRunDao().update(started.copy(startDay = today.minusDays(startDaysAgo).toEpochDay()))
        }
    }

    private fun post(category: NotificationCategory = NotificationCategory.WORKOUT_REMINDERS): Notification {
        done { scheduler.run() }
        return checkNotNull(shadowOf(manager).getNotification(category.notificationId)) { "Nothing posted" }
    }

    private fun tapped(notification: Notification): Intent = shadowOf(notification.contentIntent).savedIntent

    private fun awaitText(text: String) =
        rule.waitUntil(WAIT_MILLIS) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun assertCalendar() {
        rule.waitUntil(WAIT_MILLIS) {
            rule.onAllNodesWithText(string(R.string.plan_tab_calendar)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.planTab(R.string.plan_tab_calendar).assertIsSelected()
    }

    @Test
    fun tappingAReminderAboutOneSessionOpensItsPreviewWithStart() {
        plan("Push")
        val notification = post()

        ActivityScenario.launch<MainActivity>(tapped(notification)).use {
            awaitText(string(R.string.program_start))
            awaitText("Push")
        }
    }

    @Test
    fun tappingAReminderAboutSeveralSessionsOpensTheCalendarAlsoWhenAnotherTabWasShown() {
        plan("Push", "Mobility")
        val notification = post()
        assertThat(tapped(notification).getStringExtra(DenzPendingIntents.EXTRA_ROUTE))
            .isEqualTo(NotificationRoutes.CALENDAR_TODAY)

        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
            awaitText(string(R.string.plan_title))
            rule.onAllNodesWithText(string(R.string.plan_title))[0].performClick()
            rule.planTab(R.string.plan_tab_programs).performClick()
            scenario.onActivity {
                InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, tapped(notification))
            }

            rule.waitForIdle()
            assertCalendar()
        }
    }

    @Test
    fun tappingAReminderWhoseSessionWasDeletedOpensTheCalendarWithoutAnError() {
        plan("Push")
        val notification = post()
        done {
            val session = sessionRow(PUSH_ID, PROGRAM_ID, DAY_ID, name = "Push")
            database.planDao().update(
                emptyList(),
                emptyList(),
                listOf(session.copy(deletedAt = clock.instant())),
                emptyList(),
                emptyList(),
            )
        }

        ActivityScenario.launch<MainActivity>(tapped(notification)).use {
            assertCalendar()
            rule.waitUntil(WAIT_MILLIS) {
                rule.onAllNodesWithText(string(R.string.program_start)).fetchSemanticsNodes().isEmpty()
            }
            assertCalendar()
        }
    }

    @Test
    fun tappingAMissedSessionsNotificationOpensTheCalendarWithItsPrompt() {
        runBlocking { prefs.setSwitchedOn(NotificationCategory.MISSED_SESSIONS, true) }
        plan("Push", startDaysAgo = 2)
        val run = runBlocking { database.programRunDao().findLiveForProgram(PROGRAM_ID).single() }
        done {
            // Trained two days ago, so that yesterday's session is missed and not merely not begun.
            val performed =
                restWorkout(installId.get(), restEntry("press", 90.0), id = "0f8fad5b-d9cb-469f-a165-000000000006")
                    .copy(
                        occurrence = OccurrenceKey(run.id, SlotKey(PHASE_ID, 0, DAY_ID), PUSH_ID),
                        programId = PROGRAM_ID,
                        startedAt = clock.instant() - Duration.ofDays(2),
                        lastActivityAt = clock.instant() - Duration.ofDays(2),
                        zoneId = zone.id,
                    )
            store.start(performed).await()
            store.apply(CompleteSet("press-1", SetValues(reps = 8, weightKg = 60.0)))
            store.apply(Finish())
            store.active.first { it == null }
        }
        val notification = post(NotificationCategory.MISSED_SESSIONS)
        assertThat(notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
            .isEqualTo("Missed: Run (yesterday)")

        ActivityScenario.launch<MainActivity>(tapped(notification)).use {
            awaitText(string(R.string.schedule_missed_pick_up))
            assertCalendar()
            rule.onNodeWithTag(HOME_VIEW_TOGGLE_TAG).assertDoesNotExist()
        }
    }

    @Test
    fun aSwipedPinIsRememberedAndNotShownAgainThatDay() {
        runBlocking { prefs.setSwitchedOn(NotificationCategory.PIN_BEFORE_START, true) }
        plan("Push", timeMinutes = minutesNow + 30)
        val pin = post(NotificationCategory.PIN_BEFORE_START)

        checkNotNull(pin.deleteIntent).send()
        manager.cancelAll()

        await { runBlocking { ledgers.ledger.first() }.pinDismissed.isNotEmpty() }
        done { scheduler.run() }
        assertThat(shadowOf(manager).getNotification(NotificationCategory.PIN_BEFORE_START.notificationId)).isNull()
    }

    @Test
    fun aDismissalThatCannotBeStoredIsGivenUpBeforeAndroidGivesUpOnTheBroadcast() {
        val gaveUp = CompletableDeferred<Unit>()
        (deviceState as HookedDataStore).beforeWrite = {
            try {
                awaitCancellation()
            } finally {
                gaveUp.complete(Unit)
            }
        }

        context.sendBroadcast(
            Intent(context, PinnedDismissReceiver::class.java)
                .putExtra(PinnedDismissReceiver.EXTRA_WORKOUT_ID, PUSH_ID),
        )

        await { gaveUp.isCompleted }
    }

    @Test
    fun aForgedDismissalIsIgnored() {
        listOf("", "session/a/b/0/c/d", NotificationRoutes.CALENDAR_TODAY).forEach {
            context.sendBroadcast(
                Intent(context, PinnedDismissReceiver::class.java)
                    .putExtra(PinnedDismissReceiver.EXTRA_PIN_KEY, it)
                    .putExtra(PinnedDismissReceiver.EXTRA_PIN_DAY, today.toEpochDay()),
            )
        }
        shadowOf(Looper.getMainLooper()).idle()

        assertThat(runBlocking { ledgers.ledger.first() }.pinDismissed.keys).isEmpty()
    }
}
