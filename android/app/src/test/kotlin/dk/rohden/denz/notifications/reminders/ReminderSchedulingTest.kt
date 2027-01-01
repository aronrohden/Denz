package dk.rohden.denz.notifications.reminders

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.os.StrictMode
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestDriver
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.notifications.DenzPendingIntents
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.notifications.NotificationCategory.MISSED_SESSIONS
import dk.rohden.denz.notifications.NotificationCategory.PIN_BEFORE_START
import dk.rohden.denz.notifications.NotificationCategory.WORKOUT_REMINDERS
import dk.rohden.denz.notifications.NotificationChannels
import dk.rohden.denz.notifications.NotificationGate
import dk.rohden.denz.notifications.NotificationPoster
import dk.rohden.denz.notifications.NotificationPrefs
import dk.rohden.denz.notifications.NotificationRoutes
import dk.rohden.denz.notifications.ReminderStyle
import dk.rohden.denz.sync.data.FirstFrame
import dk.rohden.denz.sync.data.SyncScheduler
import dk.rohden.denz.sync.data.SyncWorker
import dk.rohden.denz.testing.DAY_ID
import dk.rohden.denz.testing.FakeSchedule
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.FakeWorkoutLoggingBridge
import dk.rohden.denz.testing.MOBILITY_ID
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MemoryDataStore
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.PHASE_ID
import dk.rohden.denz.testing.PROGRAM_ID
import dk.rohden.denz.testing.PUSH_ID
import dk.rohden.denz.testing.RUN_SESSION_ID
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.TestProcess
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.drawnFirstFrame
import dk.rohden.denz.testing.occurrence
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.restWorkout
import dk.rohden.denz.testing.sessionRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private val COPENHAGEN = ZoneId.of("Europe/Copenhagen")
private val NEW_YORK = ZoneId.of("America/New_York")
private val TODAY: LocalDate = LocalDate.of(2026, 12, 20)
private const val WAIT_MILLIS = 10_000L

