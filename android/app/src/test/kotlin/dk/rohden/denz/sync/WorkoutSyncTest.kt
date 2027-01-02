package dk.rohden.denz.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.data.user.AutoFinishChoice
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.AutoFinishSupervisor
import dk.rohden.denz.data.workout.InstallId
import dk.rohden.denz.data.workout.MachineNoteRepository
import dk.rohden.denz.data.workout.PendingReview
import dk.rohden.denz.data.workout.WorkoutLoggingBridgeImpl
import dk.rohden.denz.data.workout.WorkoutRepository
import dk.rohden.denz.data.workout.WorkoutStarter
import dk.rohden.denz.data.workout.WorkoutWriter
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.workout.AutoFinish
import dk.rohden.denz.domain.workout.AutoFinishReason
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.Discard
import dk.rohden.denz.domain.workout.EditValues
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutEdit
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.sync.data.FirstFrame
import dk.rohden.denz.sync.data.PullBeforeAutoFinish
import dk.rohden.denz.sync.data.SyncOutcome
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.SyncedLibrary
import dk.rohden.denz.testing.TestProcess
import dk.rohden.denz.testing.later
import dk.rohden.denz.testing.syncAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.ZoneOffset
import java.util.UUID

private const val TIMEOUT_MILLIS = 10_000L
private const val SETTLE_MILLIS = 500L

