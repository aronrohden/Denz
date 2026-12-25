package dk.rohden.denz.account.data

import androidx.work.WorkInfo
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import assertk.assertions.isNull
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.sync.data.SyncOutcome
import dk.rohden.denz.sync.data.SyncSchedulingHarness
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.EMAIL
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.deletion
import dk.rohden.denz.testing.workTaskExecutor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.junit.Test
import java.io.IOException

/** A device that is still signed in to an account that was deleted elsewhere. */
class AccountGoneTest : SyncSchedulingHarness() {
    override fun taskExecutor() = workTaskExecutor

    @Test
    fun theSecondDeviceSignsOutKeepsItsDataAndUploadsNothing() =
        test {
            bothSignedIn()
            server.deleteAccount()
            later()
            tablet.fixture.localUser.setDisplayName("Aron")
            tablet.fixture.preferences.setWeightUnit(WeightUnit.LB)
            val data = tablet.fixture.userData()

            assertThat(tablet.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertSignedOutKeeping(tablet, data)
            assertThat(tablet.fixture.auth.cached).isNull()
            assertThat(
                tablet.fixture.database
                    .syncStateDao()
                    .find(),
            ).isNull()
            assertThat(server.rows()).isEmpty()
            server.requests.clear()
            tablet.fixture.localUser.setDisplayName("Later")
            assertThat(tablet.sync()).isEqualTo(SyncOutcome.SUCCESS)
            assertThat(server.requests).isEmpty()

            tablet.fixture.repository.messageHandled(
                checkNotNull(tablet.fixture.repository.message.value).id,
            )
            tablet.fixture.awaitStored { it[AccountLinkStore.ELSEWHERE_MESSAGE_PENDING_KEY] == null }
        }

    @Test
    fun aDeviceWithNothingToSendLearnsItFromThePull() =
        test {
            bothSignedIn()
            server.deleteAccount()

            assertThat(tablet.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(server.requests.map { it.pushed }).isEqualTo(listOf(null))
            assertThat(tablet.fixture.repository.state.value).isEqualTo(AccountState.SignedOut)
        }

    @Test
    fun anOfflineDeviceKeepsWorkingAndSignsOutOnlyOnceItReachesTheBackend() =
        test {
            bothSignedIn()
            server.deleteAccount()
            server.before = { throw IOException("offline") }
            later()
            tablet.fixture.localUser.setDisplayName("Aron")

            assertThat(tablet.sync()).isEqualTo(SyncOutcome.RETRY)

            assertThat(tablet.fixture.repository.state.value).isEqualTo(AccountState.SignedIn(EMAIL))
            assertThat(tablet.fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(tablet.name()).isEqualTo("Aron")
            val data = tablet.fixture.userData()

            server.before = {}
            assertThat(tablet.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertSignedOutKeeping(tablet, data)
        }

    @Test
    fun theSyncWorkerThatLearnsItIsCancelledAndTheSignOutStillFinishes() =
        test {
            signedInAndSynced()
            server.deleteAccount()
            scheduler.onSignedIn()
            val running = queued().id

            driver.setAllConstraintsMet(running)

            assertThat(awaitWork(running) { it.state.isFinished }.state).isEqualTo(WorkInfo.State.CANCELLED)
            phone.fixture.repository.state
                .first { it == AccountState.SignedOut }
            assertThat(allSyncWork()).isNotEmpty()
            assertThat(allSyncWork().filterNot { it.state.isFinished }).isEmpty()
            assertThat(phone.fixture.stored()[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(phone.fixture.stored()[PENDING_DELETION_STAGE_KEY]).isNull()
        }

    @Test
    fun aSignOutInterruptedByProcessDeathFinishesAtTheNextStart() =
        test {
            bothSignedIn()
            later()
            tablet.fixture.localUser.setDisplayName("Aron")
            val data = tablet.fixture.userData()
            server.deleteAccount()
            val recorded = CompletableDeferred<Unit>()
            tablet.fixture.dataStore.afterWrite = { stored ->
                if (stored[PENDING_DELETION_STAGE_KEY] == LOCAL_STAGE) {
                    recorded.complete(Unit)
                    awaitCancellation()
                }
            }
            val run = launch { tablet.sync() }
            recorded.await()
            assertThat(tablet.fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)

            tablet.fixture.restart()
            run.join()

            assertSignedOutKeeping(tablet, data)
        }

    @Test
    fun signingInAgainToADeletedAccountEndsSignedOutAtTheNextSync() =
        test {
            bothSignedIn()
            server.deleteAccount()
            tablet.fixture.repository.sessionRefused(ACCOUNT_ID)
            val data = tablet.fixture.userData()

            tablet.fixture.repository.signIn(tablet.fixture.activity)
            tablet.fixture.repository.state
                .first { it == AccountState.SignedIn(EMAIL) }
            assertThat(tablet.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertSignedOutKeeping(tablet, data)
        }

    @Test
    fun aRefusalWhileThisDeviceDeletesTheAccountItselfChangesNothing() =
        test {
            bothSignedIn()
            later()
            tablet.fixture.localUser.setDisplayName("Aron")
            server.before = { request ->
                if (request.pushed != null) {
                    tablet.fixture.deletion().start(LocalDataChoice.Remove, ACCOUNT_ID)
                    server.deleteAccount()
                }
            }

            assertThat(tablet.sync()).isEqualTo(SyncOutcome.SUCCESS)

            val stored = tablet.fixture.stored()
            assertThat(stored[AccountLinkStore.PENDING_DELETION_KEY]).isEqualTo("remove")
            assertThat(stored[PENDING_DELETION_STAGE_KEY]).isEqualTo(CLOUD_STAGE)
            assertThat(stored[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(tablet.name()).isEqualTo("Aron")
        }

    private suspend fun bothSignedIn() {
        signedInAndSynced()
        tablet.signIn()
        assertThat(tablet.sync()).isEqualTo(SyncOutcome.SUCCESS)
        server.requests.clear()
    }

    private suspend fun assertSignedOutKeeping(
        device: SyncDevice,
        data: Any,
    ) {
        assertThat(
            device.fixture.repository.state
                .first { it != AccountState.Loading },
        ).isEqualTo(AccountState.SignedOut)
        assertThat(device.fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.DeletedElsewhere)
        val stored = device.fixture.stored()
        assertThat(stored[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
        assertThat(stored[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
        assertThat(stored[AccountLinkStore.PENDING_DELETION_KEY]).isNull()
        assertThat(stored[PENDING_DELETION_STAGE_KEY]).isNull()
        assertThat<Any>(device.fixture.userData()).isEqualTo(data)
    }
}
