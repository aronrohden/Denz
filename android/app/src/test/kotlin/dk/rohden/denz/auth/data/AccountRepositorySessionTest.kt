package dk.rohden.denz.auth.data

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.data.api.model.MeResponse
import dk.rohden.denz.data.user.LocalUser
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.AccountFixture
import dk.rohden.denz.testing.EMAIL
import dk.rohden.denz.testing.OTHER_ACCOUNT_ID
import dk.rohden.denz.testing.account
import dk.rohden.denz.testing.meResponse
import dk.rohden.denz.testing.tapUntil
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

/** A stored sign-in across restarts: silent renewal, and signing in again when the session has ended. */
@RunWith(RobolectricTestRunner::class)
class AccountRepositorySessionTest {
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
    fun aRestartKeepsTheUserSignedInWithoutSigningInAgain() =
        runTest {
            signInAndRestart()

            fixture.awaitState(AccountState.SignedIn(EMAIL))
            repository.profileShown().join()

            assertThat(repository.state.value).isEqualTo(AccountState.SignedIn(EMAIL))
            assertThat(fixture.auth.signIns.size).isEqualTo(1)
        }

    @Test
    fun aRestartWhileOfflineShowsSignedInWithoutSignInOrNetworkWork() =
        runTest {
            signInAndRestart()
            fixture.online = false
            val builtBefore = fixture.authClientRequests.get() to fixture.meApiRequests.get()

            fixture.awaitState(AccountState.SignedIn(EMAIL))

            assertThat(fixture.authClientRequests.get() to fixture.meApiRequests.get()).isEqualTo(builtBefore)
            assertThat(fixture.auth.silentCalls.value).isEqualTo(0)
        }

    @Test
    fun accessIsRenewedSilentlyOncePerProcess() =
        runTest {
            signInAndRestart()

            repository.profileShown().join()
            repository.profileShown().join()

            assertThat(fixture.auth.silentCalls.value).isEqualTo(1)
            assertThat(fixture.auth.signIns.size).isEqualTo(1)
            assertThat(repository.state.value).isEqualTo(AccountState.SignedIn(EMAIL))
            assertThat(repository.message.value).isNull()
        }

    @Test
    fun aNetworkErrorWhileRenewingStaysSignedIn() = assertStaysSignedInAfter(AuthException.Network())

    @Test
    fun anotherErrorWhileRenewingStaysSignedIn() = assertStaysSignedInAfter(AuthException.Failed())

    @Test
    fun aSessionThatCannotBeRenewedAsksToSignInAgainAndKeepsTheData() =
        runTest {
            signInAndRestart()
            val before = fixture.userData()
            fixture.auth.silentFailure = AuthException.UiRequired()

            repository.profileShown().join()

            assertThat(repository.state.value).isEqualTo(AccountState.SignInAgain(EMAIL))
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(repository.message.value).isNull()
        }

    @Test
    fun aMissingAccountAsksToSignInAgain() = assertEndedWithCached(null)

    @Test
    fun anotherCachedAccountAsksToSignInAgain() = assertEndedWithCached(account(OTHER_ACCOUNT_ID))

