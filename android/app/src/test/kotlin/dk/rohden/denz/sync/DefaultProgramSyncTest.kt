package dk.rohden.denz.sync

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.auth.data.LocalDataDetector
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.SyncedLibrary
import dk.rohden.denz.testing.demoBundle
import dk.rohden.denz.testing.later
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.syncAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Default programs on two devices, and what they mean for signing in. */
@RunWith(RobolectricTestRunner::class)
class DefaultProgramSyncTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val serverClock = MutableClock()
    private val server = FakeSyncServer(serverClock)
    private lateinit var phone: SyncDevice
    private lateinit var tablet: SyncDevice

    @Before
    fun open() {
        phone = SyncDevice(folder.root.resolve("phone"), server)
        tablet = SyncDevice(folder.root.resolve("tablet"), server)
    }

    @After
    fun close() {
        tablet.close()
        phone.close()
    }

    @Test
    fun devicesSeededOfflineEndWithOneDemoProgramAndUploadNothing() =
        runTest {
            val libraries = listOf(SyncedLibrary(phone), SyncedLibrary(tablet))
            libraries[0].seed(demoBundle())
            later(serverClock)
            libraries[1].seed(demoBundle())
            phone.signIn()
            tablet.signIn()

            syncAll(phone, tablet, phone)

            assertThat(server.pushes).isEmpty()
            libraries.forEach { assertThat(it.defaultKeys("program")).containsExactly("program.demo") }
        }

    @Test
    fun defaultProgramsAreNoLocalDataUntilOneIsDeleted() =
        runTest {
            SyncedLibrary(phone).seed(demoBundle())
            val database = phone.fixture.database
            val detector = LocalDataDetector(database, Dispatchers.IO)

            assertThat(detector.hasLocalData()).isFalse()

            database.openHelper.writableDatabase.execSQL("UPDATE program_set SET deleted_at = 1")
            assertThat(detector.hasLocalData()).isTrue()
        }

    @Test
    fun aProgramOfTheUsersOwnIsLocalData() =
        runTest {
            SyncedLibrary(phone).seed(demoBundle())
            phone.fixture.database
                .programDao()
                .insert(programRow("own", "Mine"))

            assertThat(LocalDataDetector(phone.fixture.database, Dispatchers.IO).hasLocalData()).isTrue()
        }
}
