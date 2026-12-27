package dk.rohden.denz.sync

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.data.gym.GymOverview
import dk.rohden.denz.data.gym.GymRepository
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.SyncedLibrary
import dk.rohden.denz.testing.gymRow
import dk.rohden.denz.testing.later
import dk.rohden.denz.testing.syncAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class GymSyncTest {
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

    private suspend fun SyncDevice.gyms(): List<GymOverview> {
        val database = fixture.database
        val users = LocalUserRepository(database, clock, IdGenerator { UUID.randomUUID().toString() })
        val preferences = UserPreferencesRepository(database, users, clock)
        val queue = LocalUserWriteQueue(CoroutineScope(Dispatchers.Unconfined))
        return GymRepository(database, preferences, queue, clock).observe().first()
    }

    private suspend fun SyncDevice.storedChoice() =
        fixture.database
            .userPreferencesDao()
            .findLive()
            ?.defaultGymId

    @Test
    fun aDefaultDeletedOnAnotherDeviceGivesTheOldestRemainingGym() =
        runTest {
            SyncedLibrary(phone).seed()
            phone.signIn()
            tablet.signIn()
            later(serverClock, phone, tablet)
            phone.fixture.database
                .gymDao()
                .insert(listOf(gymRow("home", "Home", createdAt = phone.clock.instant())))
            val dao = phone.fixture.database.userPreferencesDao()
            val preferences = checkNotNull(dao.findLive())
            dao.update(
                preferences.copy(
                    defaultGymId = "home",
                    defaultGymIdChangedAt = phone.clock.instant(),
                    localRevision = preferences.localRevision + 1,
                ),
            )
            syncAll(phone, tablet)
            assertThat(tablet.storedChoice()).isEqualTo("home")
            assertThat(tablet.gyms().single { it.isDefault }.name).isEqualTo("Home")
            later(serverClock, phone, tablet)

            tablet.fixture.database.openHelper.writableDatabase.execSQL(
                "UPDATE gym SET deleted_at = ${tablet.clock.millis()}, local_revision = local_revision + 1 " +
                    "WHERE id = 'home'",
            )
            later(serverClock, phone, tablet)
            syncAll(tablet, phone)

            assertThat(phone.gyms().map { it.name to it.isDefault }).containsExactly("My gym" to true)
            assertThat(phone.storedChoice()).isEqualTo("home")
        }
}
