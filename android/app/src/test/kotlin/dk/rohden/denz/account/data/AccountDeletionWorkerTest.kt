package dk.rohden.denz.account.data

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkerParameters
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.auth.data.AccountState.MessageKind
import dk.rohden.denz.auth.data.AccountState.WaitingFor
import dk.rohden.denz.auth.data.AuthException
import dk.rohden.denz.data.api.model.AccountDeletionResponse
import dk.rohden.denz.sync.data.SyncSchedulingHarness
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.FakeDeletionApi
import dk.rohden.denz.testing.OTHER_ACCOUNT_ID
import dk.rohden.denz.testing.account
import dk.rohden.denz.testing.deletion
import dk.rohden.denz.testing.deletionResponse
import dk.rohden.denz.testing.deletionWorker
import dk.rohden.denz.testing.httpError
import dk.rohden.denz.testing.workTaskExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.util.UUID

/** The deletion work in WorkManager's test driver, for every answer the cloud and the sign-in can give. */
class AccountDeletionWorkerTest : SyncSchedulingHarness() {
    private val api = FakeDeletionApi()
    private val deletion by lazy { phone.fixture.deletion() }

    override fun taskExecutor() = workTaskExecutor

    override fun worker(
        appContext: Context,
        workerClassName: String,
        parameters: WorkerParameters,
    ): ListenableWorker =
        if (workerClassName == AccountDeletionWorker::class.java.name) {
            phone.fixture.deletionWorker(appContext, parameters, api)
        } else {
            super.worker(appContext, workerClassName, parameters)
        }

    @Test
    fun aConfirmedDeletionSignsOutAndSaysSo() =
        test {
            startDeletion()

            assertThat(runWork().state).isEqualTo(WorkInfo.State.SUCCEEDED)

            assertThat(api.requests).containsExactly(ACCOUNT_ID to "delete-my-account")
            assertDeleted()
            assertThat(phone.name()).isEqualTo("Aron")
            assertThat(awaitMessage()).isEqualTo(MessageKind.AccountDeleted)
        }

    @Test
    fun aDeletionStillInProgressIsRepeatedUntilItCompletes() = assertRetried { deletionResponse("inProgress") }

    @Test
    fun anUnavailableCloudIsTriedAgainLater() = assertRetried { throw httpError(503) }

    @Test
    fun aLostConnectionIsTriedAgainLater() = assertRetried { throw IOException("offline") }

    @Test
    fun aTimeoutIsTriedAgainLater() = assertRetried { throw InterruptedIOException("timeout") }

    @Test
    fun aTokenThatNeedsTheNetworkIsTriedAgainLater() =
        test {
            startDeletion()
            phone.fixture.auth.silentFailure = AuthException.Network()

            runWork { it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount == 1 }

            awaitWaiting(WaitingFor.Connection)
            assertThat(api.requests).isEmpty()
            assertStillPending()
        }

    @Test
    fun withoutANetworkTheQueuedWorkWaitsAndTheLocalDataStaysEditable() =
        test {
            startDeletion(online = false)

            awaitWaiting(WaitingFor.Connection)
            phone.fixture.localUser.setDisplayName("Aron R")
            assertThat(phone.name()).isEqualTo("Aron R")
            assertThat(api.requests).isEmpty()
            phone.fixture.online = true
            assertThat(runWork().state).isEqualTo(WorkInfo.State.SUCCEEDED)
            assertDeleted()
            assertThat(phone.name()).isEqualTo("Aron R")
        }

    @Test
    fun aRefusedSessionAsksToSignInAndContinuesWithTheSameAccount() =
        test {
            startDeletion()
            api.answer = { throw httpError(401) }

            assertThat(runWork().state).isEqualTo(WorkInfo.State.FAILED)
            awaitWaiting(WaitingFor.SignIn)
            assertStillPending()

            api.answer = { deletionResponse() }
            deletion.signInToContinue(phone.fixture.activity)

            awaitQueuedAgain()
            assertThat(phone.fixture.auth.reauthentications).containsExactly(phone.fixture.activity)
            assertThat(runWork().state).isEqualTo(WorkInfo.State.SUCCEEDED)
            assertDeleted()
        }

    @Test
    fun anEndedSessionAsksToSignInWithoutCallingTheCloud() =
        test {
            startDeletion()
            phone.fixture.auth.silentFailure = AuthException.UiRequired()

            assertThat(runWork().state).isEqualTo(WorkInfo.State.FAILED)

            awaitWaiting(WaitingFor.SignIn)
            assertThat(api.requests).isEmpty()
            assertStillPending()
        }

    @Test
    fun aSignInThatDoesNotConfirmTheAccountQueuesNothing() =
        test {
            startDeletion()
            api.answer = { throw httpError(401) }
            val failed = runWork().id
            awaitWaiting(WaitingFor.SignIn)

            phone.fixture.online = false
            deletion.signInToContinue(phone.fixture.activity)
            assertThat(awaitMessage()).isEqualTo(MessageKind.DeletionOffline)
            assertThat(phone.fixture.auth.reauthentications).isEmpty()

            phone.fixture.online = true
            phone.fixture.auth.account = account(OTHER_ACCOUNT_ID)
            deletion.signInToContinue(phone.fixture.activity)
            phone.fixture.repository.message
                .first { it?.kind == MessageKind.DeletionDifferentAccount }

            assertThat(works(ACCOUNT_DELETION_WORK).map { it.id }).containsExactly(failed)
            assertThat(
                phone.fixture.auth.cached
                    ?.objectId,
            ).isEqualTo(ACCOUNT_ID)
            assertStillPending()
        }

