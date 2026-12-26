package dk.rohden.denz.auth.data

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.device.DevicePreferences
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.user.LocalDataWiper
import dk.rohden.denz.data.user.LocalUser
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.AccountFixture
import dk.rohden.denz.testing.EMAIL
import dk.rohden.denz.testing.meResponse
import dk.rohden.denz.testing.tapUntil
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val SHORT_REMOVAL_WAIT_MILLIS = 1_000L

/** Sign-out on file-backed Room and DataStore, with a simulated process death at every step. */
@RunWith(RobolectricTestRunner::class)
class AccountRepositorySignOutTest {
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
    fun keepingTheDataSignsOutRemovesTheTokensAndChangesNoLocalData() =
        runTest {
            val before = signedInWithData()

            repository.signOut(removeData = false)

            fixture.awaitState(AccountState.SignedOut)
            awaitTokensRemoved()
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.device.observe().first()).isEqualTo(DevicePreferences(ThemePreference.DARK, true))
            val stored = fixture.stored()
            assertThat(stored[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
            assertThat(stored[AccountLinkStore.USERNAME_KEY]).isNull()
            assertThat(stored[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(repository.message.value).isNull()
            assertNoTokenAvailable()
        }

    @Test
    fun removingTheDataLeavesAFreshLocalUserAndKeepsTheTheme() =
        runTest {
            val before = signedInWithData()

            repository.signOut(removeData = true)

            fixture.awaitState(AccountState.SignedOut)
            awaitTokensRemoved()
            assertFreshAndSignedOut(before.first!!.id)
            assertThat(repository.message.value).isNull()
            assertNoTokenAvailable()
        }

    @Test
    fun signingOutWorksAtOnceWhileOffline() =
        runTest {
            val before = signedInWithData()
            fixture.online = false
            // The removal of the tokens does not hold the sign-out back.
            fixture.auth.signOutGate = CompletableDeferred()

            repository.signOut(removeData = false)

            fixture.awaitState(AccountState.SignedOut)
            assertThat(fixture.userData()).isEqualTo(before)
            fixture.auth.signOutGate!!.complete(Unit)
            awaitTokensRemoved()
        }

    @Test
    fun theSameAccountReturnsToKeptDataWithoutAPrompt() =
        runTest {
            val before = signedInWithData()
            repository.signOut(removeData = false)
            awaitTokensRemoved()

            repository.signIn(fixture.activity)

            fixture.awaitState(AccountState.SignedIn(EMAIL))
            assertThat(fixture.userData()).isEqualTo(before)
        }

    @Test
    fun signOutIsIgnoredUnlessSignedIn() =
        runTest {
            fixture.storeUserData()
            val before = fixture.userData()
            fixture.awaitState(AccountState.SignedOut)

            repository.signOut(removeData = true)

            assertThat(repository.state.value).isEqualTo(AccountState.SignedOut)
            repository.profileShown().join()
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.authClientRequests.get()).isEqualTo(0)
        }

    @Test
    fun aSignOutThatCannotBeStoredLeavesTheUserSignedInWithAMessage() =
        runTest {
            val before = signedInWithData()
            fixture.dataStore.failWrites = true

            listOf(false, true).forEach { removeData ->
                repository.signOut(removeData)

                assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.SignOutFailed)
                assertThat(repository.state.value).isEqualTo(AccountState.SignedIn(EMAIL))
                assertThat(fixture.userData()).isEqualTo(before)
                assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
                assertThat(fixture.auth.signOuts.value).isEqualTo(0)
                repository.messageHandled(repository.message.value!!.id)
            }
        }

    @Test
    fun aKillBeforeAKeepSignOutIsStoredLeavesTheUserSignedIn() = assertKillBeforeTheChoiceIsStored(removeData = false)

    @Test
    fun aKillBeforeARemovalIsStoredLeavesTheUserSignedIn() = assertKillBeforeTheChoiceIsStored(removeData = true)

    @Test
    fun aKillAfterAKeepSignOutIsStoredLeavesTheTokensForTheNextProfileVisit() =
        runTest {
            val before = signedInWithData()
            // Killed while the sign-in component was about to remove the account.
            fixture.auth.signOutGate = CompletableDeferred()
            repository.signOut(removeData = false)
            fixture.awaitState(AccountState.SignedOut)

            restartAndAssertTokensRemovedOffline()

            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
        }

    @Test
    fun aKillAfterTheTokensAreRemovedButBeforeThatIsStoredRepeatsTheRemoval() =
        runTest {
            val before = signedInWithData()
            val killed = CompletableDeferred<Unit>()
            fixture.dataStore.beforeWrite = {
                if (fixture.auth.signOuts.value == 1) {
                    killed.complete(Unit)
                    awaitKill()
                }
            }
            repository.signOut(removeData = false)
            killed.await()

            fixture.restart()
            fixture.awaitState(AccountState.SignedOut)
            repository.profileShown().join()

            assertThat(fixture.auth.signOuts.value).isEqualTo(2)
            assertThat(fixture.stored()[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY]).isNull()
            assertThat(fixture.userData()).isEqualTo(before)
        }

    @Test
    fun aKillRightAfterTheRemovalIsStoredFinishesItAtTheNextLaunch() =
        assertRemovalRecovered(
            arrange = { killed ->
                fixture.dataStore.afterWrite = { stored ->
                    if (stored[LocalDataWiper.REMOVAL_PENDING_KEY] == true) {
                        killed.complete(Unit)
                        awaitKill()
                    }
                }
            },
        )

    @Test
    fun aKillAfterTheTablesAreClearedFinishesTheRemovalAtTheNextLaunch() =
        assertRemovalRecovered(
            arrange = { killed ->
                fixture.dataStore.afterWrite = { stored ->
                    if (stored[LocalDataWiper.REMOVAL_PENDING_KEY] == true) {
                        fixture.database.clearAllTables()
                        killed.complete(Unit)
                        awaitKill()
                    }
                }
            },
        )

    @Test
    fun aKillBeforeTheRemovalIsMarkedDoneFinishesItAtTheNextLaunch() =
        assertRemovalRecovered(
            arrange = { killed ->
                fixture.dataStore.beforeWrite = { stored ->
                    if (stored[LocalDataWiper.REMOVAL_PENDING_KEY] == true) {
                        killed.complete(Unit)
                        awaitKill()
                    }
                }
            },
        )

    @Test
    fun aKillAfterTheRemovalButBeforeTheTokensAreGoneRemovesThemLater() =
        assertRemovalRecovered(
            arrange = { killed ->
                fixture.auth.signOutGate = CompletableDeferred()
                fixture.dataStore.afterWrite = { stored ->
                    if (stored[LocalDataWiper.REMOVAL_PENDING_KEY] == null &&
                        stored[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY] == true
                    ) {
                        killed.complete(Unit)
                    }
                }
            },
        )

    @Test
    fun anEditRightAfterAnInterruptedRemovalBelongsToTheNewUser() =
        runTest {
            val before = signedInWithData()
            val killed = CompletableDeferred<Unit>()
            fixture.dataStore.afterWrite = { stored ->
                if (stored[LocalDataWiper.REMOVAL_PENDING_KEY] == true) {
                    killed.complete(Unit)
                    awaitKill()
                }
            }
            repository.signOut(removeData = true)
            killed.await()

            fixture.restart()
            fixture.edits.name.save("Eva")

            fixture.edits.name.state
                .first { it.ready && it.value == "Eva" }
            val user = checkNotNull(fixture.localUser.observe().first { it?.displayName == "Eva" })
            assertThat(user.id).isNotEqualTo(before.first!!.id)
            assertThat(fixture.userData().second).isEqualTo(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
        }

    @Test
    fun aRefusedRemovalSignsOutAtOnceAndCompletesOnceTheStorageWorksAgain() =
        runTest {
            val before = signedInWithData()
            fixture.refuseRemoval()

            repository.signOut(removeData = true)

            // Signed out after the first failed attempt, with the message to show.
            fixture.awaitState(AccountState.SignedOut)
            assertThat(fixture.wiper.removalDelayed.value).isTrue()
            assertThat(repository.message.value).isNull()
            awaitTokensRemoved()
            assertThat(fixture.stored()[LocalDataWiper.REMOVAL_PENDING_KEY]).isEqualTo(true)
            assertThat(fixture.userData()).isEqualTo(before)

            // No restart and no action by the user.
            fixture.allowRemoval()
            awaitRemoved()

            assertFreshAndSignedOut(before.first!!.id)
            assertThat(fixture.wiper.removalDelayed.value).isFalse()
        }

    @Test
    fun aDelayedRemovalIsNoLongerReportedOnceItIsStoredAsDone() =
        runTest {
            signedInWithData()
            fixture.refuseRemoval()
            repository.signOut(removeData = true)
            fixture.awaitState(AccountState.SignedOut)
            val delayedOnceDone = CompletableDeferred<Boolean>()
            fixture.dataStore.afterWrite = { stored ->
                if (stored[LocalDataWiper.REMOVAL_PENDING_KEY] == null) {
                    delayedOnceDone.complete(fixture.wiper.removalDelayed.value)
                }
            }

            fixture.allowRemoval()

            assertThat(delayedOnceDone.await()).isFalse()
        }

    @Test
    fun aRemovalThatStillFailsAfterARestartKeepsBeingRepeated() =
        runTest {
            val before = signedInWithData()
            fixture.refuseRemoval()
            repository.signOut(removeData = true)
            awaitTokensRemoved()

            fixture.restart()

            fixture.awaitState(AccountState.SignedOut)
            assertThat(fixture.wiper.removalDelayed.value).isTrue()
            assertThat(fixture.stored()[LocalDataWiper.REMOVAL_PENDING_KEY]).isEqualTo(true)
            assertThat(fixture.userData()).isEqualTo(before)

            fixture.allowRemoval()
            awaitRemoved()

            assertFreshAndSignedOut(before.first!!.id)
        }

    @Test
    fun changesMadeWhileTheRemovalIsDelayedAreShownAtOnceAndStoredForTheNewUser() =
        runTest {
            val before = signedInWithData()
            fixture.refuseRemoval()
            repository.signOut(removeData = true)
            fixture.awaitState(AccountState.SignedOut)

            fixture.edits.name.save("Eva")
            fixture.edits.units.selectWeight(WeightUnit.KG)
            fixture.edits.units.selectDistance(DistanceUnit.MI)

            assertThat(
                fixture.edits.name.state.value.value,
            ).isEqualTo("Eva")
            assertThat(
                fixture.edits.units.state.value.value.distance,
            ).isEqualTo(DistanceUnit.MI)
            assertThat(fixture.userData()).isEqualTo(before)

            fixture.allowRemoval()
            fixture.drain()

            val (user, units) = fixture.userData()
            assertThat(checkNotNull(user).id).isNotEqualTo(before.first!!.id)
            assertThat(user.displayName).isEqualTo("Eva")
            assertThat(units).isEqualTo(UserPreferences(WeightUnit.KG, DistanceUnit.MI))

            // A later launch erases none of it.
            fixture.restart()
            assertThat(fixture.userData()).isEqualTo(user to units)
        }

    @Test
    fun changesHeldWhenTheAppIsClosedAreLostAndTheOldDataIsRemovedAtTheNextLaunch() =
        runTest {
            val before = signedInWithData()
            fixture.refuseRemoval()
            repository.signOut(removeData = true)
            awaitTokensRemoved()
            fixture.edits.name.save("Eva")

            fixture.kill()
            fixture.allowRemoval()
            fixture.restart()

            assertFreshAndSignedOut(before.first!!.id)
        }

    @Test
    fun aSecondRemovalIsWithdrawnAfterTheLimitWhileKeepingTheDataWorksAtOnce() =
        runTest {
            askToUseTheCloudData()
            fixture.refuseRemoval()
            repository.useCloudData()
            fixture.awaitState(AccountState.SignedIn(EMAIL))
            val before = fixture.userData()
            shortenRemovalWait()

            repository.signOut(removeData = true)

            assertThat(repository.state.value).isEqualTo(AccountState.SigningOut)
            assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.SignOutFailed)
            assertThat(repository.state.value).isEqualTo(AccountState.SignedIn(EMAIL))
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(fixture.userData()).isEqualTo(before)

            repository.signOut(removeData = false)

            fixture.awaitState(AccountState.SignedOut)
            assertThat(fixture.stored()[LocalDataWiper.REMOVAL_PENDING_KEY]).isEqualTo(true)

            fixture.allowRemoval()
            fixture.drain()

            // Had the withdrawn removal run now, it would have forgotten the account that kept the data.
            assertThat(fixture.stored()[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(fixture.stored()[LocalDataWiper.REMOVAL_PENDING_KEY]).isNull()
        }

    @Test
    fun aWithdrawnRemovalDoesNotSignOutLater() =
        runTest {
            askToUseTheCloudData()
            fixture.refuseRemoval()
            repository.useCloudData()
            fixture.awaitState(AccountState.SignedIn(EMAIL))
            shortenRemovalWait()

            repository.signOut(removeData = true)
            assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.SignOutFailed)

            fixture.allowRemoval()
            fixture.drain()

            assertThat(repository.state.value).isEqualTo(AccountState.SignedIn(EMAIL))
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(fixture.auth.signOuts.value).isEqualTo(0)
        }

    @Test
    fun signInWhileTheRemovalIsDelayedGivesUpAfterTheLimitAndNeedsNoNewPasscode() =
        runTest {
            val before = signedOutWithADelayedRemoval()
            shortenRemovalWait()

            repository.signIn(fixture.activity)

            assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.RemovalPending)
            assertThat(repository.state.value).isEqualTo(AccountState.SignedOut)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
            assertThat(fixture.userData()).isEqualTo(before)
            val passcodeSteps = fixture.auth.signIns.size

            fixture.allowRemoval()
            fixture.drain()
            fixture.wiper.removalWaitMillis = LocalDataWiper.REMOVAL_WAIT_MILLIS
            retryUntilAccepted()

            fixture.awaitState(AccountState.SignedIn(EMAIL))
            assertThat(fixture.auth.signIns.size).isEqualTo(passcodeSteps)
        }

    @Test
    fun aRemovalThatSucceedsDuringSignInDoesNotCountTheOldData() =
        runTest {
            val before = signedOutWithADelayedRemoval()
            fixture.me.answer = { meResponse(ACCOUNT_ID, hasCloudData = true) }

            repository.signIn(fixture.activity)
            fixture.awaitState(AccountState.SigningIn)
            fixture.allowRemoval()

            // Old data that counted would bring up the conflict prompt instead.
            fixture.awaitState(AccountState.SignedIn(EMAIL))
            assertThat(fixture.userData().first?.id).isNotEqualTo(before.first!!.id)
            assertThat(fixture.userData().first?.displayName).isNull()
        }

    @Test
    fun changesMadeWhileTheRemovalIsDelayedCountAsLocalData() =
        runTest {
            signedOutWithADelayedRemoval()
            fixture.me.answer = { meResponse(ACCOUNT_ID, hasCloudData = true) }
            fixture.edits.name.save("Eva")

            repository.signIn(fixture.activity)
            fixture.awaitState(AccountState.SigningIn)
            fixture.allowRemoval()

            fixture.awaitState(AccountState.Deciding(AccountState.Prompt.CloudOrStay))
            assertThat(fixture.userData().first?.displayName).isEqualTo("Eva")
        }

    // Checks the app's limit, then shortens it so that no test sits through it.
    private fun shortenRemovalWait() {
        assertThat(fixture.wiper.removalWaitMillis).isEqualTo(15_000L)
        fixture.wiper.removalWaitMillis = SHORT_REMOVAL_WAIT_MILLIS
    }

    private suspend fun signedOutWithADelayedRemoval(): Pair<LocalUser?, UserPreferences?> {
        val before = signedInWithData()
        fixture.refuseRemoval()
        repository.signOut(removeData = true)
        awaitTokensRemoved()
        return before
    }

    private suspend fun askToUseTheCloudData() {
        fixture.storeUserData()
        fixture.awaitState(AccountState.SignedOut)
        fixture.me.answer = { meResponse(ACCOUNT_ID, hasCloudData = true) }
        repository.signIn(fixture.activity)
        fixture.awaitState(AccountState.Deciding(AccountState.Prompt.CloudOrStay))
    }

    // A tap is ignored while the previous attempt is still finishing.
    private fun retryUntilAccepted() {
        tapUntil({ repository.state.value != AccountState.SignedOut }) { repository.retry(fixture.activity) }
    }

    private suspend fun awaitRemoved() {
        fixture.awaitStored { it[LocalDataWiper.REMOVAL_PENDING_KEY] == null }
    }

    private suspend fun signedInWithData(): Pair<LocalUser?, UserPreferences?> {
        fixture.storeUserData()
        fixture.awaitState(AccountState.SignedOut)
        repository.signIn(fixture.activity)
        fixture.awaitState(AccountState.SignedIn(EMAIL))
        return fixture.userData()
    }

    private fun assertKillBeforeTheChoiceIsStored(removeData: Boolean) =
        runTest {
            val before = signedInWithData()
            val killed = CompletableDeferred<Unit>()
            fixture.dataStore.beforeWrite = {
                killed.complete(Unit)
                awaitKill()
            }
            repository.signOut(removeData)
            killed.await()

            fixture.restart()

            fixture.awaitState(AccountState.SignedIn(EMAIL))
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(fixture.stored()[LocalDataWiper.REMOVAL_PENDING_KEY]).isNull()
            repository.profileShown().join()
            assertThat(fixture.auth.signOuts.value).isEqualTo(0)
        }

    private fun assertRemovalRecovered(arrange: (CompletableDeferred<Unit>) -> Unit) =
        runTest {
            val before = signedInWithData()
            val killed = CompletableDeferred<Unit>()
            arrange(killed)
            repository.signOut(removeData = true)
            killed.await()

            restartAndAssertTokensRemovedOffline()

            assertFreshAndSignedOut(before.first!!.id)
        }

    private suspend fun restartAndAssertTokensRemovedOffline() {
        fixture.restart()
        fixture.auth.signOutGate = null
        fixture.online = false
        fixture.awaitState(AccountState.SignedOut)
        assertThat(fixture.stored()[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY]).isEqualTo(true)
        assertThat(fixture.auth.signOuts.value).isEqualTo(0)

        repository.profileShown().join()

        assertThat(repository.state.value).isEqualTo(AccountState.SignedOut)
        assertThat(fixture.auth.signOuts.value).isEqualTo(1)
        assertThat(fixture.stored()[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY]).isNull()
        assertNoTokenAvailable()
    }

    private suspend fun assertFreshAndSignedOut(oldId: String) {
        val (user, units) = fixture.userData()
        assertThat(checkNotNull(user).id).isNotEqualTo(oldId)
        assertThat(user.displayName).isNull()
        assertThat(units).isEqualTo(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
        assertThat(fixture.device.observe().first()).isEqualTo(DevicePreferences(ThemePreference.DARK, false))
        val stored = fixture.stored()
        assertThat(stored[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
        assertThat(stored[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY]).isNull()
        assertThat(stored[LocalDataWiper.REMOVAL_PENDING_KEY]).isNull()
    }

    private suspend fun awaitTokensRemoved() {
        fixture.auth.signOuts.first { it == 1 }
        fixture.awaitStored { it[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY] == null }
    }

    private suspend fun assertNoTokenAvailable() {
        assertThat(fixture.auth.cached).isNull()
        assertThat(
            runCatching { fixture.auth.acquireTokenSilent() },
        ).isFailure().isInstanceOf<AuthException.UiRequired>()
        assertThat(fixture.me.bearers.filter { it == "Bearer token-silent" }).isEmpty()
    }

    // The process is gone: nothing after this runs, and the next restart cancels it.
    private suspend fun awaitKill(): Nothing {
        CompletableDeferred<Unit>().await()
        error("unreachable")
    }
}
