package dk.rohden.denz.account.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isLessThanOrEqualTo
import assertk.assertions.isNotEmpty
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.account.data.AccountDeletionRepository
import dk.rohden.denz.account.data.LocalDataChoice
import dk.rohden.denz.account.data.PENDING_DELETION_STAGE_KEY
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.auth.data.AuthException
import dk.rohden.denz.sync.data.SyncScheduler
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.AccountFixture
import dk.rohden.denz.testing.EMAIL
import dk.rohden.denz.testing.OTHER_ACCOUNT_ID
import dk.rohden.denz.testing.account
import dk.rohden.denz.testing.deletion
import dk.rohden.denz.testing.goneHandler
import dk.rohden.denz.testing.signInToDelete
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.Duration.Companion.seconds

@RunWith(RobolectricTestRunner::class)
class AccountDeletionViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private lateinit var fixture: AccountFixture

    @Before
    fun open() {
        fixture = AccountFixture(folder.root)
        fixture.signInToDelete()
    }

    @After
    fun close() {
        scope.cancel()
        fixture.close()
    }

    @Test
    fun theScreenOpensKeepingTheDataAndUnacknowledged() =
        test {
            viewModel().uiState.test {
                val state = awaitItem()

                assertThat(state.email).isEqualTo(EMAIL)
                assertThat(state.choice).isEqualTo(LocalDataChoice.Keep)
                assertThat(state.acknowledged).isFalse()
                assertThat(state.canDelete).isFalse()
                assertThat(state.done).isFalse()
            }
        }

    @Test
    fun acknowledgingAllowsTheDeletion() =
        test {
            val viewModel = viewModel()
            viewModel.uiState.test {
                assertThat(awaitItem().canDelete).isFalse()

                viewModel.acknowledge(true)

                assertThat(awaitItem().canDelete).isTrue()
            }
        }

    @Test
    fun theChoiceAndTheAcknowledgementAreSavedWithTheScreenAndANewOneStartsOver() =
        test {
            val saved = SavedStateHandle()
            viewModel(saved).apply {
                choose(LocalDataChoice.Remove)
                acknowledge(true)
            }

            val restored = viewModel(saved).uiState.value
            assertThat(restored.choice).isEqualTo(LocalDataChoice.Remove)
            assertThat(restored.acknowledged).isTrue()

            val opened = viewModel().uiState.value
            assertThat(opened.choice).isEqualTo(LocalDataChoice.Keep)
            assertThat(opened.acknowledged).isFalse()
        }

    @Test
    fun withoutTheAcknowledgementNothingIsAsked() =
        test {
            viewModel().delete(fixture.activity)

            assertThat(fixture.auth.reauthentications).isEmpty()
            assertNothingStarted()
        }

    @Test
    fun offlineSaysSoAndAsksForNoSignIn() =
        test {
            fixture.online = false
            val viewModel = acknowledged()

            viewModel.delete(fixture.activity)

            val state = viewModel.uiState.first { it.message != null }
            assertThat(state.message?.message).isEqualTo(R.string.account_deletion_offline)
            assertThat(fixture.auth.reauthentications).isEmpty()
            assertNothingStarted()

            viewModel.messageHandled(checkNotNull(state.message).id)
            assertThat(viewModel.uiState.value.message).isNull()
        }

    @Test
    fun theSameAccountConfirmedStartsTheDeletionWithTheChoice() =
        test {
            val viewModel = acknowledged()
            viewModel.choose(LocalDataChoice.Remove)

            viewModel.delete(fixture.activity)

            viewModel.uiState.first { it.done && !it.confirming }
            assertThat(fixture.auth.reauthentications).containsExactly(fixture.activity)
            assertThat(fixture.auth.loginHints.last()).isEqualTo(EMAIL)
            assertThat(fixture.stored()[AccountLinkStore.PENDING_DELETION_KEY]).isEqualTo("remove")
            assertThat(fixture.stored()[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY]).isNull()
            assertThat(fixture.repository.state.value).isEqualTo(AccountState.Deleting())
            assertThat(deletionWork()).isNotEmpty()
        }

    /**
     * The virtual clock never advances, so a delay anywhere between the sign-in's return and the status would keep the
     * status from appearing: it takes 0 ms of it, within the 100 ms allowed.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun theStatusAppearsWithinAHundredMillisecondsOfTheConfirmingSignIn() {
        val clock = TestCoroutineScheduler()
        val controlled = CoroutineScope(SupervisorJob() + StandardTestDispatcher(clock))
        val gate = CompletableDeferred<Unit>()
        fixture.auth.signInGate = gate
        val deletion =
            AccountDeletionRepository(
                ApplicationProvider.getApplicationContext(),
                fixture.dataStore,
                fixture.repository,
                SyncScheduler(ApplicationProvider.getApplicationContext()),
                fixture.network,
                controlled,
            )
        val viewModel =
            AccountDeletionViewModel(fixture.repository, deletion, fixture.network, SavedStateHandle(), controlled)
        viewModel.acknowledge(true)
        viewModel.delete(fixture.activity)
        runUntil(clock) { fixture.auth.reauthentications.isNotEmpty() }
        val signInReturned = clock.currentTime

        gate.complete(Unit)
        runUntil(clock) { fixture.repository.state.value is AccountState.Deleting }

        assertThat(clock.currentTime - signInReturned).isLessThanOrEqualTo(100L)
        controlled.cancel()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    // Runs what is due now, and waits in real time for the storage, without moving the virtual clock.
    private fun runUntil(
        clock: TestCoroutineScheduler,
        condition: () -> Boolean,
    ) = test {
        while (!condition()) {
            clock.runCurrent()
            delay(1)
        }
    }

    @Test
    fun anEndedSessionWithoutACachedAccountCanStillConfirm() =
        test {
            fixture.auth.cached = null
            fixture.repository.sessionRefused(ACCOUNT_ID)
            val viewModel = acknowledged()
            assertThat(viewModel.uiState.value.email).isEqualTo(EMAIL)

            viewModel.delete(fixture.activity)

            viewModel.uiState.first { it.done }
            assertThat(fixture.repository.state.value).isEqualTo(AccountState.Deleting())
        }

    @Test
    fun cancellingTheSignInReturnsToTheChoicesAndKeepsTheSession() =
        test {
            fixture.auth.signInFailure = AuthException.Cancelled()
            val viewModel = acknowledged()
            viewModel.choose(LocalDataChoice.Remove)

            viewModel.delete(fixture.activity)

            val state = viewModel.uiState.first { !it.confirming }
            assertThat(state.choice).isEqualTo(LocalDataChoice.Remove)
            assertThat(state.acknowledged).isTrue()
            assertThat(state.message).isNull()
            assertThat(state.done).isFalse()
            assertNothingStarted()
            assertThat(fixture.repository.silentToken(ACCOUNT_ID))
                .isInstanceOf(AccountRepository.SilentToken.Granted::class)
        }

    @Test
    fun aDifferentAccountStartsNothingAndTheLinkedOneStays() =
        test {
            fixture.auth.account = account(OTHER_ACCOUNT_ID)
            val signOuts = fixture.auth.signOuts.value
            val viewModel = acknowledged()

            viewModel.delete(fixture.activity)

            val state = viewModel.uiState.first { it.message != null }
            assertThat(state.message?.message).isEqualTo(R.string.account_deletion_different_account)
            assertThat(state.done).isFalse()
            // The sign-in component removes the other account itself; a sign-out now could remove the linked one.
            assertThat(fixture.auth.signOuts.value).isEqualTo(signOuts)
            assertNothingStarted()
            assertThat(fixture.auth.cached?.objectId).isEqualTo(ACCOUNT_ID)
            assertThat(fixture.repository.silentToken(ACCOUNT_ID))
                .isInstanceOf(AccountRepository.SilentToken.Granted::class)
        }

    @Test
    fun aRefusalAsGoneWhileTheSignInPageIsOpenFinishesAndStartsNothing() =
        test {
            fixture.storeUserData()
            val data = fixture.userData()
            val gate = CompletableDeferred<Unit>()
            fixture.auth.signInGate = gate
            val viewModel = acknowledged()
            viewModel.choose(LocalDataChoice.Remove)
            viewModel.delete(fixture.activity)
            val gone = scope.launch { fixture.goneHandler().handle(ACCOUNT_ID) }
            fixture.awaitStored { it[AccountLinkStore.PENDING_DELETION_KEY] == "elsewhere" }

            gate.complete(Unit)
            gone.join()
            viewModel.uiState.first { !it.confirming }

            val stored = fixture.stored()
            assertThat(stored[AccountLinkStore.PENDING_DELETION_KEY]).isNull()
            assertThat(stored[PENDING_DELETION_STAGE_KEY]).isNull()
            assertThat(stored[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
            assertThat(fixture.repository.state.value).isEqualTo(AccountState.SignedOut)
            assertThat(fixture.userData()).isEqualTo(data)
            assertThat(deletionWork()).isEmpty()
        }

    @Test
    fun aSignInThatFailsStartsNothing() =
        test {
            fixture.auth.signInFailure = AuthException.Network()
            val viewModel = acknowledged()

            viewModel.delete(fixture.activity)

            val state = viewModel.uiState.first { it.message != null }
            assertThat(state.message?.message).isEqualTo(R.string.account_message_failed)
            assertNothingStarted()
        }

    @Test
    fun aDeletionThatCannotBeRecordedSaysSoAndCanBeTriedAgain() =
        test {
            fixture.dataStore.failWrites = true
            val viewModel = acknowledged()

            viewModel.delete(fixture.activity)

            val state = viewModel.uiState.first { it.message != null && !it.confirming }
            assertThat(state.message?.message).isEqualTo(R.string.account_message_failed)
            assertThat(state.canDelete).isTrue()
            assertNothingStarted()
        }

    private fun viewModel(saved: SavedStateHandle = SavedStateHandle()) =
        AccountDeletionViewModel(fixture.repository, fixture.deletion(), fixture.network, saved, scope)

    private fun acknowledged() = viewModel().apply { acknowledge(true) }

    private suspend fun assertNothingStarted() {
        assertThat(fixture.stored()[AccountLinkStore.PENDING_DELETION_KEY]).isNull()
        assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
        assertThat(fixture.repository.state.value).isInstanceOf(AccountState.SignedIn::class)
        assertThat(deletionWork()).isEmpty()
    }

    private suspend fun deletionWork() =
        WorkManager
            .getInstance(ApplicationProvider.getApplicationContext<Context>())
            .getWorkInfosForUniqueWorkFlow("account-deletion")
            .first()

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(20.seconds) { block() } }
}
