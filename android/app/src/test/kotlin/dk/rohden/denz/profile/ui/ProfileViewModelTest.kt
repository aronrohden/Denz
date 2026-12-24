package dk.rohden.denz.profile.ui

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.auth.ui.SignOutChoice
import dk.rohden.denz.data.user.DisplayNameRejection
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.testing.FakeProfileAccount
import dk.rohden.denz.testing.FakeProfileUser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {
    @Test
    fun withoutANameTheStateHasNoNameAndNoInitial() =
        runTest {
            val viewModel = profileViewModel(FakeProfileUser(displayName = null))
            runCurrent()

            assertThat(viewModel.uiState.value)
                .isEqualTo(ProfileUiState(displayName = null, avatarInitial = null, nameReady = true))
        }

    @Test
    fun theStateBeforeTheLocalUserIsStoredIsTheNoNameState() =
        runTest {
            val viewModel = profileViewModel(FakeProfileUser(displayName = "Aron"))

            assertThat(viewModel.uiState.value).isEqualTo(ProfileUiState())
        }

    @Test
    fun aNameShowsItsFirstLetterAsTheInitial() =
        runTest {
            val viewModel = profileViewModel(FakeProfileUser(displayName = "Aron Rohden"))
            runCurrent()

            assertThat(viewModel.uiState.value).isEqualTo(ProfileUiState("Aron Rohden", "A", nameReady = true))
        }

    @Test
    fun theInitialIsUpperCasedAndKeepsNonLatinLetters() {
        assertThat(avatarInitial("aron", Locale.ENGLISH)).isEqualTo("A")
        assertThat(avatarInitial("øl", Locale.ENGLISH)).isEqualTo("Ø")
        assertThat(avatarInitial("Åse", Locale.ENGLISH)).isEqualTo("Å")
        assertThat(avatarInitial("李小龍", Locale.ENGLISH)).isEqualTo("李")
        assertThat(avatarInitial("ßeta", Locale.ENGLISH)).isEqualTo("S")
    }

    @Test
    fun theInitialIsUpperCasedPerTheDeviceLocale() {
        assertThat(avatarInitial("istanbul", Locale.forLanguageTag("tr"))).isEqualTo("İ")
        assertThat(avatarInitial("istanbul", Locale.ENGLISH)).isEqualTo("I")
    }

    @Test
    fun aNameStartingWithAnEmojiOrSymbolHasNoInitialButKeepsItsName() =
        runTest {
            val viewModel = profileViewModel(FakeProfileUser(displayName = "💪 Aron"))
            runCurrent()

            assertThat(viewModel.uiState.value).isEqualTo(ProfileUiState("💪 Aron", null, nameReady = true))
            assertThat(avatarInitial("-Aron", Locale.ENGLISH)).isNull()
            assertThat(avatarInitial("7 Aron", Locale.ENGLISH)).isNull()
            assertThat(avatarInitial(null, Locale.ENGLISH)).isNull()
        }

    @Test
    fun anAcceptedNameShowsAtOnceAndIsWrittenWithoutWaitingForADebounce() =
        runTest {
            val user = FakeProfileUser(displayName = "Aron")
            val viewModel = profileViewModel(user)
            runCurrent()

            val result = viewModel.saveDisplayName("Aron R")

            assertThat(result).isEqualTo(DisplayNameResult.Accepted("Aron R"))
            assertThat(viewModel.uiState.value.displayName).isEqualTo("Aron R")
            runCurrent()
            assertThat(user.writes).containsExactly("Aron R")
        }

    @Test
    fun everyAcceptedValueIsWrittenInTheOrderItWasTyped() =
        runTest {
            val user = FakeProfileUser(displayName = null)
            val viewModel = profileViewModel(user)
            runCurrent()

            listOf("A", "Ar", "Aro", "Aron").forEach { viewModel.saveDisplayName(it) }
            runCurrent()

            assertThat(user.writes).containsExactly("A", "Ar", "Aro", "Aron")
            assertThat(viewModel.uiState.value).isEqualTo(ProfileUiState("Aron", "A", nameReady = true))
        }

    @Test
    fun theNameIsTrimmedBeforeItIsShownAndWritten() =
        runTest {
            val user = FakeProfileUser(displayName = null)
            val viewModel = profileViewModel(user)
            runCurrent()

            viewModel.saveDisplayName("  Aron  ")
            runCurrent()

            assertThat(user.writes).containsExactly("Aron")
            assertThat(viewModel.uiState.value.displayName).isEqualTo("Aron")
        }

    @Test
    fun clearingTheNameWritesNoName() =
        runTest {
            val user = FakeProfileUser(displayName = "Aron")
            val viewModel = profileViewModel(user)
            runCurrent()

            assertThat(viewModel.saveDisplayName("   ")).isEqualTo(DisplayNameResult.Accepted(null))
            runCurrent()

            assertThat(user.writes).containsExactly(null)
            assertThat(viewModel.uiState.value).isEqualTo(ProfileUiState(null, null, nameReady = true))
        }

    @Test
    fun aFortyOneCodePointNameIsRefusedWithoutAWriteAndKeepsTheStoredName() =
        runTest {
            val user = FakeProfileUser(displayName = "Aron")
            val viewModel = profileViewModel(user)
            runCurrent()

            val result = viewModel.saveDisplayName("💪".repeat(41))
            runCurrent()

            assertThat(result).isEqualTo(DisplayNameResult.Rejected(DisplayNameRejection.TOO_LONG))
            assertThat(user.writes).isEmpty()
            assertThat(viewModel.uiState.value.displayName).isEqualTo("Aron")
        }

    @Test
    fun aLineBreakOrControlCharacterIsRefusedWithoutAWriteAndKeepsTheStoredName() =
        runTest {
            val user = FakeProfileUser(displayName = "Aron")
            val viewModel = profileViewModel(user)
            runCurrent()

            val lineBreak = viewModel.saveDisplayName("Aron\nRohden")
            val control = viewModel.saveDisplayName("Aron\u0007")
            runCurrent()

            assertThat(lineBreak).isEqualTo(DisplayNameResult.Rejected(DisplayNameRejection.LINE_BREAK))
            assertThat(control).isEqualTo(DisplayNameResult.Rejected(DisplayNameRejection.CONTROL_CHARACTER))
            assertThat(user.writes).isEmpty()
            assertThat(viewModel.uiState.value.displayName).isEqualTo("Aron")
        }

    @Test
    fun aNameChangedElsewhereUpdatesTheState() =
        runTest {
            val user = FakeProfileUser(displayName = null)
            val viewModel = profileViewModel(user)
            runCurrent()

            user.changeElsewhere("Søren 💪")
            runCurrent()

            assertThat(viewModel.uiState.value).isEqualTo(ProfileUiState("Søren 💪", "S", nameReady = true))
        }

    @Test
    fun aStoredValueArrivingWhileAWriteIsPendingDoesNotReplaceTheTypedName() =
        runTest {
            val user = FakeProfileUser(displayName = "Aron")
            val viewModel = profileViewModel(user)
            runCurrent()
            user.gate = CompletableDeferred()

            viewModel.saveDisplayName("Aron R")
            runCurrent()
            user.changeElsewhere("Aron")
            runCurrent()

            assertThat(viewModel.uiState.value.displayName).isEqualTo("Aron R")

            user.gate?.complete(Unit)
            runCurrent()

            assertThat(viewModel.uiState.value.displayName).isEqualTo("Aron R")
        }

    @Test
    fun aFirstObservationReadBeforeTheCommitCannotReplaceTheAcceptedName() =
        runTest {
            val user = FakeProfileUser(displayName = "Stored")
            val releaseFirstRead = CompletableDeferred<Unit>()
            var firstCollection = true
            val delayedUser =
                object : ProfileUser by user {
                    override fun observe() =
                        flow {
                            if (firstCollection) {
                                firstCollection = false
                                val snapshot = user.observe().first()
                                releaseFirstRead.await()
                                emit(snapshot)
                            }
                            user.observe().collect { value -> emit(value) }
                        }
                }
            val viewModel = profileViewModel(delayedUser)
            runCurrent()

            viewModel.saveDisplayName("Accepted")
            runCurrent()
            assertThat(viewModel.uiState.value.displayName).isEqualTo("Accepted")

            viewModel.uiState.test {
                assertThat(awaitItem()).isEqualTo(ProfileUiState("Accepted", "A", nameReady = true))
                releaseFirstRead.complete(Unit)
                runCurrent()
                expectNoEvents()
            }
        }

    @Test
    fun aFailedWriteShowsTheStoredNameAgain() =
        runTest {
            val user = FakeProfileUser(displayName = "Aron")
            val viewModel = profileViewModel(user)
            runCurrent()
            user.failure = IllegalStateException("disk full")

            viewModel.saveDisplayName("Aron R")
            assertThat(viewModel.uiState.value.displayName).isEqualTo("Aron R")
            runCurrent()

            assertThat(viewModel.uiState.value.displayName).isEqualTo("Aron")
        }

    @Test
    fun signOutAsksEveryTimeWithKeepingTheDataSelected() =
        runTest {
            val account = FakeProfileAccount(AccountState.SignedIn("aron@example.com"))
            val viewModel = profileViewModel(FakeProfileUser("Aron"), account)
            runCurrent()

            viewModel.askSignOut()
            assertThat(viewModel.uiState.value.signOut).isEqualTo(SignOutChoice.Keep)
            viewModel.chooseSignOut(SignOutChoice.Remove)
            assertThat(viewModel.uiState.value.signOut).isEqualTo(SignOutChoice.Remove)
            viewModel.chooseSignOut(null)
            assertThat(viewModel.uiState.value.signOut).isNull()
            viewModel.askSignOut()

            assertThat(viewModel.uiState.value.signOut).isEqualTo(SignOutChoice.Keep)
            assertThat(account.calls).isEmpty()
        }

    @Test
    fun confirmingSignsOutWithTheChoiceAndClosesTheDialog() =
        runTest {
            val account = FakeProfileAccount(AccountState.SignInAgain("aron@example.com"))
            val viewModel = profileViewModel(FakeProfileUser("Aron"), account)
            runCurrent()

            viewModel.askSignOut()
            viewModel.confirmSignOut()
            viewModel.askSignOut()
            viewModel.chooseSignOut(SignOutChoice.Remove)
            viewModel.confirmSignOut()
            viewModel.confirmSignOut()

            assertThat(account.calls).containsExactly("signOut removeData=false", "signOut removeData=true")
            assertThat(viewModel.uiState.value.signOut).isNull()
        }

    @Test
    fun theSignOutDialogClosesWhenTheUserIsNoLongerSignedIn() =
        runTest {
            val account = FakeProfileAccount(AccountState.SignedIn("aron@example.com"))
            val viewModel = profileViewModel(FakeProfileUser("Aron"), account)
            runCurrent()
            viewModel.askSignOut()

            account.state.value = AccountState.SignedOut
            runCurrent()

            assertThat(viewModel.uiState.value.signOut).isNull()
        }

    private fun TestScope.profileViewModel(
        user: ProfileUser,
        account: ProfileAccount = FakeProfileAccount(AccountState.Loading),
    ) = ProfileViewModel(
        user,
        account,
        applicationScope = backgroundScope,
        observationScope = backgroundScope,
    )
}
