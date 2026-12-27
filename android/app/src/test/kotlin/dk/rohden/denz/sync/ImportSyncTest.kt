package dk.rohden.denz.sync

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isTrue
import dk.rohden.denz.data.sync.isDirty
import dk.rohden.denz.portable.data.ImportReceipt
import dk.rohden.denz.portable.data.ImportResult
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.SyncedLibrary
import dk.rohden.denz.testing.accepted
import dk.rohden.denz.testing.later
import dk.rohden.denz.testing.ownExerciseFile
import dk.rohden.denz.testing.syncAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** An import on one device, on the two-device harness. */
@RunWith(RobolectricTestRunner::class)
class ImportSyncTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val serverClock = MutableClock()
    private val server = FakeSyncServer(serverClock)
    private lateinit var phoneDevice: SyncDevice
    private lateinit var tabletDevice: SyncDevice
    private lateinit var phone: SyncedLibrary
    private lateinit var tablet: SyncedLibrary

    @Before
    fun open() {
        phoneDevice = SyncDevice(folder.root.resolve("phone"), server)
        tabletDevice = SyncDevice(folder.root.resolve("tablet"), server)
        phone = SyncedLibrary(phoneDevice)
        tablet = SyncedLibrary(tabletDevice)
    }

    @After
    fun close() {
        tabletDevice.close()
        phoneDevice.close()
    }

    @Test
    fun anImportOnASignedInPhoneReachesTheTablet() =
        runTest {
            phone.seed()
            tablet.seed()
            phoneDevice.signIn()
            tabletDevice.signIn()
            syncAll(phoneDevice, tabletDevice)

            later()
            val receipt = import(phone)
            syncAll(phoneDevice, tabletDevice)

            tabletArrived(receipt)
        }

    @Test
    fun anImportMadeSignedOutAndOfflineStaysOnTheDeviceUntilSignIn() =
        runTest {
            phone.seed()
            phoneDevice.fixture.online = false

            val receipt = import(phone)
            later()
            phoneDevice.sync()

            assertThat(server.requests).isEmpty()
            assertThat(phoneDevice.fixture.authClientRequests.get() + phoneDevice.fixture.meApiRequests.get() == 0)
                .isTrue()
            assertThat(phone.library().exercises.map { it.id }).contains(receipt.rootId)
            val database = phoneDevice.fixture.database
            assertThat(checkNotNull(database.exerciseDao().findByIdIncludingDeleted(receipt.rootId)).isDirty())
                .isTrue()

            phoneDevice.fixture.online = true
            phoneDevice.signIn()
            tablet.seed()
            tabletDevice.signIn()
            syncAll(phoneDevice, tabletDevice)

            tabletArrived(receipt)
        }

    private suspend fun tabletArrived(receipt: ImportReceipt) {
        val received = tablet.exercise(receipt.rootId)
        assertThat(received.name.full).contains("Chest Press")
        assertThat(received.muscles.map { it.name }).containsExactly("Chest", "Serratus")
        assertThat(received.options.map { it.equipmentName }).containsExactly("Dumbbell")
    }

    private suspend fun import(library: SyncedLibrary): ImportReceipt {
        val file = ownExerciseFile()
        return withContext(Dispatchers.IO) {
            val plan = library.importing.planner.plan(accepted(file))
            (library.importing.writer.write(plan) as ImportResult.Saved).receipt
        }
    }

    private fun later() = later(serverClock, phoneDevice, tabletDevice)
}