private fun newId() = UUID.randomUUID().toString()

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutSyncTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val serverClock = MutableClock()
    private val server = FakeSyncServer(serverClock)
    private lateinit var phone: SyncDevice
    private lateinit var tablet: SyncDevice

    private val workoutId = newId()
    private val entryId = newId()
    private val firstSet = newId()
    private val secondSet = newId()
    private val thirdSet = newId()
    private val allSets = listOf(firstSet, secondSet, thirdSet, newId())

    @Before
    fun open() {
        // The active workout lives on the main thread, which the test itself runs on.
        Dispatchers.setMain(Dispatchers.Unconfined)
        phone = SyncDevice(folder.root.resolve("phone"), server)
        tablet = SyncDevice(folder.root.resolve("tablet"), server)
    }

    @After
    fun close() {
        tablet.close()
        phone.close()
        Dispatchers.resetMain()
    }

    private suspend fun signInBoth() {
        phone.signIn()
        tablet.signIn()
        syncAll(phone, tablet)
    }

    private fun writer(device: SyncDevice) = WorkoutWriter(device.fixture.database, device.fixture.queue, device.clock)

    private suspend fun create(
        device: SyncDevice,
        state: WorkoutState.Known,
        owner: String = newId(),
        setIds: List<String> = listOf(firstSet, secondSet),
    ) {
        val now = device.clock.instant()
        val set = { id: String, position: Int -> WorkoutSet(id, position, SetKind.Known.WORKING) }
        val workout =
            Workout(
                id = workoutId,
                occurrence = null,
                programId = null,
                name = "Push",
                programName = null,
                phaseName = null,
                dayLabel = null,
                startedAt = now,
                zoneId = "UTC",
                state = state,
                lastActivityAt = now,
                ownerInstallId = owner,
                exercises =
                    listOf(
                        WorkoutExercise(
                            id = entryId,
                            position = 0,
                            exerciseId = newId(),
                            optionId = null,
                            plannedOptionId = null,
                            blockId = null,
                            trackingType = TrackingType.Known.REPS_WEIGHT,
                            // As an exercise without equipment: the server must still accept the row.
                            convention = WeightConvention.fromCode(WorkoutExercise.NO_CODE),
                            sets = setIds.mapIndexed { position, id -> set(id, position) },
                        ),
                    ),
            )
        val writer = writer(device)
        assertThat(writer.insert(workout, writer.nextSequence()).await()).isEqualTo(true)
    }

    private suspend fun edit(
        device: SyncDevice,
        edit: WorkoutEdit,
    ) {
        val writer = writer(device)
        assertThat(writer.write(workoutId, edit, device.clock.instant(), writer.nextSequence()).await()).isEqualTo(true)
    }

    private suspend fun stored(device: SyncDevice) =
        checkNotNull(
            device.fixture.database
                .workoutDao()
                .findIncludingDeleted(workoutId),
        ).toWorkout()

    private suspend fun reps(device: SyncDevice) =
        stored(device)
            .exercises
            .single()
            .sets
            .map { it.values.reps }

    @Test
    fun changesToDifferentSetsOnTwoDevicesBothShow() =
        runTest {
            signInBoth()
            later(serverClock, phone, tablet)
            create(phone, WorkoutState.Known.COMPLETED)
            syncAll(phone, tablet)
            later(serverClock, phone, tablet)

            edit(phone, EditValues(firstSet, SetValues(reps = 9)))
            edit(tablet, EditValues(secondSet, SetValues(reps = 7)))
            syncAll(phone, tablet, phone)

            assertThat(reps(phone)).isEqualTo(listOf<Int?>(9, 7))
            assertThat(reps(tablet)).isEqualTo(listOf<Int?>(9, 7))
        }

    @Test
    fun aDiscardWinsOverAChangeMadeElsewhere() =
        runTest {
            signInBoth()
            later(serverClock, phone, tablet)
            create(phone, WorkoutState.Known.COMPLETED)
            syncAll(phone, tablet)
            later(serverClock, phone, tablet)

            edit(phone, Discard())
            later(serverClock, phone, tablet)
            edit(tablet, EditValues(firstSet, SetValues(reps = 9)))
            syncAll(phone, tablet, phone)

            assertThat(stored(phone).discardedAt).isNotNull()
            assertThat(stored(tablet).discardedAt).isNotNull()
        }

    @Test
    fun aWorkoutActiveOnOneDeviceIsInProgressOnTheOtherWhichCanStillStart() =
        runTest {
            signInBoth()
            later(serverClock, phone, tablet)
            create(phone, WorkoutState.Known.ACTIVE)
            syncAll(phone, tablet)

            val app = app(tablet)
            val store = app.store
            val starter = app.starter
            val bridge = WorkoutLoggingBridgeImpl(tablet.fixture.database, store, starter)
            val today =
                tablet.clock
                    .instant()
                    .atZone(ZoneOffset.UTC)
                    .toLocalDate()
                    .toEpochDay()

            assertThat(bridge.activeWorkout.first()).isFalse()
            val performed = bridge.observePerformedInRange(today, today).first().single()
            assertThat(performed.logId).isEqualTo(workoutId)
            assertThat(performed.state).isEqualTo(PerformedState.STARTED)
            assertThat(store.workout.value).isNull()
            assertThat(starter.startQuick()).isNotNull()
            assertThat(stored(tablet).state).isEqualTo(WorkoutState.Known.ACTIVE)
            assertThat(bridge.observePerformedInRange(today + 1, today + 1).first()).isEmpty()
        }

    @Test
    fun aReviewNoteDismissedOnOneDeviceIsGoneOnTheOther() =
        runTest {
            signInBoth()
            later(serverClock, phone, tablet)
            create(phone, WorkoutState.Known.ACTIVE)
            edit(phone, AutoFinish(phone.clock.instant(), AutoFinishReason.Known.INACTIVITY))
            syncAll(phone, tablet)
            assertThat(reviews(tablet).observePendingReviews().first())
                .isEqualTo(listOf(PendingReview(workoutId, "Push", 1)))
            later(serverClock, phone, tablet)

            reviews(phone).markReviewed(workoutId)
            phone.fixture.queue.submit {}
            syncAll(phone, tablet)

            assertThat(reviews(tablet).observePendingReviews().first()).isEmpty()
            assertThat(stored(tablet).reviewPending).isFalse()
        }

    @Test
    fun continuingOnTheOtherDeviceMovesTheWorkoutThere() =
        runTest {
            signInBoth()
            later(serverClock, phone, tablet)
            val onTablet = app(tablet)
            create(tablet, WorkoutState.Known.ACTIVE, owner = onTablet.installId.get())
            edit(tablet, CompleteSet(firstSet, SetValues(reps = 8)))
            onTablet.store.ensureLoaded()
            assertThat(onTablet.store.workout.value).isNotNull()
            syncAll(tablet, phone)
            later(serverClock, phone, tablet)
            val onPhone = app(phone)

            assertThat(onPhone.starter.continueHere(workoutId)).isTrue()

            assertThat(
                onPhone.store.workout.value
                    ?.exercises
                    ?.single()
                    ?.sets
                    ?.map { it.status },
            ).isEqualTo(listOf(SetStatus.Known.COMPLETED, SetStatus.Known.PENDING))
            phone.fixture.queue.submit {}
            assertThat(stored(phone).ownerInstallId).isEqualTo(onPhone.installId.get())
            assertThat(stored(phone).lastActivityAt).isEqualTo(phone.clock.instant())
            syncAll(phone, tablet)

            assertThat(stored(tablet).ownerInstallId).isEqualTo(onPhone.installId.get())
            assertThat(stored(tablet).state).isEqualTo(WorkoutState.Known.ACTIVE)
            // Neither the mini bar nor any start action sees it as the tablet's any more.
            until { onTablet.store.workout.value == null }
        }

    @Test
    fun aWorkoutStartedOnThePhoneFinishesTheOneStillRunningOnTheTablet() =
        runTest {
            signInBoth()
            later(serverClock, phone, tablet)
            val onTablet = app(tablet)
            create(tablet, WorkoutState.Known.ACTIVE, owner = onTablet.installId.get())
            syncAll(tablet, phone)
            later(serverClock, phone, tablet)
            val started = checkNotNull(app(phone).starter.startQuick())
            phone.fixture.queue.submit {}
            val startedAt = phone.clock.instant()
            syncAll(phone, tablet)

            supervise(tablet, onTablet)

            until { stored(tablet).state == WorkoutState.Known.AUTO_FINISHED }
            assertThat(started).isNotEqualTo(workoutId)
            assertThat(stored(tablet).finishedAt).isEqualTo(startedAt)
            assertThat(stored(tablet).autoFinishReason).isEqualTo(AutoFinishReason.Known.NEW_START)
        }

    /**
     * The tablet starts a workout and completes its first set. The phone continues it, completes two more and uploads,
     * which the tablet does not fetch. Returns once the tablet's workout is long overdue there.
     */
    private suspend fun continuedOnThePhoneWithoutTheTabletKnowing(): App {
        signInBoth()
        later(serverClock, phone, tablet)
        val onTablet = app(tablet)
        create(tablet, WorkoutState.Known.ACTIVE, onTablet.installId.get(), allSets)
        edit(tablet, CompleteSet(firstSet, SetValues(reps = 8)))
        onTablet.store.ensureLoaded()
        syncAll(tablet, phone)
        later(serverClock, phone, tablet)
        assertThat(app(phone).starter.continueHere(workoutId)).isTrue()
        phone.fixture.queue.submit {}
        later(serverClock, phone, tablet)
        edit(phone, CompleteSet(secondSet, SetValues(reps = 7)))
        edit(phone, CompleteSet(thirdSet, SetValues(reps = 6)))
        assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)
        serverClock.advance(Duration.ofHours(4))
        phone.clock.advance(Duration.ofHours(4))
        tablet.clock.advance(Duration.ofHours(4))
        return onTablet
    }

    private suspend fun assertActiveOnThePhoneOnBothDevices(owner: String) {
        listOf(phone, tablet).forEach { device ->
            val workout = stored(device)
            assertThat(workout.state).isEqualTo(WorkoutState.Known.ACTIVE)
            assertThat(workout.ownerInstallId).isEqualTo(owner)
            assertThat(workout.finishedAt).isNull()
            assertThat(workout.autoFinishReason).isNull()
            assertThat(workout.reviewPending).isFalse()
            assertThat(workout.reviewCount).isEqualTo(0)
            assertThat(statuses(device)).containsExactly(
                SetStatus.Known.COMPLETED,
                SetStatus.Known.COMPLETED,
                SetStatus.Known.COMPLETED,
                SetStatus.Known.PENDING,
            )
        }
    }

    private suspend fun statuses(device: SyncDevice) =
        stored(device)
            .exercises
            .single()
            .sets
            .map { it.status }

    @Test
    fun aStaleOwnerThatIsOnlineFetchesFirstAndLeavesTheWorkoutAlone() =
        runTest {
            val onTablet = continuedOnThePhoneWithoutTheTabletKnowing()
            val owner = stored(phone).ownerInstallId
            val synced = CompletableDeferred<SyncOutcome>()

            supervise(tablet, onTablet) { synced.complete(tablet.sync()) }

            until { synced.isCompleted && onTablet.store.workout.value == null }
            settle()
            assertThat(synced.await()).isEqualTo(SyncOutcome.SUCCESS)
            assertThat(stored(tablet).state).isEqualTo(WorkoutState.Known.ACTIVE)
            assertThat(stored(tablet).ownerInstallId).isEqualTo(owner)
            syncAll(tablet, phone, tablet)
            assertActiveOnThePhoneOnBothDevices(owner)
        }

    @Test
    fun aStaleOwnerThatIsOfflineFinishesAndLosesToThePhoneAtTheNextSync() =
        runTest {
            val onTablet = continuedOnThePhoneWithoutTheTabletKnowing()
            val owner = stored(phone).ownerInstallId
            tablet.fixture.online = false

            supervise(tablet, onTablet) { error("No sync is asked for offline") }

            until { stored(tablet).state == WorkoutState.Known.AUTO_FINISHED }
            assertThat(statuses(tablet)).containsExactly(
                SetStatus.Known.COMPLETED,
                SetStatus.Known.SKIPPED,
                SetStatus.Known.SKIPPED,
                SetStatus.Known.SKIPPED,
            )
            tablet.fixture.online = true
            syncAll(tablet, phone, tablet)
            assertActiveOnThePhoneOnBothDevices(owner)
        }

    @Test
    fun aSetCompletedElsewhereWinsOverAnOfflineAutomaticFinish() =
        runTest {
            signInBoth()
            later(serverClock, phone, tablet)
            val onTablet = app(tablet)
            create(tablet, WorkoutState.Known.ACTIVE, onTablet.installId.get())
            onTablet.store.ensureLoaded()
            syncAll(tablet, phone)
            later(serverClock, phone, tablet)
            edit(phone, CompleteSet(firstSet, SetValues(reps = 9)))
            assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)
            tablet.clock.advance(Duration.ofHours(4))
            tablet.fixture.online = false

            supervise(tablet, onTablet)

            until { stored(tablet).state == WorkoutState.Known.AUTO_FINISHED }
            serverClock.advance(Duration.ofHours(4))
            phone.clock.advance(Duration.ofHours(4))
            syncAll(tablet, phone, tablet)
            listOf(phone, tablet).forEach { device ->
                assertThat(statuses(device).first()).isEqualTo(SetStatus.Known.COMPLETED)
                assertThat(reps(device).first()).isEqualTo(9)
            }
        }

    @Test
    fun notesWithLineBreaksReachTheOtherDeviceUnchanged() =
        runTest {
            signInBoth()
            later(serverClock, phone, tablet)
            val logged = signedOutWorkout(phone, 0, "seat low\r\ngrip wide\nslow")
            val legPress = newId()
            val central = newId()
            write(phone, legPress, central, "seat 4\nback 2")

            syncAll(phone, tablet)

            val received =
                tablet.fixture.database
                    .workoutDao()
                    .findIncludingDeleted(logged.id)
            assertThat(received?.toWorkout()).isEqualTo(logged)
            assertThat(machineNotes(tablet).observe(central, setOf(legPress)).first())
                .isEqualTo(mapOf(legPress to "seat 4\nback 2"))
            assertThat(
                phone.fixture.database
                    .syncStateDao()
                    .rejections(),
            ).isEmpty()
        }

    @Test
    fun aWorkoutPreferenceSyncsAndADevicePreferenceStaysOnItsDevice() =
        runTest {
            signInBoth()
            later(serverClock, phone, tablet)

            phone.fixture.preferences.setAutoFinish(AutoFinishChoice.AtMidnight(false))
            tablet.fixture.device.setKeepScreenOnDuringWorkouts(false)
            syncAll(phone, tablet, phone)

            assertThat(autoFinish(tablet).atMidnight).isFalse()
            assertThat(autoFinish(tablet).onNewStart).isTrue()
            assertThat(keepsScreenOn(tablet)).isFalse()
            assertThat(keepsScreenOn(phone)).isTrue()
        }

    @Test
    fun workoutsLoggedSignedOutUploadAtTheFirstSignInAndReachASecondDevice() =
        runTest {
            val logged = List(10) { signedOutWorkout(phone, it) }
            assertThat(server.rows()).isEmpty()
            later(serverClock, phone, tablet)

            signInBoth()
            syncAll(phone, tablet)

            logged.forEach { workout ->
                val received =
                    tablet.fixture.database
                        .workoutDao()
                        .findIncludingDeleted(workout.id)
                assertThat(received?.toWorkout()).isEqualTo(workout)
            }
        }

    /** A finished workout with two exercises, their sets and a note on each level. */
    private suspend fun signedOutWorkout(
        device: SyncDevice,
        number: Int,
        lines: String = "one line",
    ): Workout {
        val now = device.clock.instant()
        val entry = { position: Int ->
            WorkoutExercise(
                id = newId(),
                position = position,
                exerciseId = newId(),
                optionId = newId(),
                plannedOptionId = null,
                blockId = null,
                trackingType = TrackingType.Known.REPS_WEIGHT,
                convention = WeightConvention.Known.TOTAL_INCL_BAR,
                planNote = "plan note $lines",
                note = "exercise note $lines",
                sets =
                    List(2) {
                        WorkoutSet(
                            id = newId(),
                            position = it,
                            kind = SetKind.Known.WORKING,
                            status = SetStatus.Known.COMPLETED,
                            values = SetValues(reps = 8 + number, weightKg = 60.0 + it),
                            completedAt = now,
                            note = "set note $lines",
                        )
                    },
            )
        }
        val workout =
            Workout(
                id = newId(),
                occurrence = null,
                programId = null,
                name = "Workout $number",
                programName = null,
                phaseName = null,
                dayLabel = null,
                startedAt = now,
                zoneId = "UTC",
                state = WorkoutState.Known.COMPLETED,
                finishedAt = now,
                lastActivityAt = now,
                ownerInstallId = newId(),
                note = "workout note $lines",
                exercises = listOf(entry(0), entry(1)),
            )
        val writer = writer(device)
        assertThat(writer.insert(workout, writer.nextSequence()).await()).isEqualTo(true)
        return workout
    }

    private suspend fun autoFinish(device: SyncDevice) =
        checkNotNull(
            device.fixture.preferences
                .observe()
                .first(),
        ).autoFinish

    private suspend fun keepsScreenOn(device: SyncDevice) =
        device.fixture.device
            .observe()
            .first()
            .keepScreenOnDuringWorkouts

    private fun reviews(device: SyncDevice) = WorkoutRepository(device.fixture.database, writer(device), device.clock)

    private class App(
        val installId: InstallId,
        val store: ActiveWorkoutStore,
        val starter: WorkoutStarter,
    )

    private fun app(device: SyncDevice): App {
        val database = device.fixture.database
        val installId = InstallId(device.fixture.dataStore, IdGenerator { newId() })
        val store = ActiveWorkoutStore(database, writer(device), installId, device.clock, device.fixture.scope)
        val starter =
            WorkoutStarter(
                database,
                store,
                ProgramRepository(database, SyncedLibrary(device).exercises, Dispatchers.Default),
                installId,
                IdGenerator { newId() },
                device.clock,
                ScheduleZoneProvider { ZoneOffset.UTC },
                ApplicationProvider.getApplicationContext<Context>(),
            )
        return App(installId, store, starter)
    }

    /** Runs the supervisor of a signed-in device, with [requestSync] in place of WorkManager. */
    private fun supervise(
        device: SyncDevice,
        app: App,
        requestSync: suspend () -> Unit = {},
    ) {
        val firstFrame = FirstFrame()
        AutoFinishSupervisor(
            firstFrame,
            device.fixture.database,
            app.store,
            device.fixture.preferences,
            PullBeforeAutoFinish(
                device.fixture.repository.state,
                device.fixture.network,
                requestSync,
                device.fixture.database,
                device.clock,
            ),
            device.clock,
            TestProcess().lifecycle,
            device.fixture.scope,
        ).start()
        firstFrame.report()
    }

    /** Lets a check that is under way come to its end, so that a finish it should not make would show. */
    private suspend fun settle() = withContext(Dispatchers.Default) { delay(SETTLE_MILLIS) }

    private suspend fun until(condition: suspend () -> Boolean) =
        withContext(Dispatchers.Default) {
            withTimeout(TIMEOUT_MILLIS) {
                while (!condition()) delay(10)
            }
        }

    @Test
    fun aMachineNoteWrittenOnBothDevicesIsOneNoteWithTheLaterText() =
        runTest {
            signInBoth()
            later(serverClock, phone, tablet)
            val legPress = newId()
            val central = newId()

            write(phone, legPress, central, "seat 4")
            later(serverClock, phone, tablet)
            write(tablet, legPress, central, "seat 5")
            syncAll(phone, tablet, phone)

            listOf(phone, tablet).forEach { device ->
                assertThat(machineNotes(device).observe(central, setOf(legPress)).first())
                    .isEqualTo(mapOf(legPress to "seat 5"))
                assertThat(noteRows(device)).isEqualTo(1)
            }
        }

    private suspend fun noteRows(device: SyncDevice) =
        withContext(Dispatchers.IO) {
            device.fixture.database
                .query("SELECT COUNT(*) FROM machine_setting_note", null)
                .use { if (it.moveToFirst()) it.getInt(0) else 0 }
        }

    private fun machineNotes(device: SyncDevice) =
        MachineNoteRepository(device.fixture.database, device.fixture.queue, device.clock)

    private suspend fun write(
        device: SyncDevice,
        exerciseId: String,
        gymId: String,
        text: String,
    ) {
        machineNotes(device).write(exerciseId, gymId, text)
        device.fixture.queue.submit {}
    }
}