    @Test
    fun aBadRequestShowsTheErrorUntilItIsTriedAgain() =
        test {
            startDeletion()
            api.answer = { throw httpError(400) }

            assertThat(runWork().state).isEqualTo(WorkInfo.State.FAILED)
            awaitWaiting(WaitingFor.Error)
            assertStillPending()

            api.answer = { deletionResponse() }
            deletion.tryAgain()

            awaitQueuedAgain()
            assertThat(runWork().state).isEqualTo(WorkInfo.State.SUCCEEDED)
            assertDeleted()
        }

    @Test
    fun aPendingDeletionWithoutALinkKeepsTheDataAndClaimsNoDeletion() =
        test {
            signedInAndSynced()
            phone.fixture.localUser.setDisplayName("Aron")
            deletion.start(LocalDataChoice.Remove, ACCOUNT_ID)
            phone.fixture.store { it.remove(AccountLinkStore.ACCOUNT_ID_KEY) }

            assertThat(runWork().state).isEqualTo(WorkInfo.State.SUCCEEDED)

            assertThat(api.requests).isEmpty()
            phone.fixture.awaitState(AccountState.SignedOut)
            val stored = phone.fixture.stored()
            assertThat(stored[AccountLinkStore.PENDING_DELETION_KEY]).isNull()
            assertThat(stored[PENDING_DELETION_STAGE_KEY]).isNull()
            assertThat(stored[AccountLinkStore.DELETED_MESSAGE_PENDING_KEY]).isNull()
            assertThat(phone.fixture.repository.message.value).isNull()
            assertThat(phone.name()).isEqualTo("Aron")
        }

    @Test
    fun aFailureInFollowingTheWorkDoesNotStopLaterStatusUpdates() =
        test {
            signedInAndSynced()
            phone.fixture.network.failNextCheck = true
            deletion.start(LocalDataChoice.Keep, ACCOUNT_ID)
            queued(ACCOUNT_DELETION_WORK)
            while (phone.fixture.network.failNextCheck) delay(1)
            api.answer = { throw httpError(400) }

            deletion.tryAgain()
            assertThat(runWork().state).isEqualTo(WorkInfo.State.FAILED)

            awaitWaiting(WaitingFor.Error)
        }

    private fun assertRetried(answer: suspend () -> AccountDeletionResponse) =
        test {
            startDeletion()
            api.answer = answer

            val id = runWork { it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount == 1 }.id

            awaitWaiting(WaitingFor.Connection)
            assertStillPending()

            api.answer = { deletionResponse() }
            driver.setInitialDelayMet(id)
            driver.setAllConstraintsMet(id)
            awaitWork(id) { it.state == WorkInfo.State.SUCCEEDED }
            assertThat(api.requests.size).isEqualTo(2)
            assertDeleted()
        }

    private suspend fun startDeletion(online: Boolean = true) {
        signedInAndSynced()
        phone.fixture.online = online
        phone.fixture.localUser.setDisplayName("Aron")
        deletion.start(LocalDataChoice.Keep, ACCOUNT_ID)
    }

    private suspend fun runWork(until: (WorkInfo) -> Boolean = { it.state.isFinished }): WorkInfo {
        val id = queued(ACCOUNT_DELETION_WORK).id
        driver.setAllConstraintsMet(id)
        return awaitWork(id, until)
    }

    /** The failed work is replaced by new work. */
    private suspend fun awaitQueuedAgain(): UUID =
        workManager
            .getWorkInfosForUniqueWorkFlow(ACCOUNT_DELETION_WORK)
            .first { work -> work.any { it.state == WorkInfo.State.ENQUEUED } }
            .single()
            .id

    private suspend fun awaitWaiting(waitingFor: WaitingFor) {
        phone.fixture.repository.state
            .first { it == AccountState.Deleting(waitingFor) }
    }

    private suspend fun awaitMessage() = phone.fixture.awaitMessage()

    private suspend fun assertStillPending() {
        val stored = phone.fixture.stored()
        assertThat(stored[AccountLinkStore.PENDING_DELETION_KEY]).isEqualTo("keep")
        assertThat(stored[PENDING_DELETION_STAGE_KEY]).isEqualTo("cloud")
        assertThat(stored[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
    }

    private suspend fun assertDeleted() {
        phone.fixture.awaitState(AccountState.SignedOut)
        val stored = phone.fixture.stored()
        assertThat(stored[AccountLinkStore.PENDING_DELETION_KEY]).isNull()
        assertThat(stored[PENDING_DELETION_STAGE_KEY]).isNull()
        assertThat(stored[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
        assertThat(stored[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
        assertThat(phone.fixture.auth.cached).isNull()
    }
}
