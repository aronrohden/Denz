package dk.rohden.denz.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.InstallId
import dk.rohden.denz.data.workout.MachineNoteRepository
import dk.rohden.denz.data.workout.WorkoutLoggingBridgeImpl
import dk.rohden.denz.data.workout.WorkoutStarter
import dk.rohden.denz.data.workout.WorkoutWriter
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.workout.Discard
import dk.rohden.denz.domain.workout.EditValues
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutEdit
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.SyncedLibrary
import dk.rohden.denz.testing.later
import dk.rohden.denz.testing.syncAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneOffset
import java.util.UUID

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
                ownerInstallId = newId(),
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
                            sets = listOf(set(firstSet, 0), set(secondSet, 1)),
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

            val context = ApplicationProvider.getApplicationContext<Context>()
            val database = tablet.fixture.database
            val installId = InstallId(tablet.fixture.dataStore, IdGenerator { newId() })
            val store = ActiveWorkoutStore(database, writer(tablet), installId, tablet.clock, tablet.fixture.scope)
            val starter =
                WorkoutStarter(
                    database,
                    store,
                    ProgramRepository(database, SyncedLibrary(tablet).exercises, Dispatchers.Default),
                    installId,
                    IdGenerator { newId() },
                    tablet.clock,
                    ScheduleZoneProvider { ZoneOffset.UTC },
                    context,
                )
            val bridge = WorkoutLoggingBridgeImpl(database, store, starter)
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
