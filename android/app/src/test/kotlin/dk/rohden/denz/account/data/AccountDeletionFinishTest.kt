package dk.rohden.denz.account.data

import androidx.datastore.preferences.core.Preferences
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.user.LocalDataWiper
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.sync.data.SyncOutcome
import dk.rohden.denz.sync.data.SyncRejectionEntity
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.FakeDeletionApi
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.OTHER_ACCOUNT_ID
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.account
import dk.rohden.denz.testing.deletion
import dk.rohden.denz.testing.deletionResponse
import dk.rohden.denz.testing.meResponse
import dk.rohden.denz.testing.runDeletionWorker
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

private const val DELETION_WORK = "account-deletion"

/** What a confirmed deletion leaves on the device, also when the process dies on the way there. */
@RunWith(RobolectricTestRunner::class)
class AccountDeletionFinishTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = FakeSyncServer(MutableClock())
    private val api = FakeDeletionApi()
    private val devices = mutableListOf<SyncDevice>()
    private lateinit var device: SyncDevice
    private val fixture get() = device.fixture

    @Before
    fun open() {
        device = newDevice()
    }

    @After
    fun close() {
        devices.forEach { it.close() }
    }

    @Test
    fun keepingLeavesASignedOutUserWithUnchangedDataThatCountsAsNeverUploaded() =
        test {
            startDeletion(LocalDataChoice.Keep)
            val kept = fixture.userData()
            fixture.database.syncStateDao().reject(SyncRejectionEntity("user_profile", "self", 1, "invalid", "v", 1))

            fixture.runDeletionWorker(api)

            assertSignedOut()
            assertThat(fixture.userData()).isEqualTo(kept)
            assertThat(fixture.database.syncStateDao().find()).isNull()
            assertThat(fixture.database.syncStateDao().rejections()).isEmpty()
            assertThat(fixture.auth.cached).isNull()
            assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.AccountDeleted)
        }

    @Test
    fun aLaterSignInWithAnotherAccountAsksAndThenUploadsAllKeptData() =
        test {
            startDeletion(LocalDataChoice.Keep)
            fixture.runDeletionWorker(api)
            assertSignedOut()
            server.requests.clear()

            fixture.auth.account = account(OTHER_ACCOUNT_ID)
            fixture.me.answer = { meResponse(OTHER_ACCOUNT_ID) }
            fixture.repository.signIn(fixture.activity)
            fixture.awaitState(AccountState.Deciding(AccountState.Prompt.UseOtherAccountData))
            assertThat(server.requests).isEmpty()
            fixture.repository.useWithThisAccount()
            fixture.repository.state.first { it is AccountState.SignedIn }
            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(
                server
                    .row("user_profile", accountId = OTHER_ACCOUNT_ID)
                    ?.fields
                    ?.get("display_name")
                    ?.v,
            ).isEqualTo("Aron")
            assertThat(
                server
                    .row("user_preferences", accountId = OTHER_ACCOUNT_ID)
                    ?.fields
                    ?.get("weight_unit")
                    ?.v,
            ).isEqualTo("lb")
            assertThat(device.store.dirtyRows(SyncRegistry().types).first()).isEmpty()
        }

    @Test
    fun removingLeavesAFreshLocalUserAndTheTheme() =
        test {
            startDeletion(LocalDataChoice.Remove)

            fixture.runDeletionWorker(api)

            assertSignedOut()
            assertFreshUser()
        }

    @Test
    fun aRepeatedFinishDoesNotRemoveWhatWasStoredAfterTheRemoval() =
        test {
            startDeletion(LocalDataChoice.Remove)
            var refused = false
            // The write after the removal, the one that unlinks, fails once.
            fixture.dataStore.beforeWrite = { stored ->
                val removed = device.name() == null && stored[LocalDataWiper.REMOVAL_PENDING_KEY] == null
                if (removed && !refused) {
                    refused = true
                    throw IOException("refused")
                }
            }
            fixture.runDeletionWorker(api)
            assertThat(refused).isTrue()
            assertThat(fixture.stored()[PENDING_DELETION_STAGE_KEY]).isEqualTo("local")
            fixture.localUser.setDisplayName("Newer")

            fixture.runDeletionWorker(api)

            assertSignedOut()
            assertThat(device.name()).isEqualTo("Newer")
        }

    @Test
    fun nothingIsRemovedBeforeTheCloudHasConfirmed() =
        test {
            startDeletion(LocalDataChoice.Remove)
            val before = fixture.userData()
            api.answer = { deletionResponse("inProgress") }

            fixture.runDeletionWorker(api)
            fixture.restart()

            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(fixture.stored()[PENDING_DELETION_STAGE_KEY]).isEqualTo("cloud")
        }

    @Test
    fun theDeletedMessageIsShownAtTheNextStartUntilItIsHandled() =
        test {
            startDeletion(LocalDataChoice.Keep)
            fixture.runDeletionWorker(api)

            fixture.restart()

            val message = fixture.repository.message.first { it != null }!!
            assertThat(message.kind).isEqualTo(AccountState.MessageKind.AccountDeleted)
            fixture.repository.messageHandled(message.id)
            fixture.awaitStored { it[AccountLinkStore.DELETED_MESSAGE_PENDING_KEY] == null }
            fixture.restart()
            assertThat(fixture.repository.message.value).isNull()
        }

    @Test
    fun aDeathBeforeTheWorkWasQueuedQueuesItAtTheNextStart() =
        test {
            startDeletion(LocalDataChoice.Keep)

            // The restarted WorkManager is empty, as if nothing had been queued.
            fixture.restart()

            awaitQueued()
            assertThat(fixture.repository.state.value).isEqualTo(AccountState.Deleting())
            fixture.runDeletionWorker(api)
            assertSignedOut()
        }

    @Test
    fun aDeathWhileTheCloudIsDeletingCompletesAfterTheNextStart() =
        test {
            startDeletion(LocalDataChoice.Remove)
            val reached = CompletableDeferred<Unit>()
            api.answer = {
                reached.complete(Unit)
                awaitCancellation()
            }

            dieAt(reached)
            fixture.restart()

            awaitQueued()
            assertThat(device.name()).isEqualTo("Aron")
            api.answer = { deletionResponse() }
            fixture.runDeletionWorker(api)
            assertSignedOut()
            assertFreshUser()
        }

    @Test
    fun aDeathBetweenTheConfirmationAndItsRecordAsksTheCloudAgain() =
        test {
            startDeletion(LocalDataChoice.Remove)
            val reached = CompletableDeferred<Unit>()
            api.answer = {
                fixture.dataStore.beforeWrite = { hang(reached) }
                deletionResponse()
            }

            dieAt(reached)
            fixture.restart()

            assertThat(fixture.stored()[PENDING_DELETION_STAGE_KEY]).isEqualTo("cloud")
            assertThat(device.name()).isEqualTo("Aron")
            api.answer = { deletionResponse() }
            fixture.runDeletionWorker(api)
            assertThat(api.requests.size).isEqualTo(2)
            assertSignedOut()
            assertFreshUser()
        }

    @Test
    fun aDeathRightAfterTheConfirmationWasRecordedFinishesDuringTheNextStart() =
        test {
            for (choice in LocalDataChoice.entries) {
                device = newDevice()
                startDeletion(choice)
                val reached = CompletableDeferred<Unit>()
                fixture.dataStore.afterWrite = { stored: Preferences ->
                    if (stored[PENDING_DELETION_STAGE_KEY] == "local") hang(reached)
                }

                dieAt(reached)
                fixture.restart()

                assertFinished(choice)
            }
        }

    @Test
    fun aDeathBeforeAnyWriteOfTheLocalStageFinishesAfterTheNextStart() =
        test {
            for (choice in LocalDataChoice.entries) {
                var writes = 0
                do {
                    writes++
                    device = newDevice()
                    startDeletion(choice)
                    api.answer = { deletionResponse() }
                    val reached = CompletableDeferred<Unit>()
                    var localStageWrites = 0
                    fixture.dataStore.beforeWrite = { stored ->
                        if (stored[PENDING_DELETION_STAGE_KEY] != "cloud" && ++localStageWrites == writes) {
                            hang(reached)
                        }
                    }
                    // Past the final write the stored stage is gone, so later writes still count.
                    val died = dieAt(reached)
                    if (died) {
                        fixture.restart()
                        assertFinished(choice)
                    }
                } while (died)
                // Remove: the removal record, its end and the unlink. Keep: the unlink. Both: the token record.
                assertThat(writes).isGreaterThan(if (choice == LocalDataChoice.Remove) 4 else 2)
            }
        }

    @Test
    fun aLocalRemovalInterruptedByProcessDeathCompletesDuringTheNextStart() =
        test {
            startDeletion(LocalDataChoice.Remove)
            fixture.refuseRemoval()
            val reached = CompletableDeferred<Unit>()
            launch {
                fixture.wiper.removalDelayed.first { it }
                assertThat(fixture.stored()[LocalDataWiper.REMOVAL_PENDING_KEY]).isEqualTo(true)
                reached.complete(Unit)
            }

            assertThat(dieAt(reached)).isTrue()
            fixture.allowRemoval()
            fixture.restart()

            assertFinished(LocalDataChoice.Remove)
        }

    @Test
    fun aDeathBeforeTheSignOutOfTheSignInComponentRemovesTheAccountLater() =
        test {
            startDeletion(LocalDataChoice.Keep)
            val gate = CompletableDeferred<Unit>()
            fixture.auth.signOutGate = gate
            val reached = CompletableDeferred<Unit>()
            launch {
                fixture.awaitStored { it[AccountLinkStore.PENDING_DELETION_KEY] == null }
                reached.complete(Unit)
            }

            assertThat(dieAt(reached)).isTrue()
            fixture.auth.signOutGate = null
            fixture.restart()

            assertSignedOut()
            fixture.repository.profileShown().join()
            assertThat(fixture.auth.cached).isNull()
        }

    private fun newDevice(): SyncDevice = SyncDevice(folder.newFolder(), server).also { devices += it }

    /** Signed in and synced with a name and a changed unit, then a deletion under way. */
    private suspend fun startDeletion(choice: LocalDataChoice) {
        fixture.storeUserData()
        device.signIn()
        assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)
        fixture.deletion().start(choice, ACCOUNT_ID)
    }

    /** Runs the worker until [reached] and kills the process there; false when the run ended before that. */
    private suspend fun dieAt(reached: CompletableDeferred<Unit>): Boolean =
        coroutineScope {
            val run = async { fixture.runDeletionWorker(api) }
            val died =
                select {
                    reached.onAwait { true }
                    run.onAwait { false }
                }
            if (died) {
                fixture.kill()
                run.cancelAndJoin()
            }
            died
        }

    private suspend fun hang(reached: CompletableDeferred<Unit>): Nothing {
        reached.complete(Unit)
        awaitCancellation()
    }

    private suspend fun awaitQueued() {
        WorkManager
            .getInstance(ApplicationProvider.getApplicationContext())
            .getWorkInfosForUniqueWorkFlow(DELETION_WORK)
            .first { work -> work.map { it.state } == listOf(WorkInfo.State.ENQUEUED) }
    }

    private suspend fun assertSignedOut() {
        fixture.awaitState(AccountState.SignedOut)
        val stored = fixture.stored()
        assertThat(stored[AccountLinkStore.PENDING_DELETION_KEY]).isNull()
        assertThat(stored[PENDING_DELETION_STAGE_KEY]).isNull()
        assertThat(stored[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
        assertThat(stored[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
    }

    private suspend fun assertFinished(choice: LocalDataChoice) {
        assertSignedOut()
        if (choice == LocalDataChoice.Remove) {
            assertFreshUser()
        } else {
            assertThat(device.name()).isEqualTo("Aron")
            assertThat(fixture.database.syncStateDao().find()).isNull()
        }
    }

    private suspend fun assertFreshUser() {
        val (user, preferences) = fixture.userData()
        assertThat(user?.displayName).isNull()
        assertThat(preferences?.weightUnit).isEqualTo(WeightUnit.KG)
        assertThat(fixture.database.syncStateDao().find()).isNull()
        assertThat(
            fixture.device
                .observe()
                .first()
                .theme,
        ).isEqualTo(ThemePreference.DARK)
    }

    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking { withTimeout(60.seconds) { block() } }
}
