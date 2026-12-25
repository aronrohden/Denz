package dk.rohden.denz.account.data

import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.cash.turbine.test
import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotEmpty
import assertk.assertions.isNull
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.sync.data.SHORT_DEBOUNCE
import dk.rohden.denz.sync.data.SyncError
import dk.rohden.denz.sync.data.SyncOutcome
import dk.rohden.denz.sync.data.SyncSchedulingHarness
import dk.rohden.denz.sync.data.SyncStatus
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.OTHER_ACCOUNT_ID
import dk.rohden.denz.testing.workTaskExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.junit.Test
import java.io.IOException

/** Starting a deletion, and that nothing syncs from then on. */
class AccountDeletionStartTest : SyncSchedulingHarness() {
    private val deletion
        get() =
            AccountDeletionRepository(
                context,
                phone.fixture.dataStore,
                phone.fixture.repository,
                scheduler,
                phone.fixture.network,
                phone.fixture.scope,
            )

    override fun taskExecutor() = workTaskExecutor

    @Test
    fun startingRecordsTheDeletionCancelsSyncAndQueuesTheDeletionWork() =
        test {
            signedInAndSynced()
            scheduler.syncNow()
            assertThat(allSyncWork().filterNot { it.state.isFinished }).isNotEmpty()

            deletion.start(LocalDataChoice.Remove, ACCOUNT_ID)

            val stored = phone.fixture.stored()
            assertThat(stored[AccountLinkStore.PENDING_DELETION_KEY]).isEqualTo("remove")
            assertThat(stored[PENDING_DELETION_STAGE_KEY]).isEqualTo("cloud")
            assertThat(stored[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(allSyncWork().filterNot { it.state.isFinished }).isEmpty()
            val work = queued(ACCOUNT_DELETION_WORK)
            assertThat(work.constraints.requiredNetworkType).isEqualTo(NetworkType.CONNECTED)
            assertThat(phone.fixture.repository.state.value).isEqualTo(AccountState.Deleting())
        }

    @Test
    fun startingAgainKeepsTheQueuedDeletionWork() =
        test {
            signedInAndSynced()
            deletion.start(LocalDataChoice.Keep, ACCOUNT_ID)
            val first = queued(ACCOUNT_DELETION_WORK).id

            deletion.start(LocalDataChoice.Remove, ACCOUNT_ID)

            assertThat(queued(ACCOUNT_DELETION_WORK).id).isEqualTo(first)
            assertThat(phone.fixture.stored()[AccountLinkStore.PENDING_DELETION_KEY]).isEqualTo("keep")
        }

    @Test
    fun aDeletionForAnAccountThatIsNoLongerLinkedStartsNothing() =
        test {
            signedInAndSynced()

            deletion.start(LocalDataChoice.Remove, OTHER_ACCOUNT_ID)

            assertThat(phone.fixture.stored()[AccountLinkStore.PENDING_DELETION_KEY]).isNull()
            assertThat(phone.fixture.stored()[PENDING_DELETION_STAGE_KEY]).isNull()
            assertThat(works(ACCOUNT_DELETION_WORK)).isEmpty()
            assertThat(phone.fixture.repository.state.value).isInstanceOf(AccountState.SignedIn::class)
        }

    @Test
    fun aDeletionThatCannotBeRecordedStartsNothing() =
        test {
            signedInAndSynced()
            scheduler.syncNow()
            val syncWork = allSyncWork().map { it.id to it.state }
            phone.fixture.dataStore.failWrites = true

            assertFailure { deletion.start(LocalDataChoice.Keep, ACCOUNT_ID) }.isInstanceOf(IOException::class)

            assertThat(phone.fixture.stored()[AccountLinkStore.PENDING_DELETION_KEY]).isNull()
            assertThat(works(ACCOUNT_DELETION_WORK)).isEmpty()
            assertThat(allSyncWork().map { it.id to it.state }).isEqualTo(syncWork)
            assertThat(phone.fixture.repository.state.value).isInstanceOf(AccountState.SignedIn::class)
        }

    @Test
    fun aNameChangedWhileDeletingIsSavedAndNeverUploaded() =
        test {
            signedInAndSynced()
            tablet.signIn()
            deletion.start(LocalDataChoice.Keep, ACCOUNT_ID)
            triggers().start()
            phone.fixture.drain()
            server.requests.clear()

            later()
            phone.fixture.localUser.setDisplayName("Aron")
            delay(SHORT_DEBOUNCE * 2)

            assertThat(allSyncWork().filterNot { it.state.isFinished }).isEmpty()
            assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)
            assertThat(server.requests).isEmpty()
            assertThat(phone.name()).isEqualTo("Aron")
            assertThat(dirtyRows().map { it.type }).containsExactly("user_profile")
            assertThat(tablet.sync()).isEqualTo(SyncOutcome.SUCCESS)
            assertThat(tablet.name()).isNull()
        }

    @Test
    fun anAppStartWithAPendingDeletionQueuesNoSync() =
        test {
            signedInAndSynced()
            deletion.start(LocalDataChoice.Keep, ACCOUNT_ID)
            server.requests.clear()

            // A new WorkManager, so that only what this start queues is there.
            phone.fixture.restart()
            triggers().start()
            phone.fixture.drain()
            delay(SHORT_DEBOUNCE * 2)

            assertThat(
                phone.fixture.repository.state
                    .first { it != AccountState.Loading },
            ).isEqualTo(AccountState.Deleting())
            assertThat(WorkManager.getInstance(context).getWorkInfosByTagFlow("sync").first())
                .isEqualTo(emptyList<WorkInfo>())
            assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)
            assertThat(server.requests).isEmpty()
        }

    @Test
    fun aRunningSyncStopsBeforeItsNextBatchWhenADeletionStarts() =
        test {
            signedInAndSynced()
            tablet.signIn()
            later()
            tablet.fixture.preferences.setWeightUnit(WeightUnit.LB)
            assertThat(tablet.sync()).isEqualTo(SyncOutcome.SUCCESS)
            phone.fixture.localUser.setDisplayName("Aron")
            server.requests.clear()
            server.before = { request -> if (request.pushed != null) deletion.start(LocalDataChoice.Keep, ACCOUNT_ID) }

            assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)

            // The push that was under way, and nothing after it: no pull, and its answer is not stored.
            assertThat(server.requests.map { it.pushed != null }).containsExactly(true)
            assertThat(dirtyRows().map { it.type }).containsExactly("user_profile")
            assertThat(
                phone.fixture
                    .userData()
                    .second
                    ?.weightUnit,
            ).isEqualTo(WeightUnit.KG)
        }

    @Test
    fun theSyncStatusAndTheAttentionDotAreHiddenWhileDeleting() =
        test {
            signedInAndSynced()
            // An error, so that there is a status and a dot to hide.
            phone.fixture.repository.sessionRefused(ACCOUNT_ID)
            val statuses = phone.statuses()

            statuses.status.test {
                var shown = awaitItem()
                while (shown != SyncStatus.Error(SyncError.SessionEnded)) shown = awaitItem()
                statuses.attention.first { it }

                deletion.start(LocalDataChoice.Keep, ACCOUNT_ID)

                while (shown != SyncStatus.Hidden) shown = awaitItem()
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            // The dot keeps its last value while nothing collects it, then follows.
            statuses.attention.first { !it }
        }
}
