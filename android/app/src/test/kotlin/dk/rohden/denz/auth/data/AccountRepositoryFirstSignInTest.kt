package dk.rohden.denz.auth.data

import assertk.assertThat
import assertk.assertions.isEqualTo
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
import dk.rohden.denz.testing.OTHER_ACCOUNT_ID
import dk.rohden.denz.testing.httpError
import dk.rohden.denz.testing.meResponse
import dk.rohden.denz.testing.tapUntil
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

/** The first-sign-in outcomes on file-backed Room and DataStore. */
@RunWith(RobolectricTestRunner::class)
class AccountRepositoryFirstSignInTest {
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
    fun signingInToAnAccountBeingDeletedStaysSignedOutWithTheDataUnchanged() =
        runTest {
            fixture.storeUserData()
            val before = fixture.userData()
            fixture.me.answer = { throw httpError(410) }

            signIn()

            assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.SignInToDeletedAccount)
            assertThat(repository.state.value).isEqualTo(AccountState.SignedOut)
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
            assertThat(fixture.auth.cached).isNull()
            assertThat(fixture.auth.signOuts.value).isEqualTo(1)
        }

    @Test
    fun aNewAccountKeepsTheLocalUserAndAllItsData() =
        runTest {
            fixture.storeUserData()
            val before = fixture.userData()

            signIn()

            fixture.awaitState(AccountState.SignedIn(EMAIL))
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(before.first?.displayName).isEqualTo("Aron")
        }

    @Test
    fun aNewAccountOnAFreshInstallIsSignedInWithoutAPrompt() =
        runTest {
            val before = fixture.userData()

            signIn()

            fixture.awaitState(AccountState.SignedIn(EMAIL))
            assertThat(fixture.userData()).isEqualTo(before)
        }

    @Test
    fun cloudDataWithoutLocalDataReplacesTheAutomaticRecordsWithoutAPrompt() =
        runTest {
            val before = checkNotNull(fixture.userData().first)
            cloudData()

            signIn()

            fixture.awaitState(AccountState.SignedIn(EMAIL))
            val (user, units) = fixture.userData()
            assertThat(checkNotNull(user).id).isNotEqualTo(before.id)
            assertThat(units).isEqualTo(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
        }

    @Test
    fun aNameSetWhileSignInWasFinishingIsKeptAndAsksAboutTheConflict() =
        runTest {
            fixture.awaitState(AccountState.SignedOut)
            fixture.me.answer = {
                // Runs before the next read of the link, which is after the first local-data check.
                fixture.dataStore.beforeNextRead = { fixture.edits.name.save("Eva") }
                meResponse(ACCOUNT_ID, hasCloudData = true)
            }

            repository.signIn(fixture.activity)

            fixture.awaitState(AccountState.Deciding(AccountState.Prompt.CloudOrStay))
            assertThat(
                fixture.userData().first?.displayName,
            ).isEqualTo("Eva")
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
        }

    @Test
    fun anUnreadablePreviousAccountFailsTheSignInAndLinksNothing() =
        runTest {
            fixture.storeUserData()
            fixture.store { it[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY] = OTHER_ACCOUNT_ID }
            val before = fixture.userData()
            fixture.awaitState(AccountState.SignedOut)
            fixture.me.answer = {
                // The next read of the device preferences is the one of the previous account.
                fixture.dataStore.beforeNextRead = { throw IOException("unreadable") }
                meResponse(ACCOUNT_ID, hasCloudData = false)
            }

            repository.signIn(fixture.activity)

            assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.Failed)
            assertThat(repository.state.value).isEqualTo(AccountState.SignedOut)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
            assertThat(fixture.stored()[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY]).isEqualTo(OTHER_ACCOUNT_ID)
            assertThat(fixture.userData()).isEqualTo(before)
        }

    @Test
    fun choosingTheCloudDataRemovesAllLocalDataAndSignsIn() =
        runTest {
            val oldId = askAboutTheConflict()

            repository.useCloudData()

            fixture.awaitState(AccountState.SignedIn(EMAIL))
            val (user, units) = fixture.userData()
            assertThat(checkNotNull(user).id).isNotEqualTo(oldId)
            assertThat(user.displayName).isNull()
            assertThat(units).isEqualTo(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
            assertThat(fixture.device.observe().first()).isEqualTo(DevicePreferences(ThemePreference.DARK, false))
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
        }

    @Test
    fun stayingSignedOutChangesNothingRemovesTheAccountAndAsksAgainNextTime() =
        runTest {
            askAboutTheConflict()
            val before = fixture.userData()

            repository.staySignedOut()

            assertThat(repository.state.value).isEqualTo(AccountState.SignedOut)
            fixture.auth.signOuts.first { it == 1 }
            fixture.awaitStored { it[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY] == null }
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()

            signInUntilAccepted()
            fixture.awaitState(AccountState.Deciding(AccountState.Prompt.CloudOrStay))
        }

    @Test
    fun aFailedRemovalOfTheAccountKeepsTheCleanupPending() =
        runTest {
            askAboutTheConflict()
            fixture.auth.signOutFailure = AuthException.Failed()

            repository.staySignedOut()
            // Accepted only after the removal attempt is over.
            signInUntilAccepted()
            fixture.awaitState(AccountState.Deciding(AccountState.Prompt.CloudOrStay))

            assertThat(fixture.stored()[AccountLinkStore.TOKEN_CLEANUP_PENDING_KEY]).isEqualTo(true)
        }

    @Test
    fun aDatabaseThatRefusesTheRemovalSignsInSaysSoAndRemovesLater() =
        runTest {
            val oldId = askAboutTheConflict()
            fixture.refuseRemoval()

            repository.useCloudData()

            fixture.awaitState(AccountState.SignedIn(EMAIL))
            assertThat(fixture.wiper.removalDelayed.value).isTrue()
            assertThat(repository.message.value).isNull()
            assertThat(fixture.stored()[LocalDataWiper.REMOVAL_PENDING_KEY]).isEqualTo(true)
            assertThat(fixture.userData().first?.id).isEqualTo(oldId)

            fixture.allowRemoval()
            fixture.drain()

            val (user, units) = fixture.userData()
            assertThat(checkNotNull(user).id).isNotEqualTo(oldId)
            assertThat(user.displayName).isNull()
            assertThat(units).isEqualTo(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
            assertThat(fixture.stored()[LocalDataWiper.REMOVAL_PENDING_KEY]).isNull()
        }

    @Test
    fun aChoiceThatCannotBeStoredStaysSignedOutWithAllData() =
        runTest {
            askAboutTheConflict()
            val before = fixture.userData()
            fixture.dataStore.failWrites = true

            repository.useCloudData()

            assertThat(fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.Failed)
            assertThat(repository.state.value).isEqualTo(AccountState.SignedOut)
            assertThat(fixture.userData()).isEqualTo(before)
        }

    @Test
    fun anotherAccountsDataIsNotHandedOverWithoutAsking() =
        runTest {
            val before = askAboutAnotherAccountsData()

            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
        }

    @Test
    fun usingAnotherAccountsDataWithTheNewAccountKeepsItUnchanged() =
        runTest {
            val before = askAboutAnotherAccountsData()

            repository.useWithThisAccount()

            fixture.awaitState(AccountState.SignedIn(EMAIL))
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
            assertThat(fixture.stored()[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY]).isNull()
        }

    @Test
    fun decliningAnotherAccountsDataChangesNothing() =
        runTest {
            val before = askAboutAnotherAccountsData()

            repository.staySignedOut()

            fixture.auth.signOuts.first { it == 1 }
            assertThat(repository.state.value).isEqualTo(AccountState.SignedOut)
            assertThat(fixture.userData()).isEqualTo(before)
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isNull()
            assertThat(fixture.stored()[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY]).isEqualTo(OTHER_ACCOUNT_ID)
        }

    @Test
    fun theSameAccountSigningBackInIsNotAsked() = assertSameAccountIsNotAsked(hasCloudData = false)

    @Test
    fun theSameAccountWithCloudDataAndKeptLocalDataIsNotAsked() = assertSameAccountIsNotAsked(hasCloudData = true)

    @Test
    fun anotherAccountWithCloudDataAsksAboutTheConflict() =
        runTest {
            fixture.storeUserData()
            usedBefore(OTHER_ACCOUNT_ID)
            cloudData()

            signIn()

            fixture.awaitState(AccountState.Deciding(AccountState.Prompt.CloudOrStay))
        }

    @Test
    fun aChoiceForAPromptThatIsNotShownDoesNothing() =
        runTest {
            val before = askAboutAnotherAccountsData()

            repository.useCloudData()

            assertThat(repository.state.value)
                .isEqualTo(AccountState.Deciding(AccountState.Prompt.UseOtherAccountData))
            assertThat(fixture.userData()).isEqualTo(before)
        }

    private fun assertSameAccountIsNotAsked(hasCloudData: Boolean) =
        runTest {
            fixture.storeUserData()
            usedBefore(ACCOUNT_ID)
            val before = fixture.userData()
            if (hasCloudData) cloudData()

            signIn()

            fixture.awaitState(AccountState.SignedIn(EMAIL))
            assertThat(fixture.userData()).isEqualTo(before)
        }

    private fun cloudData() {
        fixture.me.answer = { meResponse(ACCOUNT_ID, hasCloudData = true) }
    }

    private suspend fun usedBefore(accountId: String) {
        fixture.store { it[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY] = accountId }
    }

    private suspend fun signIn() {
        fixture.awaitState(AccountState.SignedOut)
        repository.signIn(fixture.activity)
    }

    // A tap is ignored while the previous attempt is still finishing, so tap until the page opens again.
    private fun signInUntilAccepted() {
        val before = fixture.auth.signIns.size
        tapUntil({ fixture.auth.signIns.size > before }) { repository.signIn(fixture.activity) }
    }

    private suspend fun askAboutTheConflict(): String {
        fixture.storeUserData()
        val oldId = checkNotNull(fixture.userData().first).id
        cloudData()
        signIn()
        fixture.awaitState(AccountState.Deciding(AccountState.Prompt.CloudOrStay))
        return oldId
    }

    private suspend fun askAboutAnotherAccountsData(): Pair<LocalUser?, UserPreferences?> {
        fixture.storeUserData()
        usedBefore(OTHER_ACCOUNT_ID)
        val before = fixture.userData()
        signIn()
        fixture.awaitState(AccountState.Deciding(AccountState.Prompt.UseOtherAccountData))
        return before
    }
}
