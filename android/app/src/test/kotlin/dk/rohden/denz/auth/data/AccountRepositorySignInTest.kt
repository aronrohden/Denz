package dk.rohden.denz.auth.data

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.api.model.MeResponse
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.AccountFixture
import dk.rohden.denz.testing.EMAIL
import dk.rohden.denz.testing.OTHER_ACCOUNT_ID
import dk.rohden.denz.testing.account
import dk.rohden.denz.testing.meResponse
import dk.rohden.denz.testing.tapUntil
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.time.Clock

@RunWith(RobolectricTestRunner::class)
class AccountRepositorySignInTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var fixture: AccountFixture
    private val repository get() = fixture.repository

    @Before
    fun open() {
        fixture = AccountFixture(temporaryFolder.root)
    }

    @After
    fun close() = fixture.close()

    @Test
    fun withoutALinkTheDeviceIsSignedOutAndNothingOfSignInIsBuilt() =
        runTest {
            fixture.awaitState(AccountState.SignedOut)

            assertThat(fixture.authClientRequests.get()).isEqualTo(0)
            assertThat(fixture.meApiRequests.get()).isEqualTo(0)
        }

    @Test
    fun aStoredLinkShowsSignedInWithoutSignInOrNetworkWork() =
        runTest {
            fixture.awaitState(AccountState.SignedOut)
            AccountLinkStore(fixture.dataStore, Clock.systemUTC()).save(account())
            fixture.online = false
            fixture.restart()

            fixture.awaitState(AccountState.SignedIn(EMAIL))

            assertThat(fixture.authClientRequests.get()).isEqualTo(0)
            assertThat(fixture.meApiRequests.get()).isEqualTo(0)
        }

    @Test
    fun aLinkOfAnotherTenantIsIgnored() =
        runTest {
            fixture.awaitState(AccountState.SignedOut)
            AccountLinkStore(fixture.dataStore, Clock.systemUTC()).save(account(tenantId = "another-tenant"))
            fixture.restart()

            fixture.awaitState(AccountState.SignedOut)
        }

    @Test
    fun signInOpensThePageShowsProgressAndChangesNoLocalDataBeforeItCompletes() =
        runTest {
            fixture.storeUserData()
            val before = fixture.userData()
            val answer = CompletableDeferred<MeResponse>()
            fixture.me.answer = { answer.await() }
            fixture.awaitState(AccountState.SignedOut)

            repository.state.test {
                assertThat(awaitItem()).isEqualTo(AccountState.SignedOut)
                repository.signIn(fixture.activity)
                assertThat(awaitItem()).isEqualTo(AccountState.SigningIn)
                assertThat(fixture.userData()).isEqualTo(before)
                assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
                assertThat(fixture.stored()[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY] == true).isTrue()

                answer.complete(meResponse(ACCOUNT_ID, hasCloudData = false))
                assertThat(awaitItem()).isEqualTo(AccountState.SignedIn(EMAIL))
            }

            assertThat(fixture.auth.signIns).containsExactly(fixture.activity)
            assertThat(fixture.auth.loginHints).containsExactly(null)
            assertThat(fixture.me.bearers).containsExactly("Bearer token-interactive")
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(fixture.stored()[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY]).isNull()
            assertThat(repository.message.value).isNull()
        }

    @Test
    fun aSecondTapWhileThePageIsOpenDoesNotOpenAnother() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            fixture.auth.signInGate = gate
            fixture.awaitState(AccountState.SignedOut)

            repository.signIn(fixture.activity)
            repository.signIn(fixture.activity)
            gate.complete(Unit)
            fixture.awaitState(AccountState.SignedIn(EMAIL))

            assertThat(fixture.auth.signIns.size).isEqualTo(1)
        }

    @Test
    fun cancellingOnThePageStaysSignedOutWithoutAMessage() =
        runTest {
            fixture.storeUserData()
            val before = fixture.userData()
            fixture.auth.signInFailure = AuthException.Cancelled()
            fixture.awaitState(AccountState.SignedOut)

            repository.message.test {
                assertThat(awaitItem()).isNull()
                repository.signIn(fixture.activity)
                fixture.auth.signInsAnswered.first { it == 1 }
                assertThat(fixture.stored()[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY]).isEqualTo(true)
                assertThat(repository.state.value).isEqualTo(AccountState.SignedOut)
                assertThat(fixture.userData()).isEqualTo(before)
                assertThat(fixture.meApiRequests.get()).isEqualTo(0)

                // A second attempt is only accepted once the cancelled one is over, without a message before it.
                fixture.auth.signInFailure = null
                signInUntilAccepted()
                fixture.awaitState(AccountState.SignedIn(EMAIL))
                expectNoEvents()
            }
        }

    @Test
    fun offlineNoPageOpensAndTryAgainSignsInOnceOnline() =
        runTest {
            fixture.storeUserData()
            val before = fixture.userData()
            fixture.online = false
            fixture.awaitState(AccountState.SignedOut)

            repository.signIn(fixture.activity)

            assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.Offline)
            assertThat(repository.state.value).isEqualTo(AccountState.SignedOut)
            assertThat(fixture.auth.signIns).isEmpty()
            assertThat(fixture.authClientRequests.get()).isEqualTo(0)
            assertThat(fixture.userData()).isEqualTo(before)

            fixture.online = true
            retryUntilSignedIn()
            assertThat(fixture.auth.signIns.size).isEqualTo(1)
        }

    @Test
    fun aCloudThatDoesNotAnswerInTimeLeavesTheDeviceUnchanged() =
        assertCloudFailureLeavesTheDeviceUnchanged(InterruptedIOException("timeout"))

    @Test
    fun aCloudThatCannotBeReachedLeavesTheDeviceUnchanged() =
        assertCloudFailureLeavesTheDeviceUnchanged(IOException("unreachable"))

    @Test
    fun aRefusedCallLeavesTheDeviceUnchanged() =
        assertCloudFailureLeavesTheDeviceUnchanged(HttpException(Response.error<Any>(401, emptyBody())))

    @Test
    fun aMalformedAnswerLeavesTheDeviceUnchanged() =
        assertCloudFailureLeavesTheDeviceUnchanged(SerializationException("malformed"))

    @Test
    fun tryAgainAfterACloudFailureNeedsNoNewPasscode() =
        runTest {
            fixture.me.answer = { throw InterruptedIOException("timeout") }
            fixture.awaitState(AccountState.SignedOut)
            repository.signIn(fixture.activity)
            fixture.awaitMessage()

            fixture.me.answer = { meResponse(ACCOUNT_ID, hasCloudData = false) }
            retryUntilSignedIn()

            assertThat(fixture.auth.signIns.size).isEqualTo(1)
            assertThat(fixture.auth.silentCalls.value).isEqualTo(1)
            assertThat(fixture.me.bearers.last()).isEqualTo("Bearer token-silent")
            assertThat(repository.message.value).isNull()
        }

    @Test
    fun tryAgainOpensThePageWhenASilentTokenIsNotPossible() =
        runTest {
            fixture.me.answer = { throw IOException("unreachable") }
            fixture.awaitState(AccountState.SignedOut)
            repository.signIn(fixture.activity)
            fixture.awaitMessage()

            fixture.auth.silentFailure = AuthException.UiRequired()
            fixture.me.answer = { meResponse(ACCOUNT_ID, hasCloudData = false) }
            retryUntilSignedIn()

            assertThat(fixture.auth.signIns.size).isEqualTo(2)
        }

    @Test
    fun theSignInButtonAsksForTheEmailAgainAfterACloudFailure() =
        runTest {
            fixture.me.answer = { throw IOException("unreachable") }
            fixture.awaitState(AccountState.SignedOut)
            repository.signIn(fixture.activity)
            fixture.awaitMessage()

            fixture.me.answer = { meResponse(ACCOUNT_ID, hasCloudData = false) }
            repository.state.test {
                skipItems(1)
                signInUntilAccepted()
                do {
                    val state = awaitItem()
                } while (state != AccountState.SignedIn(EMAIL))
            }

            assertThat(fixture.auth.signIns.size).isEqualTo(2)
            assertThat(fixture.auth.silentCalls.value).isEqualTo(0)
        }

    @Test
    fun aProcessKilledDuringSignInComesBackSignedOutWithAllData() =
        runTest {
            fixture.storeUserData()
            val before = fixture.userData()
            fixture.me.answer = { CompletableDeferred<MeResponse>().await() }
            fixture.awaitState(AccountState.SignedOut)
            repository.signIn(fixture.activity)
            fixture.awaitState(AccountState.SigningIn)

            fixture.restart()

            fixture.awaitState(AccountState.SignedOut)
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
            assertThat(fixture.stored()[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY]).isNotNull()

            fixture.me.answer = { meResponse(ACCOUNT_ID, hasCloudData = false) }
            val silentBefore = fixture.auth.silentCalls.value
            retryUntilSignedIn()
            assertThat(fixture.auth.signIns.size).isEqualTo(2)
            assertThat(fixture.auth.silentCalls.value).isEqualTo(silentBefore)
        }

    @Test
    fun anUnexpectedErrorShowsOnlyTheGenericMessage() =
        assertPageFailureShowsTheGenericMessage(IllegalStateException("token abc for aron@example.com"))

    @Test
    fun aSignInServiceErrorShowsTheGenericMessage() = assertPageFailureShowsTheGenericMessage(AuthException.Failed())

    @Test
    fun aNetworkErrorOfTheSignInServiceShowsTheGenericMessage() =
        assertPageFailureShowsTheGenericMessage(AuthException.Network())

    @Test
    fun anAnswerForAnotherAccountIsRefused() =
        runTest {
            fixture.me.answer = { meResponse(OTHER_ACCOUNT_ID, hasCloudData = false) }
            fixture.awaitState(AccountState.SignedOut)

            repository.signIn(fixture.activity)

            assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.Failed)
            assertThat(repository.state.value).isEqualTo(AccountState.SignedOut)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
        }

    @Test
    fun aHandledMessageIsGoneAndAnOldIdLeavesANewerOne() =
        runTest {
            fixture.online = false
            fixture.awaitState(AccountState.SignedOut)
            repository.signIn(fixture.activity)
            val first = repository.message.first { it != null }!!

            repository.messageHandled(first.id + 1)
            assertThat(repository.message.value).isEqualTo(first)

            repository.messageHandled(first.id)
            assertThat(repository.message.value).isNull()
        }

    private fun assertCloudFailureLeavesTheDeviceUnchanged(failure: Exception) =
        runTest {
            fixture.storeUserData()
            val before = fixture.userData()
            fixture.me.answer = { throw failure }
            fixture.awaitState(AccountState.SignedOut)

            repository.signIn(fixture.activity)

            assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.CloudUnavailable)
            assertThat(repository.state.value).isEqualTo(AccountState.SignedOut)
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
            assertThat(fixture.me.bearers.size).isEqualTo(1)
        }

    private fun assertPageFailureShowsTheGenericMessage(failure: Exception) =
        runTest {
            fixture.storeUserData()
            val before = fixture.userData()
            fixture.auth.signInFailure = failure
            fixture.awaitState(AccountState.SignedOut)

            repository.signIn(fixture.activity)

            assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.Failed)
            assertThat(repository.state.value).isEqualTo(AccountState.SignedOut)
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
        }

    // A tap is ignored while the failed attempt is still finishing, so tap until the state leaves signed out.
    private suspend fun signInUntilAccepted() {
        tapUntil({ fixture.auth.signIns.size >= 2 }) { repository.signIn(fixture.activity) }
    }

    private suspend fun retryUntilSignedIn() {
        val calls = fixture.auth.signIns.size + fixture.auth.silentCalls.value
        tapUntil({ fixture.auth.signIns.size + fixture.auth.silentCalls.value != calls }) {
            repository.retry(fixture.activity)
        }
        fixture.awaitState(AccountState.SignedIn(EMAIL))
    }

    private fun emptyBody() = okhttp3.ResponseBody.EMPTY
}
