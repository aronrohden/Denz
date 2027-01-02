package dk.rohden.denz.sync

import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.progress.ProgressData
import dk.rohden.denz.data.progress.ProgressRepository
import dk.rohden.denz.data.progress.WorkoutAggregateStore
import dk.rohden.denz.data.schedule.DayTicker
import dk.rohden.denz.data.schedule.ScheduleResumeEvents
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.data.workout.NoBodyweight
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.workout.EditValues
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.testing.LoggedExercise
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.SyncedLibrary
import dk.rohden.denz.testing.WorkoutLog
import dk.rohden.denz.testing.later
import dk.rohden.denz.testing.loggedWorkout
import dk.rohden.denz.testing.syncAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.DayOfWeek
import java.time.ZoneOffset
import java.util.UUID

private fun newId() = UUID.randomUUID().toString()

/** Each device works out its own progress from the synced logs; none of it is uploaded. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
internal class ProgressSyncTest : TwoDeviceSyncFixture() {
    private val squat = newId()
    private val scope = CoroutineScope(SupervisorJob())

    @Before
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun stop() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    private fun progress(device: SyncDevice) =
        ProgressRepository(
            WorkoutAggregateStore(device.fixture.database.progressSetReader(), scope, Dispatchers.Default),
            SyncedLibrary(device).exercises,
            NoBodyweight(),
            DayTicker(
                ApplicationProvider.getApplicationContext(),
                device.clock,
                Dispatchers.Default,
                ScheduleZoneProvider { ZoneOffset.UTC },
                ScheduleResumeEvents { {} },
            ),
            Dispatchers.Default,
        ).observe(flowOf(DayOfWeek.MONDAY))

    private fun log(device: SyncDevice) = WorkoutLog(device.fixture.database, device.fixture.queue, device.clock)

    private fun workout(
        device: SyncDevice,
        id: String,
        kilograms: Double,
    ) = loggedWorkout(
        id,
        device.clock.instant(),
        LoggedExercise(squat, listOf(SetValues(5, kilograms)), WeightConvention.Known.TOTAL_INCL_BAR),
        zoneId = "UTC",
    )

    // Ids are UUIDs on the wire.
    private suspend fun store(kilograms: Double): String {
        val workout = workout(phone, newId(), kilograms)
        val entries =
            workout.exercises.map { entry ->
                entry.copy(id = newId(), blockId = null, sets = entry.sets.map { it.copy(id = newId()) })
            }
        log(phone).store(workout.copy(ownerInstallId = newId(), exercises = entries, currentExerciseId = null))
        return workout.id
    }

    private suspend fun seedBoth() {
        val phoneLibrary = SyncedLibrary(phone)
        phoneLibrary.seed()
        SyncedLibrary(tablet).seed()
        signInBoth()
        phoneLibrary.exercises.saveMovement(
            squat,
            "Barbell Squat",
            NewExercise(muscleIds = listOf(defaultId("quads"))),
        )
        phoneLibrary.await()
        later(serverClock, phone, tablet)
    }

    private fun ProgressData.volume() = weekMuscles.muscles.sumOf { it.volumeKg }

    private suspend fun ReceiveTurbine<ProgressData>.awaitVolume(kilograms: Double): ProgressData {
        var shown = awaitItem()
        while (shown.volume() != kilograms) shown = awaitItem()
        return shown
    }

    @Test
    fun aWorkoutThatArrivesBySyncIsShownAndNoProgressValueIsUploaded() =
        runTest {
            seedBoth()
            store(100.0)
            syncAll(phone, tablet)

            progress(tablet).test {
                awaitVolume(500.0)
                later(serverClock, phone, tablet)
                val pushesBefore = server.pushes.size

                store(120.0)
                syncAll(phone, tablet)

                awaitVolume(1100.0)
                syncAll(tablet, phone)
                val uploaded = server.pushes.drop(pushesBefore).flatten()
                assertThat(uploaded.map { it.type }.distinct())
                    .containsExactlyInAnyOrder("workout_log", "workout_exercise", "workout_set")
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun anOlderFieldEditMergedIntoALaterEditedRowIsReadAgain() =
        runTest {
            seedBoth()
            val id = store(100.0)
            syncAll(phone, tablet)
            val setId =
                phone.fixture.database
                    .workoutDao()
                    .findIncludingDeleted(id)!!
                    .sets
                    .single()
                    .id

            suspend fun updateTimes() =
                tablet.fixture.database
                    .workoutDao()
                    .findIncludingDeleted(id)!!
                    .let { rows -> rows.log.updatedAt to rows.sets.single().updatedAt }

            later(serverClock, phone, tablet)
            log(phone).edit(id, EditValues(setId, SetValues(5, 120.0)))
            later(serverClock, phone, tablet)
            log(tablet).edit(id, EditValues(setId, SetValues(8, 100.0)))

            progress(tablet).test {
                awaitVolume(800.0)
                val before = updateTimes()

                syncAll(phone, tablet)

                awaitVolume(960.0)
                assertThat(updateTimes()).isEqualTo(before)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun signedOutAndSignedInWithoutANetworkShowTheSame() =
        runTest {
            val library = SyncedLibrary(phone)
            library.seed()
            library.exercises.saveMovement(
                squat,
                "Barbell Squat",
                NewExercise(muscleIds = listOf(defaultId("quads"))),
            )
            library.await()
            store(100.0)
            val signedOut = progress(phone).first()

            phone.signIn()
            phone.fixture.network.online = false
            phone.apis =
                dk.rohden.denz.sync.data
                    .SyncApiFactory { throw IOException("offline") }

            assertThat(progress(phone).first()).isEqualTo(signedOut)
            assertThat(signedOut.volume()).isEqualTo(500.0)
        }
}
