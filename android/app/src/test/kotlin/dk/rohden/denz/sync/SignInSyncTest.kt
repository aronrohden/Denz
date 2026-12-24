package dk.rohden.denz.sync

import android.app.Activity
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.auth.data.AuthException
import dk.rohden.denz.data.user.LocalDataWiper
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.sync.data.PERIODIC_SYNC_WORK
import dk.rohden.denz.sync.data.SYNC_TAG
import dk.rohden.denz.sync.data.SYNC_WORK
import dk.rohden.denz.sync.data.SyncOutcome
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.EMAIL
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.OTHER_ACCOUNT_ID
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.account
import dk.rohden.denz.testing.meResponse
import dk.rohden.denz.testing.noteId
import dk.rohden.denz.testing.noteType
import dk.rohden.denz.testing.registryWithNotes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration

/** What signing in does with the data: the real `AccountRepository` and engine, on one or two devices. */
@RunWith(RobolectricTestRunner::class)
class SignInSyncTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val serverClock = MutableClock()
    private val server = FakeSyncServer(serverClock)
    private lateinit var phone: SyncDevice
    private lateinit var tablet: SyncDevice

    // The tablet is in the United States, so its untouched units are lb and mi, not the phone's kg and km.
    @Before
    fun open() {
        phone = SyncDevice(folder.root.resolve("phone"), server)
        tablet = SyncDevice(folder.root.resolve("tablet"), server, region = "en-US")
    }

    @After
    fun close() {
        tablet.close()
        phone.close()
    }

    @Test
    fun linkingAnAccountWithoutCloudDataStartsASyncAtOnce() =
        runTest {
            phone.signIn()

            assertSyncStarted()
        }

    @Test
    fun linkingAnEmptyDeviceToAnAccountWithDataStartsASyncAtOnce() =
        runTest {
            phone.signInToCloudData()

            assertSyncStarted()
        }

    @Test
    fun choosingCloudDataStartsASyncAtOnce() =
        runTest {
            phone.fixture.localUser.setDisplayName("Local")

            phone.signInUsingCloudData()

            assertSyncStarted()
        }

    @Test
    fun usingTheDataWithAnotherAccountStartsASyncAtOnce() =
        runTest {
            phone.signIn()
            phone.fixture.localUser.setDisplayName("Aron")
            phone.signOutKeepingData()
            assertThat(unfinishedWork()).isEmpty()

            phone.signIn(OTHER_ACCOUNT_ID)

            assertSyncStarted()
        }

    @Test
    fun signingInAgainAfterTheSessionEndedStartsASyncAtOnce() =
        runTest {
            phone.signIn()
            phone.fixture.auth.silentFailure = AuthException.UiRequired()
            assertThat(phone.sync()).isEqualTo(SyncOutcome.FAILURE)
            phone.fixture.awaitState(AccountState.SignInAgain(EMAIL))
            phone.fixture.auth.silentFailure = null
            WorkManager
                .getInstance(context)
                .cancelAllWork()
                .result
                .get()

            phone.fixture.repository.signIn(Activity())
            phone.fixture.awaitState(AccountState.SignedIn(EMAIL))
            phone.fixture.drain()

            assertSyncStarted()
        }

    @Test
    fun stayingSignedOutSchedulesNothing() =
        runTest {
            phone.fixture.localUser.setDisplayName("Local")
            phone.fixture.me.answer = { meResponse(hasCloudData = true) }
            phone.fixture.repository.signIn(Activity())
            phone.fixture.repository.state
                .first { it is AccountState.Deciding }

            phone.fixture.repository.staySignedOut()

            assertThat(unfinishedWork()).isEmpty()
        }

    @Test
    fun aFirstSignInUploadsTheDataMadeWhileSignedOutAndASecondDeviceGetsIt() =
        runTest {
            phone.fixture.localUser.setDisplayName("Aron")
            phone.fixture.preferences.setWeightUnit(WeightUnit.LB)

            phone.signIn()
            sync(phone)
            tablet.signInToCloudData()
            sync(tablet)

            assertThat(serverName()).isEqualTo("Aron")
            assertThat(tablet.name()).isEqualTo("Aron")
            assertThat(units(tablet)).isEqualTo(WeightUnit.LB to DistanceUnit.KM)
        }

    @Test
    fun aNewDeviceIsUsableWithDefaultsWhileTheAccountsDataDownloads() =
        runTest {
            phoneWithCloudData()

            tablet.signInToCloudData()

            assertThat(tablet.name()).isNull()
            assertThat(units(tablet)).isEqualTo(WeightUnit.LB to DistanceUnit.MI)
            // Saving does not wait for the download.
            server.before = {
                server.before = {}
                tablet.fixture.preferences.setWeightUnit(WeightUnit.KG)
            }
            later()
            sync(tablet)

            assertThat(tablet.name()).isEqualTo("Aron")
            assertThat(units(tablet)).isEqualTo(WeightUnit.KG to DistanceUnit.KM)
        }

    @Test
    fun usingCloudDataDownloadsItAndUploadsNoneOfTheRemovedData() =
        runTest {
            phoneWithCloudData()
            tablet.fixture.localUser.setDisplayName("Removed")
            tablet.fixture.preferences.setDistanceUnit(DistanceUnit.KM)
            tablet.fixture.preferences.setDistanceUnit(DistanceUnit.MI)
            val uploads = server.pushes.size

            later()
            tablet.signInUsingCloudData()
            sync(tablet)

            assertThat(tablet.name()).isEqualTo("Aron")
            assertThat(units(tablet)).isEqualTo(WeightUnit.LB to DistanceUnit.KM)
            assertThat(server.pushes.size).isEqualTo(uploads)
            assertThat(serverName()).isEqualTo("Aron")
        }

    @Test
    fun aDelayedRemovalHoldsSyncBackAlsoAfterARestartAndUploadsNothing() =
        runTest {
            phoneWithCloudData()
            tablet.fixture.localUser.setDisplayName("Removed")
            tablet.fixture.refuseRemoval()
            val requests = server.requests.size
            val uploads = server.pushes.size

            later()
            tablet.signInUsingCloudData()

            // Linked, while the data is still stored.
            assertThat(tablet.name()).isEqualTo("Removed")
            assertSyncStarted()
            assertThat(tablet.sync()).isEqualTo(SyncOutcome.RETRY)

            // A worker that runs before the app has finished the removal.
            tablet.fixture.restart(finishStartUp = false)
            tablet.fixture.auth.cached = account()
            assertThat(tablet.sync()).isEqualTo(SyncOutcome.RETRY)
            assertThat(server.requests.size).isEqualTo(requests)
            assertThat(tablet.name()).isEqualTo("Removed")

            tablet.fixture.allowRemoval()
            tablet.fixture.finishStartUp()
            tablet.fixture.awaitStored { it[LocalDataWiper.REMOVAL_PENDING_KEY] == null }
            sync(tablet)

            assertThat(tablet.name()).isEqualTo("Aron")
            assertThat(server.pushes.size).isEqualTo(uploads)
            assertThat(serverName()).isEqualTo("Aron")
        }

    @Test
    fun changesMadeWhileSignedOutSyncAfterSigningBackIn() =
        runTest {
            phone.signIn()
            sync(phone)
            phone.signOutKeepingData()
            later()
            phone.fixture.localUser.setDisplayName("Aron")
            assertThat(server.pushes).isEmpty()

            phone.signIn()
            sync(phone)

            assertThat(serverName()).isEqualTo("Aron")
        }

    @Test
    fun anotherAccountGetsAllTheDataAndThePreviousOneNoFurtherChanges() =
        runTest {
            phone.signIn()
            phone.fixture.localUser.setDisplayName("Aron")
            phone.fixture.preferences.setWeightUnit(WeightUnit.LB)
            sync(phone)
            val previous = server.rows(ACCOUNT_ID)
            phone.signOutKeepingData()

            later()
            phone.signIn(OTHER_ACCOUNT_ID)
            sync(phone)
            later()
            phone.fixture.localUser.setDisplayName("Aron R")
            sync(phone)

            assertThat(serverName(OTHER_ACCOUNT_ID)).isEqualTo("Aron R")
            val preferences = server.row("user_preferences", accountId = OTHER_ACCOUNT_ID)
            assertThat(preferences?.fields?.get("weight_unit")?.v).isEqualTo("lb")
            assertThat(server.rows(ACCOUNT_ID)).isEqualTo(previous)
        }

    @Test
    fun twoLocalUsersThatJoinOneAccountMergePerField() =
        runTest {
            phone.fixture.localUser.setDisplayName("Aron")
            tablet.fixture.preferences.setWeightUnit(WeightUnit.KG)
            tablet.fixture.preferences.setWeightUnit(WeightUnit.LB)

            phone.signIn()
            tablet.signIn()
            later()
            sync(phone, tablet, phone)

            listOf(phone, tablet).forEach {
                assertThat(it.name()).isEqualTo("Aron")
                assertThat(units(it)?.first).isEqualTo(WeightUnit.LB)
            }
            assertThat(server.rows().map { it.type to it.id })
                .containsExactly("user_profile" to "self", "user_preferences" to "self")
        }

    @Test
    fun aRegionDefaultDoesNotOverrideAChoiceMadeOnAnotherDevice() =
        runTest {
            phone.signIn()
            phone.fixture.preferences.setDistanceUnit(DistanceUnit.MI)
            phone.fixture.preferences.setDistanceUnit(DistanceUnit.KM)
            sync(phone)
            assertThat(units(tablet)?.second).isEqualTo(DistanceUnit.MI)

            later()
            tablet.signIn()
            sync(tablet, phone)

            assertThat(units(tablet)?.second).isEqualTo(DistanceUnit.KM)
            assertThat(units(phone)?.second).isEqualTo(DistanceUnit.KM)
        }

    @Test
    fun anUntouchedDefaultItemOfTwoDevicesIsNotUploadedAndShownOnce() =
        runTest {
            withDefaultNote()

            sync(phone, tablet, phone)

            assertThat(server.pushes).isEmpty()
            listOf(phone, tablet).forEach { assertThat(liveNotes(it)).isEqualTo(1) }
        }

    @Test
    fun aChangedDefaultItemSyncsUnderTheSameIdentity() =
        runTest {
            withDefaultNote()
            later()
            val note = checkNotNull(phone.note(1))
            val title = note.fields.getValue("title").copy(v = "Mine", t = phone.clock.millis())
            phone.store.update(noteType, note.copy(localRevision = 2, fields = note.fields + ("title" to title)))

            sync(phone, tablet)

            assertThat(
                tablet
                    .note(1)
                    ?.fields
                    ?.get("title")
                    ?.v,
            ).isEqualTo("Mine")
            assertThat(liveNotes(tablet)).isEqualTo(1)
        }

    @Test
    fun aDeletedDefaultItemIsDeletedOnADeviceThatStillHasItUntouched() =
        runTest {
            withDefaultNote()
            later()
            val note = checkNotNull(phone.note(1))
            phone.store.update(noteType, note.copy(localRevision = 2, deletedAt = phone.clock.millis()))
            later()
            sync(phone)

            sync(tablet, phone)

            assertThat(tablet.note(1)?.deletedAt).isNotNull()
            assertThat(tablet.note(1)?.isDirty).isEqualTo(false)
            assertThat(phone.note(1)?.deletedAt).isNotNull()
            assertThat(server.row("test_note", noteId(1))?.deletedAt).isNotNull()
        }

    // Both devices have the default item before either has synced, as after seeding.
    private suspend fun withDefaultNote() {
        listOf(phone, tablet).forEach {
            it.createNoteTable()
            it.registry = registryWithNotes
            it.addDefaultNote(1)
            it.signIn()
        }
    }

    private fun liveNotes(device: SyncDevice): Int =
        device.fixture.database.openHelper.writableDatabase
            .query("SELECT COUNT(*) FROM test_note WHERE deleted_at IS NULL")
            .use { cursor ->
                cursor.moveToFirst()
                cursor.getInt(0)
            }

    // The account then holds the name "Aron", lb and km.
    private suspend fun phoneWithCloudData() {
        phone.fixture.localUser.setDisplayName("Aron")
        phone.fixture.preferences.setWeightUnit(WeightUnit.LB)
        phone.signIn()
        phone.fixture.preferences.setDistanceUnit(DistanceUnit.MI)
        phone.fixture.preferences.setDistanceUnit(DistanceUnit.KM)
        sync(phone)
    }

    // A device without local data takes the account's without a question.
    private suspend fun SyncDevice.signInToCloudData() {
        fixture.me.answer = { meResponse(hasCloudData = true) }
        fixture.repository.signIn(Activity())
        fixture.awaitState(AccountState.SignedIn(EMAIL))
    }

    private suspend fun unfinishedWork(): List<WorkInfo> =
        WorkManager
            .getInstance(context)
            .getWorkInfosByTagFlow(SYNC_TAG)
            .first()
            .filterNot { it.state.isFinished }

    private suspend fun assertSyncStarted() {
        listOf(SYNC_WORK, PERIODIC_SYNC_WORK).forEach { name ->
            val queued =
                WorkManager
                    .getInstance(context)
                    .getWorkInfosForUniqueWorkFlow(name)
                    .first { infos -> infos.any { it.state == WorkInfo.State.ENQUEUED } }
                    .single { it.state == WorkInfo.State.ENQUEUED }
            assertThat(queued.initialDelayMillis, name = name).isEqualTo(0L)
        }
    }

    private fun serverName(accountId: String = ACCOUNT_ID): Any? =
        server
            .row("user_profile", accountId = accountId)
            ?.fields
            ?.get("display_name")
            ?.v

    private fun later() {
        listOf(phone.clock, tablet.clock, serverClock).forEach { it.advance(Duration.ofSeconds(10)) }
    }

    private suspend fun sync(vararg devices: SyncDevice) {
        devices.forEach { assertThat(it.sync()).isEqualTo(SyncOutcome.SUCCESS) }
    }

    private suspend fun units(device: SyncDevice): Pair<WeightUnit, DistanceUnit>? =
        device.fixture
            .userData()
            .second
            ?.let { it.weightUnit to it.distanceUnit }
}