    @Test
    fun signingInAgainWithTheSameAccountSignsInWithoutRulesOrPrompt() =
        runTest {
            val before = sessionEnded()
            fixture.me.answer = { error("the first-sign-in rules must not run") }
            val apiCalls = fixture.me.bearers.size

            repository.signIn(fixture.activity)

            fixture.awaitState(AccountState.SignedIn(EMAIL))
            assertThat(fixture.auth.loginHints.last()).isEqualTo(EMAIL)
            assertThat(fixture.me.bearers.size).isEqualTo(apiCalls)
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY]).isNull()
            assertThat(repository.message.value).isNull()
        }

    @Test
    fun anotherAccountIsRefusedAndTheExistingOneStaysConnected() =
        runTest {
            val before = sessionEnded()
            fixture.auth.account = account(OTHER_ACCOUNT_ID, username = "other@example.com")

            repository.signIn(fixture.activity)

            assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.DifferentAccount)
            assertThat(repository.state.value).isEqualTo(AccountState.SignInAgain(EMAIL))
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(fixture.stored()[AccountLinkStore.USERNAME_KEY]).isEqualTo(EMAIL)
            assertThat(fixture.auth.cached).isNull()
            assertThat(fixture.stored()[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY]).isNull()
        }

    @Test
    fun aSignOutLandingJustBeforeTheLinkIsSavedIsNotUndone() =
        runTest {
            sessionEnded()
            val page = CompletableDeferred<Unit>()
            fixture.auth.signInGate = page
            repository.signIn(fixture.activity)
            // The page is open once this is stored; the sign-in writes it before opening the page.
            fixture.awaitStored { it[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY] == true }
            // Signs out after the sign-in checked the state, right before it writes the link.
            fixture.dataStore.beforeWrite = {
                fixture.dataStore.beforeWrite = null
                repository.signOut(removeData = false)
                repository.state.first { it == AccountState.SignedOut }
            }

            page.complete(Unit)

            fixture.auth.signOuts.first { it == 1 }
            fixture.awaitStored { it[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY] == null }
            assertThat(repository.state.value).isEqualTo(AccountState.SignedOut)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
            assertThat(fixture.stored()[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(fixture.auth.cached).isNull()
        }

    @Test
    fun anUnreadableLinkFailsSigningInAgainWithoutOpeningThePage() =
        runTest {
            sessionEnded()
            fixture.dataStore.beforeNextRead = { throw IOException("unreadable") }

            repository.signIn(fixture.activity)

            assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.Failed)
            assertThat(repository.state.value).isEqualTo(AccountState.SignInAgain(EMAIL))
            assertThat(fixture.auth.signIns.size).isEqualTo(1)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
        }

    @Test
    fun signingInAgainWhileOfflineOnlyShowsTheMessage() =
        runTest {
            sessionEnded()
            fixture.online = false
            val stored = fixture.stored()

            repository.signIn(fixture.activity)

            assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.Offline)
            assertThat(repository.state.value).isEqualTo(AccountState.SignInAgain(EMAIL))
            assertThat(fixture.auth.signIns.size).isEqualTo(1)
            assertThat(fixture.stored()).isEqualTo(stored)
        }

    @Test
    fun cancellingThePageKeepsAskingAlsoAfterARestart() =
        runTest {
            sessionEnded()
            fixture.auth.signInFailure = AuthException.Cancelled()

            repository.signIn(fixture.activity)
            // profileShown then waits for the attempt, which holds the sign-in component.
            fixture.awaitStored { it[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY] == true }
            repository.profileShown().join()

            assertThat(repository.state.value).isEqualTo(AccountState.SignInAgain(EMAIL))
            assertThat(repository.message.value).isNull()

            // The page removed the cached account before it was cancelled.
            fixture.restart()
            repository.profileShown().join()

            assertThat(repository.state.value).isEqualTo(AccountState.SignInAgain(EMAIL))
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(fixture.auth.signOuts.value).isEqualTo(0)
        }

    @Test
    fun aFailedSignInAgainCanBeTriedAgain() =
        runTest {
            sessionEnded()
            fixture.auth.signInFailure = AuthException.Failed()

            repository.signIn(fixture.activity)

            assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.Failed)
            assertThat(repository.state.value).isEqualTo(AccountState.SignInAgain(EMAIL))

            fixture.auth.signInFailure = null
            // A tap is ignored while the failed attempt is still finishing.
            tapUntil({ fixture.auth.signIns.size >= 3 }) { repository.retry(fixture.activity) }
            fixture.awaitState(AccountState.SignedIn(EMAIL))
        }

    @Test
    fun signingOutWhileAskingToSignInAgainKeepsTheData() =
        runTest {
            val before = sessionEnded()

            repository.signOut(removeData = false)

            fixture.awaitState(AccountState.SignedOut)
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
        }

    @Test
    fun signingOutWhileThePageIsOpenIsNotUndoneByItsAnswer() =
        runTest {
            sessionEnded()
            val page = CompletableDeferred<Unit>()
            fixture.auth.signInGate = page
            repository.signIn(fixture.activity)
            fixture.awaitStored { it[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY] == true }

            repository.signOut(removeData = false)
            fixture.awaitState(AccountState.SignedOut)
            page.complete(Unit)
            fixture.awaitStored { it[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY] == null }

            assertThat(repository.state.value).isEqualTo(AccountState.SignedOut)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
            assertThat(fixture.auth.cached).isNull()
        }

    @Test
    fun anAccountWaitingForAChoiceIsNotRemovedWhenProfileIsShown() =
        runTest {
            fixture.storeUserData()
            fixture.me.answer = { meResponse(ACCOUNT_ID, hasCloudData = true) }
            fixture.awaitState(AccountState.SignedOut)
            repository.signIn(fixture.activity)
            fixture.awaitState(AccountState.Deciding(AccountState.Prompt.CloudOrStay))

            repository.profileShown().join()

            assertThat(fixture.auth.signOuts.value).isEqualTo(0)
            assertThat(fixture.auth.cached?.objectId).isEqualTo(ACCOUNT_ID)
        }

    @Test
    fun anAccountLeftByAKilledSignInIsRemovedWhenProfileIsShown() =
        runTest {
            fixture.me.answer = { CompletableDeferred<MeResponse>().await() }
            fixture.awaitState(AccountState.SignedOut)
            repository.signIn(fixture.activity)
            fixture.awaitState(AccountState.SigningIn)

            fixture.restart()
            repository.profileShown().join()

            assertThat(fixture.auth.signOuts.value).isEqualTo(1)
            assertThat(fixture.auth.cached).isNull()
            assertThat(fixture.stored()[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY]).isNull()
        }

    @Test
    fun profileShownWhileSignedOutStartsNothing() =
        runTest {
            repository.profileShown().join()

            assertThat(fixture.authClientRequests.get()).isEqualTo(0)
            assertThat(fixture.auth.signIns).isEmpty()
        }

    @Test
    fun anAccountSigningInRightAfterASignOutIsNotRemovedByItsCleanup() =
        runTest {
            fixture.storeUserData()
            fixture.awaitState(AccountState.SignedOut)
            repository.signIn(fixture.activity)
            fixture.awaitState(AccountState.SignedIn(EMAIL))
            fixture.auth.account = account(OTHER_ACCOUNT_ID)
            fixture.me.answer = { meResponse(OTHER_ACCOUNT_ID) }
            // Runs inside the sign-out, between saying signed out and cleaning up, so the sign-in gets there first.
            val signOut = CompletableDeferred<Job>()
            var earlier = emptySet<Job>()
            val signedIn =
                fixture.scope.launch(Dispatchers.Unconfined) {
                    repository.state.first { it == AccountState.SignedOut }
                    // Before the sign-in, while the sign-out is still the only job started since.
                    signOut.complete((fixture.scope.jobs() - earlier).single())
                    repository.signIn(fixture.activity)
                    // Polled: a state flow notifies nobody while a collector holds up the thread that set it.
                    val deciding = AccountState.Deciding(AccountState.Prompt.UseOtherAccountData)
                    tapUntil({ repository.state.value == deciding }) { Thread.sleep(10) }
                }
            earlier = fixture.scope.jobs()

            repository.signOut(removeData = false)
            signedIn.join()
            signOut.await().join()

            assertThat(fixture.auth.cached?.objectId).isEqualTo(OTHER_ACCOUNT_ID)
            assertThat(fixture.auth.signOuts.value).isEqualTo(0)
        }

    private fun CoroutineScope.jobs() = coroutineContext.job.children.toSet()

    private suspend fun signInAndRestart() {
        fixture.awaitState(AccountState.SignedOut)
        repository.signIn(fixture.activity)
        fixture.awaitState(AccountState.SignedIn(EMAIL))
        fixture.restart()
        fixture.awaitState(AccountState.SignedIn(EMAIL))
    }

    private suspend fun sessionEnded(): Pair<LocalUser?, UserPreferences?> {
        fixture.storeUserData()
        signInAndRestart()
        fixture.auth.silentFailure = AuthException.UiRequired()
        repository.profileShown().join()
        assertThat(repository.state.value).isEqualTo(AccountState.SignInAgain(EMAIL))
        return fixture.userData()
    }

    private fun assertStaysSignedInAfter(failure: AuthException) =
        runTest {
            signInAndRestart()
            fixture.auth.silentFailure = failure

            repository.profileShown().join()

            assertThat(repository.state.value).isEqualTo(AccountState.SignedIn(EMAIL))
            assertThat(fixture.auth.silentCalls.value).isEqualTo(1)
            assertThat(repository.message.value).isNull()
        }

    private fun assertEndedWithCached(cached: AuthAccount?) =
        runTest {
            signInAndRestart()
            fixture.auth.cached = cached

            repository.profileShown().join()

            assertThat(repository.state.value).isEqualTo(AccountState.SignInAgain(EMAIL))
            assertThat(fixture.auth.silentCalls.value).isEqualTo(0)
            assertThat(fixture.auth.loginHints).containsExactly(null)
        }
}