/** The reminders as Android shows them and the one work that wakes Denz for the next. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ReminderSchedulingTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val clock = MutableClock(instant("08:00"))
    private val data = MasterDataFixture(clock)
    private val schedule = FakeSchedule(TODAY, COPENHAGEN)
    private val logging = FakeWorkoutLoggingBridge()
    private val prefs = NotificationPrefs(MemoryDataStore())
    private val ledgers = ReminderLedgerStore(MemoryDataStore())
    private val process = TestProcess()
    private val gate = NotificationGate(context, prefs, process.lifecycle, Dispatchers.Unconfined)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var workManager: WorkManager
    private lateinit var driver: TestDriver

    @Before
    fun open() {
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
        initializeWorkManager()
    }

    private fun initializeWorkManager() {
        val scheduler = scheduler()
        // StrictMode can be left on by an earlier test of this JVM, and setting up WorkManager writes a file.
        val policy = StrictMode.allowThreadDiskWrites()
        val factory =
            object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ): ListenableWorker = ReminderWorker(appContext, workerParameters, scheduler)
            }
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            androidx.work.Configuration
                .Builder()
                .setExecutor(SynchronousExecutor())
                .setTaskExecutor(SynchronousExecutor())
                .setWorkerFactory(factory)
                .build(),
        )
        workManager = WorkManager.getInstance(context)
        driver = checkNotNull(WorkManagerTestInitHelper.getTestDriver(context))
        StrictMode.setThreadPolicy(policy)
    }

    @After
    fun close() {
        val job = checkNotNull(scope.coroutineContext[Job])
        job.cancel()
        // What is still running may need the main looper to end.
        await { job.isCompleted }
        data.close()
    }

    private fun scheduler(
        bridge: WorkoutLoggingBridge = logging,
        firstFrame: FirstFrame = drawnFirstFrame(),
    ): ReminderScheduler {
        val poster = NotificationPoster(context, prefs, gate, NotificationChannels(context), Dispatchers.Default)
        return ReminderScheduler(
            context,
            ReminderInputs(schedule, bridge, prefs, gate, Dispatchers.Default),
            ledgers,
            RemindersRenderer(context, poster, DenzPendingIntents(context), data.programRepository),
            firstFrame,
            clock,
            scope,
            Dispatchers.Default,
        )
    }

    private fun instant(
        time: String,
        date: LocalDate = TODAY,
        zone: ZoneId = COPENHAGEN,
    ) = LocalDateTime.of(date, LocalTime.parse(time)).atZone(zone).toInstant()

    private fun at(
        time: String,
        date: LocalDate = TODAY,
        zone: ZoneId = COPENHAGEN,
    ) {
        clock.now = instant(time, date, zone)
    }

    private fun style(style: ReminderStyle) = runBlocking { prefs.setReminderStyle(style) }

    private fun switch(
        category: NotificationCategory,
        on: Boolean = true,
    ) = runBlocking { prefs.setSwitchedOn(category, on) }

    private fun await(condition: () -> Boolean) {
        val until = System.currentTimeMillis() + WAIT_MILLIS
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Nothing happened" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    /** As when a process evaluates, at app start or after a sync. */
    private fun evaluate() = runBlocking { scheduler().run() }

    private fun works(): List<WorkInfo> =
        runBlocking { workManager.getWorkInfosForUniqueWorkFlow(REMINDER_WORK).first() }

    private fun planned(): WorkInfo? = works().singleOrNull { !it.state.isFinished }

    private fun plannedIn(): Duration? = planned()?.let { Duration.ofMillis(it.initialDelayMillis) }

    /** The planned wake-up comes. */
    private fun wake() {
        val id = checkNotNull(planned()).id
        driver.setInitialDelayMet(id)
        await { works().none { it.id == id && !it.state.isFinished } }
    }

    private fun shown(category: NotificationCategory = WORKOUT_REMINDERS): Notification? =
        shadowOf(manager).getNotification(category.notificationId)

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun Notification.route() =
        shadowOf(contentIntent).savedIntent.getStringExtra(DenzPendingIntents.EXTRA_ROUTE)

    private fun performed(sessionId: String?) =
        Performed(
            occurrence = sessionId?.let(::occurrence),
            programId = PROGRAM_ID,
            logId = "log",
            startedAt = instant("12:00"),
            zoneId = COPENHAGEN.id,
            state = PerformedState.STARTED,
            displayName = "Quick workout",
            programName = "",
        )

    @Test
    fun theGentleNudgeIsPlannedForTheReminderTimeAndPostedThenWithoutDetailsOnALockedScreen() {
        schedule.plan(PUSH_ID, "Push")
        evaluate()
        assertThat(plannedIn()).isEqualTo(Duration.ofHours(9))
        assertThat(shown()).isNull()

        at("17:00")
        wake()

        val notification = checkNotNull(shown())
        assertThat(notification.title()).isEqualTo("Push is planned today")
        assertThat(notification.visibility).isEqualTo(Notification.VISIBILITY_PRIVATE)
        assertThat(notification.publicVersion.title()).isEqualTo("Workout reminder")
        assertThat(notification.publicVersion.text()).isNull()
        assertThat(notification.channelId).isEqualTo("workout_reminders")
        assertThat(notification.flags and Notification.FLAG_AUTO_CANCEL != 0).isTrue()
        assertThat(notification.timeoutAfter).isEqualTo(Duration.ofHours(7).toMillis())
        assertThat(notification.route()).isEqualTo(NotificationRoutes.session(occurrence(PUSH_ID)))
        assertThat(plannedIn()).isEqualTo(Duration.ofDays(1))
    }

    @Test
    fun aWakeUpBeforeTheReminderTimePostsNothingAndPlansTheRemainder() {
        schedule.plan(PUSH_ID, "Push")
        evaluate()

        at("16:59")
        wake()

        assertThat(shown()).isNull()
        assertThat(plannedIn()).isEqualTo(Duration.ofMinutes(1))
        assertThat(shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms).isEmpty()
        at("17:00")
        wake()
        assertThat(shown()?.title()).isEqualTo("Push is planned today")
    }

    @Test
    fun twoSessionsShareOneNudgeThatOpensTheCalendar() {
        schedule.plan(PUSH_ID, "Push")
        schedule.plan(RUN_SESSION_ID, "Run")
        at("17:00")

        evaluate()

        assertThat(shown()?.title()).isEqualTo("Push and Run are planned today")
        assertThat(shown()?.route()).isEqualTo(NotificationRoutes.CALENDAR_TODAY)
    }

    @Test
    fun noNudgeAfterAWorkoutOfTodayOnARestDayOrWhenTooLate() {
        schedule.plan(PUSH_ID, "Push")
        logging.performedRecords.value = listOf(performed(sessionId = null))
        at("17:00")
        evaluate()
        assertThat(shown()).isNull()

        logging.performedRecords.value = emptyList()
        at("18:15")
        evaluate()
        assertThat(shown()).isNull()

        at("17:00")
        schedule.change(PUSH_ID, SessionStatus.PLANNED, TODAY.plusDays(1))
        evaluate()
        assertThat(shown()).isNull()
    }

    @Test
    fun aNewReminderTimePlansTheNudgeForIt() {
        at("06:00")
        schedule.plan(PUSH_ID, "Push")
        scheduler().start()
        await { plannedIn() == Duration.ofHours(11) }

        runBlocking { prefs.setReminderMinutes(7 * 60 + 30) }

        await { plannedIn() == Duration.ofMinutes(90) }
    }

    @Test
    fun onScheduleRemindsAtTheSessionsTimeOfflineAndSignedOut() {
        Settings.Global.putInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 1)
        style(ReminderStyle.ON_SCHEDULE)
        schedule.plan(PUSH_ID, "Push", "18:00")
        schedule.plan(RUN_SESSION_ID, "Run")
        evaluate()
        assertThat(plannedIn()).isEqualTo(Duration.ofHours(10))
        assertThat(checkNotNull(planned()).constraints.requiredNetworkType).isEqualTo(NetworkType.NOT_REQUIRED)

        at("18:00")
        wake()

        assertThat(shown()?.title()).isEqualTo("Push · 18:00")
        assertThat(shown()?.route()).isEqualTo(NotificationRoutes.session(occurrence(PUSH_ID)))
    }

    @Test
    fun sessionsAtTheSameTimeShareOneNotification() {
        style(ReminderStyle.ON_SCHEDULE)
        schedule.plan(PUSH_ID, "Push", "07:00")
        schedule.plan(MOBILITY_ID, "Mobility", "07:00")
        at("07:00")

        evaluate()

        assertThat(shown()?.title()).isEqualTo("Push and Mobility · 07:00")
        assertThat(shown()?.route()).isEqualTo(NotificationRoutes.CALENDAR_TODAY)
    }

    @Test
    fun aSessionStartedOnAnotherDeviceGetsNoReminder() {
        style(ReminderStyle.ON_SCHEDULE)
        schedule.plan(PUSH_ID, "Push", "18:00")
        evaluate()

        // Synced from the tablet while no process ran on the phone.
        logging.performedRecords.value = listOf(performed(PUSH_ID))
        schedule.change(PUSH_ID, SessionStatus.DONE)
        at("18:00")
        wake()

        assertThat(shown()).isNull()
    }

    @Test
    fun afterTravelTheReminderComesAtTheSameWallClockTimeThere() {
        style(ReminderStyle.ON_SCHEDULE)
        schedule.plan(PUSH_ID, "Push", "18:00")
        scheduler().start()
        await { plannedIn() == Duration.ofHours(10) }

        schedule.travelTo(NEW_YORK)

        await { plannedIn() == Duration.ofHours(16) }
        at("18:00", zone = NEW_YORK)
        wake()
        assertThat(shown()?.title()).isEqualTo("Push · 18:00")
    }

    @Test
    fun noReminderWhileAWorkoutIsActive() {
        style(ReminderStyle.ON_SCHEDULE)
        schedule.plan(RUN_SESSION_ID, "Run", "19:00")
        evaluate()
        logging.activeWorkout.value = true
        at("19:00")

        wake()

        assertThat(shown()).isNull()
    }

    @Test
    fun aShownReminderGoesWhenItsSessionIsStarted() {
        style(ReminderStyle.ON_SCHEDULE)
        schedule.plan(PUSH_ID, "Push", "18:00")
        at("18:00")
        scheduler().start()
        await { shown() != null }

        logging.activeWorkout.value = true
        schedule.change(PUSH_ID, SessionStatus.DONE)

        await { shown() == null }
    }

    @Test
    fun aShownReminderGoesWhenItsSessionIsPushedAndNoOtherComesForItToday() {
        style(ReminderStyle.ON_SCHEDULE)
        schedule.plan(PUSH_ID, "Push", "18:00")
        at("18:00")
        scheduler().start()
        await { shown() != null }

        schedule.change(PUSH_ID, SessionStatus.PLANNED, TODAY.plusDays(1))
        await { shown() == null }

        schedule.change(PUSH_ID, SessionStatus.TODAY)
        at("18:05")
        evaluate()
        assertThat(shown()).isNull()
    }

    @Test
    fun choosingOffRemovesThePlannedAndThePostedReminders() {
        style(ReminderStyle.ON_SCHEDULE)
        schedule.plan(PUSH_ID, "Push", "18:00")
        at("17:00")
        scheduler().start()
        await { plannedIn() == Duration.ofHours(1) }

        style(ReminderStyle.OFF)

        await { planned() == null }
        at("18:00")
        evaluate()
        assertThat(shown()).isNull()
        assertThat(planned()).isNull()
    }

    @Test
    fun aReminderThatMayNotBePostedIsNotRecordedAsTold() {
        NotificationChannels(context).ensure()
        val channel = manager.getNotificationChannel(WORKOUT_REMINDERS.channelId)
        channel.importance = NotificationManager.IMPORTANCE_NONE
        schedule.plan(PUSH_ID, "Push")
        at("17:00")
        evaluate()
        assertThat(shown()).isNull()

        channel.importance = NotificationManager.IMPORTANCE_DEFAULT
        at("17:10")
        evaluate()

        assertThat(shown()?.title()).isEqualTo("Push is planned today")
    }

    @Test
    fun aMissedSessionIsToldOnceAndGoesWhenItIsResolved() {
        switch(MISSED_SESSIONS)
        schedule.plan(PUSH_ID, "Push", status = SessionStatus.MISSED, date = TODAY.minusDays(1))
        evaluate()
        assertThat(shown(MISSED_SESSIONS)).isNull()

        at("17:00")
        wake()

        val notification = checkNotNull(shown(MISSED_SESSIONS))
        assertThat(notification.title()).isEqualTo("Missed: Push (yesterday)")
        assertThat(notification.text()).isEqualTo("Push, skip or pick up the slack in Denz")
        assertThat(notification.publicVersion.title()).isEqualTo("Missed session")
        assertThat(notification.route()).isEqualTo(NotificationRoutes.missed(PROGRAM_ID))
        assertThat(notification.flags and Notification.FLAG_AUTO_CANCEL != 0).isTrue()
        schedule.change(PUSH_ID, SessionStatus.SKIPPED, TODAY.minusDays(1))
        evaluate()
        assertThat(shown(MISSED_SESSIONS)).isNull()
    }

    @Test
    fun aSessionStillMissedTheNextDayIsNotToldAgain() {
        switch(MISSED_SESSIONS)
        schedule.plan(PUSH_ID, "Push", status = SessionStatus.MISSED, date = TODAY.minusDays(1))
        at("17:00")
        evaluate()
        manager.cancelAll()

        schedule.dayPasses()
        at("17:00", TODAY.plusDays(1))
        evaluate()

        assertThat(shown(MISSED_SESSIONS)).isNull()
    }

    @Test
    fun withTheDefaultSettingsNeitherAMissedSessionNorAPinIsShown() {
        schedule.plan(PUSH_ID, "Push", "18:00")
        schedule.plan(RUN_SESSION_ID, "Run", status = SessionStatus.MISSED, date = TODAY.minusDays(1))
        at("17:00")

        evaluate()

        assertThat(shown(MISSED_SESSIONS)).isNull()
        assertThat(shown(PIN_BEFORE_START)).isNull()
    }

    @Test
    fun aSyncedChangeIsPlannedForInAProcessThatNeverDraws() {
        val phone = SyncDevice(folder.newFolder(), FakeSyncServer(clock))
        // The device has set up its own WorkManager.
        initializeWorkManager()
        style(ReminderStyle.ON_SCHEDULE)
        val reminders = scheduler(firstFrame = FirstFrame())
        reminders.start()
        schedule.plan(PUSH_ID, "Push", "18:00")
        val factory =
            object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ): ListenableWorker =
                    SyncWorker(appContext, workerParameters, phone.engine(), SyncScheduler(context), reminders)
            }

        val worker = TestListenableWorkerBuilder<SyncWorker>(context).setWorkerFactory(factory).build()
        runBlocking { worker.doWork() }

        assertThat(plannedIn()).isEqualTo(Duration.ofHours(10))
        phone.close()
    }

    @Test
    fun aFailedLookAtTheRemindersIsTriedAgain() {
        val failing =
            object : WorkoutLoggingBridge by logging {
                override fun observePerformedInRange(
                    fromEpochDay: Long,
                    throughEpochDay: Long,
                ): Flow<List<Performed>> = flow { error("unreadable") }
            }
        val reminders = scheduler(failing)
        val factory =
            object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ): ListenableWorker = ReminderWorker(appContext, workerParameters, reminders)
            }

        val worker = TestListenableWorkerBuilder<ReminderWorker>(context).setWorkerFactory(factory).build()
        val result = runBlocking { worker.doWork() }

        assertThat(result).isEqualTo(ListenableWorker.Result.retry())
    }

    private fun planPushWithSixExercises() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        data.insert(programRow(PROGRAM_ID, "Strength"))
        data.insertPhases(phaseRow(PHASE_ID, PROGRAM_ID))
        data.insertDays(dayRow(DAY_ID, PROGRAM_ID, PHASE_ID))
        data.insertSessions(sessionRow(PUSH_ID, PROGRAM_ID, DAY_ID, name = "Push"))
        data.insertBlocks(
            *(0..5).map { blockRow("block-$it", PROGRAM_ID, PUSH_ID, "press", it) }.toTypedArray(),
        )
        schedule.plan(PUSH_ID, "Push", "18:00")
    }

    @Test
    fun thePinBeforeStartIsAnOngoingNotificationThatIsNotALiveUpdate() {
        switch(PIN_BEFORE_START)
        style(ReminderStyle.OFF)
        planPushWithSixExercises()
        evaluate()
        assertThat(plannedIn()).isEqualTo(Duration.ofHours(9))

        at("17:00")
        wake()

        val pin = checkNotNull(shown(PIN_BEFORE_START))
        assertThat(pin.title()).isEqualTo("Next: Push · 18:00 · 6 exercises")
        assertThat(pin.publicVersion.title()).isEqualTo("Next workout today")
        assertThat(pin.channelId).isEqualTo("pin_before_start")
        assertThat(manager.getNotificationChannel(pin.channelId).importance)
            .isEqualTo(NotificationManager.IMPORTANCE_LOW)
        assertThat(pin.flags and Notification.FLAG_ONGOING_EVENT != 0).isTrue()
        assertThat(NotificationCompat.isRequestPromotedOngoing(pin)).isFalse()
        assertThat(pin.flags and Notification.FLAG_PROMOTED_ONGOING).isEqualTo(0)
        assertThat(pin.timeoutAfter).isEqualTo(Duration.ofHours(7).toMillis())
        assertThat(pin.route()).isEqualTo(NotificationRoutes.session(occurrence(PUSH_ID)))
    }

    @Test
    fun startingTheSessionReplacesThePinWithThePinnedCard() {
        switch(PIN_BEFORE_START)
        planPushWithSixExercises()
        at("17:00")
        val workouts = WorkoutFixture(data)
        workouts.pinnedSession(drawnFirstFrame()).start()
        scheduler(workouts.bridge).start()
        await { shown(PIN_BEFORE_START) != null }

        val owner = workouts.await { workouts.installId.get() }
        workouts.await { workouts.store.start(restWorkout(owner, restEntry("press", 90.0))).await() }
        schedule.change(PUSH_ID, SessionStatus.DONE)

        await { shown(PIN_BEFORE_START) == null && shown(NotificationCategory.PINNED_SESSION) != null }
    }
}
