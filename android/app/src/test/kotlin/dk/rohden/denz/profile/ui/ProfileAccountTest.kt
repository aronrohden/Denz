package dk.rohden.denz.profile.ui

import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.auth.ui.ACCOUNT_PROGRESS_TAG
import dk.rohden.denz.auth.ui.ACCOUNT_STATUS_TAG
import dk.rohden.denz.auth.ui.accountIconTag
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.FakeProfileAccount
import dk.rohden.denz.testing.FakeProfileUser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

private const val CONFLICT_TITLE = "This account already has cloud data"
private const val USE_CLOUD = "Use my cloud data (local data will be lost)"
private const val STAY = "Stay signed out"
private const val OTHER_TITLE = "Use this data with the new account?"
private const val USE_WITH_ACCOUNT = "Use it with this account"
private const val KEEP = "Keep data on this device"
private const val REMOVE = "Remove data from this device"
private const val WARNING = "Data that isn't in the cloud is deleted for good."

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ProfileAccountTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val account = FakeProfileAccount()
    private val restoration = StateRestorationTester(rule)
    private var deletionsOpened = 0

    @Before
    fun resetFontScale() {
        RuntimeEnvironment.setFontScale(1f)
    }

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun tappingSignInAsksToSignInFromTheCurrentActivity() {
        show()

        rule.onNodeWithText("Sign in").performClick()

        assertThat(account.calls).containsExactly("signIn")
        assertThat(account.activities.single()).isEqualTo(rule.activity)
    }

    @Test
    fun beforeTheStoredStateIsReadTheSectionKeepsItsHeightWithoutStatusOrButton() {
        account.state.value = AccountState.Loading
        show()
        val loadingTop = dataTitleTop()

        rule.onAllNodesWithText("Sign in").assertCountEquals(0)
        rule.onAllNodesWithText("Local only").assertCountEquals(0)
        account.state.value = AccountState.SignedOut

        rule.onNodeWithText("Sign in").assertIsDisplayed()
        assertThat(dataTitleTop()).isEqualTo(loadingTop)
    }

    @Test
    fun signingInShowsInlineProgressWithoutButtons() {
        account.state.value = AccountState.SigningIn
        show()

        rule.onNodeWithText("Signing in…").assertIsDisplayed()
        rule.onNodeWithTag(ACCOUNT_PROGRESS_TAG).assertIsDisplayed()
        assertNoAccountButtons()
    }

    @Test
    fun signingOutShowsInlineProgressWithoutButtons() {
        account.state.value = AccountState.SigningOut
        show()

        rule.onNodeWithText("Signing out…").assertIsDisplayed()
        rule.onNodeWithTag(ACCOUNT_PROGRESS_TAG).assertIsDisplayed()
        assertNoAccountButtons()
    }

    @Test
    fun signedInShowsTheStatusWithItsIconTheAddressAndSignOut() {
        account.state.value = AccountState.SignedIn("aron@example.com")
        show()

        rule.onNodeWithTag(accountIconTag(DenzIcons.SignedIn), useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Signed in").assertIsDisplayed()
        rule.onNodeWithText("Sign out").assertIsDisplayed()
        rule.onAllNodesWithText("Sign in").assertCountEquals(0)
    }

    @Test
    fun talkBackReadsTheSignedInStatusAndTheAddressAsOneElement() {
        account.state.value = AccountState.SignedIn("aron@example.com")
        show()

        val status = rule.onNodeWithTag(ACCOUNT_STATUS_TAG).fetchSemanticsNode()

        assertThat(status.config[SemanticsProperties.Text].map { it.text })
            .containsExactly("Signed in", "aron@example.com")
    }

    @Test
    fun signedInWithoutAKnownAddressSaysSignedInAlone() {
        account.state.value = AccountState.SignedIn(null)
        show()

        val status = rule.onNodeWithTag(ACCOUNT_STATUS_TAG).fetchSemanticsNode()

        assertThat(status.config[SemanticsProperties.Text].map { it.text }).containsExactly("Signed in")
    }

    @Test
    fun anEndedSessionOffersSignInAgainAndSignOut() {
        account.state.value = AccountState.SignInAgain("aron@example.com")
        show()

        rule.onNodeWithTag(accountIconTag(DenzIcons.SignInAgain), useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Your session ended. Sign in again to keep your account connected.").assertIsDisplayed()
        rule.onNodeWithText("Sign out").assertIsDisplayed()
        rule
            .onNode(
                hasClickAction() and
                    androidx.compose.ui.test
                        .hasText("Sign in again"),
            ).performClick()

        assertThat(account.calls).containsExactly("signIn")
    }

    @Test
    fun signedInOffersDeleteAccountWhichOnlyAsksToOpenIt() {
        account.state.value = AccountState.SignedIn("aron@example.com")
        show()

        val delete = rule.onNode(hasText("Delete account") and hasClickAction()).assertIsDisplayed()
        assertThat(delete.fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text })
            .containsExactly("Delete account")
        delete.performClick()

        assertThat(deletionsOpened).isEqualTo(1)
        assertThat(account.calls).isEmpty()
    }

    @Test
    fun anEndedSessionOffersDeleteAccountToo() {
        account.state.value = AccountState.SignInAgain("aron@example.com")
        show()

        rule.onNode(hasText("Delete account") and hasClickAction()).assertIsDisplayed().performClick()

        assertThat(deletionsOpened).isEqualTo(1)
    }

    @Test
    fun signedOutOffersNoDeleteAccount() {
        show()

        rule.onNodeWithText("Sign in").assertIsDisplayed()
        rule.onAllNodesWithText("Delete account").assertCountEquals(0)
    }

    @Test
    fun whileDeletingProfileShowsProgressWithoutButtons() {
        account.state.value = AccountState.Deleting()
        show()

        rule.onNodeWithText("Deleting account").assertIsDisplayed()
        rule.onNodeWithTag(ACCOUNT_PROGRESS_TAG).assertIsDisplayed()
        assertNoAccountButtons()
    }

    @Test
    fun aDeletionWaitingForAConnectionSaysSoWithoutButtons() {
        account.state.value = AccountState.Deleting(AccountState.WaitingFor.Connection)
        show()

        rule.onNodeWithText("Deleting account").assertIsDisplayed()
        rule.onNodeWithText("Waiting for a connection").assertIsDisplayed()
        rule.onAllNodesWithText("Sign in to continue").assertCountEquals(0)
        assertNoAccountButtons()
    }

    @Test
    fun aDeletionNeedingASignInOffersToContinue() {
        account.state.value = AccountState.Deleting(AccountState.WaitingFor.SignIn)
        show()

        rule.onNodeWithText("Deleting account").assertIsDisplayed()
        rule.onNode(hasText("Sign in to continue") and hasClickAction()).performClick()

        assertThat(account.calls).containsExactly("signInToContinueDeletion")
        assertThat(account.activities.single()).isEqualTo(rule.activity)
        assertNoDeletionWayOut()
    }

    @Test
    fun aFailedDeletionShowsTheErrorAndOffersToTryAgain() {
        account.state.value = AccountState.Deleting(AccountState.WaitingFor.Error)
        show()

        rule.onNodeWithText("Couldn't delete your account. Try again.").assertIsDisplayed()
        rule.onNode(hasText("Try again") and hasClickAction()).performClick()

        assertThat(account.calls).containsExactly("retryDeletion")
        assertNoDeletionWayOut()
    }

    private fun assertNoDeletionWayOut() {
        listOf("Delete account", "Sign out", "Cancel").forEach { rule.onAllNodesWithText(it).assertCountEquals(0) }
    }

    @Test
    fun theConflictPromptOffersTheCloudDataAndStayingSignedOutOnly() {
        account.state.value = AccountState.Deciding(AccountState.Prompt.CloudOrStay)
        show()

        rule.onNodeWithText(CONFLICT_TITLE).assertIsDisplayed()
        rule.onAllNodes(hasClickAction() and hasAnyAncestor(isDialog())).assertCountEquals(2)
        rule.onAllNodes(isNotEnabled() and hasAnyAncestor(isDialog())).assertCountEquals(0)
        rule.onAllNodesWithText("Export", substring = true, ignoreCase = true).fetchSemanticsNodes().let {
            assertThat(it.filter { node -> node.config.contains(SemanticsActions.OnClick) }).isEmpty()
        }
        rule.onAllNodesWithText("Export local data first").assertCountEquals(0)

        rule.onNodeWithText(USE_CLOUD).performClick()
        rule.onNodeWithText(STAY).performClick()

        assertThat(account.calls).containsExactly("useCloudData", "staySignedOut")
    }

    @Test
    fun theOtherAccountPromptAsksWhetherToUseTheData() {
        account.state.value = AccountState.Deciding(AccountState.Prompt.UseOtherAccountData)
        show()

        rule.onNodeWithText(OTHER_TITLE).assertIsDisplayed()
        rule.onNodeWithText("The data on this device was last used with another account.").assertIsDisplayed()
        rule.onNodeWithText(USE_WITH_ACCOUNT).performClick()
        rule.onNodeWithText(STAY).performClick()

        assertThat(account.calls).containsExactly("useWithThisAccount", "staySignedOut")
    }

    @Test
    fun backOnAPromptStaysSignedOut() {
        account.state.value = AccountState.Deciding(AccountState.Prompt.CloudOrStay)
        show()

        rule.runOnUiThread { dialog().onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()

        assertThat(account.calls).containsExactly("staySignedOut")
    }

    @Test
    fun aTapOutsideAPromptStaysSignedOut() {
        account.state.value = AccountState.Deciding(AccountState.Prompt.UseOtherAccountData)
        show()

        rule.runOnUiThread {
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
                val event = MotionEvent.obtain(0, 0, action, -10f, -10f, 0)
                dialog().dispatchTouchEvent(event)
                event.recycle()
            }
        }
        rule.waitForIdle()

        assertThat(account.calls).containsExactly("staySignedOut")
    }

    @Test
    fun thePromptSurvivesRestorationWithTheSameOptions() {
        account.state.value = AccountState.Deciding(AccountState.Prompt.CloudOrStay)
        showRestorable()

        restoration.emulateSavedInstanceStateRestore()

        rule.onNodeWithText(CONFLICT_TITLE).assertIsDisplayed()
        rule.onNodeWithText(USE_CLOUD).assertIsDisplayed()
        rule.onNodeWithText(STAY).assertIsDisplayed()
    }

    @Test
    fun atTwoHundredPercentBothOptionsAreFullyReadableAndAnnouncedInFull() {
        RuntimeEnvironment.setFontScale(2f)
        account.state.value = AccountState.Deciding(AccountState.Prompt.CloudOrStay)
        show()

        listOf(USE_CLOUD, STAY).forEach { option ->
            val node = rule.onNodeWithText(option).assertIsDisplayed().fetchSemanticsNode()
            val layouts = mutableListOf<TextLayoutResult>()
            assertThat(node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)).isEqualTo(true)

            // With end alignment the paragraph stays as wide as its constraints, so readability is judged by the lines.
            val layout = layouts.single()
            assertThat(layout.didOverflowHeight, name = option).isFalse()
            assertThat((0 until layout.lineCount).none(layout::isLineEllipsized), name = option).isTrue()
            assertThat(
                layout.getLineEnd(layout.lineCount - 1, visibleEnd = true),
                name = option,
            ).isEqualTo(option.length)
            assertThat(node.config[SemanticsProperties.Role], name = option).isEqualTo(Role.Button)
            assertThat(node.config[SemanticsProperties.Text].map { it.text }, name = option).containsExactly(option)
        }
    }

    @Test
    fun signOutAsksEveryTimeWithKeepingTheDataSelected() {
        account.state.value = AccountState.SignedIn("aron@example.com")
        show()

        openSignOut()
        rule.onNodeWithText(KEEP).assertIsSelected()
        rule.onNodeWithText(REMOVE).assertIsNotSelected()
        rule.onAllNodesWithText(WARNING).assertCountEquals(0)

        rule.onNodeWithText(REMOVE).performClick()
        rule.onNodeWithText(REMOVE).assertIsSelected()
        rule.onNodeWithText(WARNING).assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick()

        openSignOut()
        rule.onNodeWithText(KEEP).assertIsSelected()
        assertThat(account.calls).isEmpty()
    }

    @Test
    fun confirmingSignOutCarriesTheSelectedChoice() {
        account.state.value = AccountState.SignedIn("aron@example.com")
        show()

        openSignOut()
        confirmSignOut()
        openSignOut()
        rule.onNodeWithText(REMOVE).performClick()
        confirmSignOut()

        assertThat(account.calls).containsExactly("signOut removeData=false", "signOut removeData=true")
        rule.onAllNodesWithText(KEEP).assertCountEquals(0)
    }

    @Test
    fun cancelAndBackCloseTheSignOutDialogWithoutSigningOut() {
        account.state.value = AccountState.SignedIn("aron@example.com")
        show()

        openSignOut()
        rule.onNodeWithText("Cancel").performClick()
        rule.onAllNodesWithText(KEEP).assertCountEquals(0)

        openSignOut()
        rule.onNodeWithText(KEEP).assertIsDisplayed()
        rule.runOnUiThread { dialog().onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()

        rule.onAllNodesWithText(KEEP).assertCountEquals(0)
        rule.onNodeWithText("Signed in").assertIsDisplayed()
        assertThat(account.calls).isEmpty()
    }

    @Test
    fun signOutFromSignInAgainShowsTheSameDialog() {
        account.state.value = AccountState.SignInAgain("aron@example.com")
        show()

        openSignOut()

        rule.onNodeWithText(KEEP).assertIsSelected()
        rule.onNodeWithText(REMOVE).assertIsNotSelected()
        confirmSignOut()
        assertThat(account.calls).containsExactly("signOut removeData=false")
    }

    @Test
    fun theSignOutDialogSurvivesRestorationWithItsChoice() {
        account.state.value = AccountState.SignedIn("aron@example.com")
        showRestorable()
        openSignOut()
        rule.onNodeWithText(REMOVE).performClick()

        restoration.emulateSavedInstanceStateRestore()

        rule.onNodeWithText(REMOVE).assertIsSelected()
        rule.onNodeWithText(WARNING).assertIsDisplayed()
    }

    @Test
    fun showingProfileReportsIt() {
        show()
        rule.waitForIdle()

        assertThat(account.shown).isEqualTo(1)
        assertThat(account.calls).isEmpty()
    }

    @Test
    fun offlineAndCloudFailuresOfferTryAgain() {
        show()

        listOf(
            AccountState.MessageKind.Offline to "Sign-in needs an internet connection",
            AccountState.MessageKind.CloudUnavailable to "Couldn't reach Denz. Try again.",
            AccountState.MessageKind.Failed to "Something went wrong",
            AccountState.MessageKind.RemovalPending to "Old data is still being removed. Try again.",
        ).forEachIndexed { index, (kind, text) ->
            account.calls.clear()
            account.message.value = AccountState.Message(index + 1L, kind)
            rule.onNodeWithText(text).assertIsDisplayed()

            rule.onNodeWithText("Try again").performClick()
            rule.waitForIdle()

            assertThat(account.calls, name = text).containsExactly("messageHandled ${index + 1}", "retry")
            rule.onAllNodesWithText(text).assertCountEquals(0)
        }
    }

    @Test
    fun theOtherMessagesOfferNoAction() {
        show()

        listOf(
            AccountState.MessageKind.SignOutFailed to "Something went wrong",
            AccountState.MessageKind.DifferentAccount to "Sign out first to use a different account",
            AccountState.MessageKind.DeletedElsewhere to "This account was deleted on another device",
            AccountState.MessageKind.SignInToDeletedAccount to "This account was deleted",
        ).forEachIndexed { index, (kind, text) ->
            account.message.value = AccountState.Message(index + 1L, kind)

            rule.onNodeWithText(text).assertIsDisplayed()
            rule.onAllNodesWithText("Try again").assertCountEquals(0)
            account.message.value = null
            rule.waitForIdle()
        }
    }

    @Test
    fun aMessageIsStillShownAfterRestorationUntilItIsHandled() {
        account.message.value = AccountState.Message(1, AccountState.MessageKind.Offline)
        showRestorable()

        restoration.emulateSavedInstanceStateRestore()

        rule.onNodeWithText("Sign-in needs an internet connection").assertIsDisplayed()
        assertThat(account.calls).isEmpty()
    }

    // The section's button; the dialog has the same text on its confirm button.
    private fun openSignOut() {
        rule.onNode(hasText("Sign out") and hasClickAction() and hasAnyAncestor(isDialog()).not()).performClick()
    }

    private fun confirmSignOut() {
        rule.onNode(hasText("Sign out") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
    }

    private fun assertNoAccountButtons() {
        listOf("Sign in", "Sign out", "Sign in again", "Delete account").forEach {
            rule
                .onAllNodes(
                    hasClickAction() and
                        androidx.compose.ui.test
                            .hasText(it),
                ).assertCountEquals(0)
        }
    }

    private fun dataTitleTop(): Float =
        rule
            .onNode(
                androidx.compose.ui.test
                    .hasText("Data") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading),
            ).fetchSemanticsNode()
            .boundsInRoot.top

    private fun dialog() = ShadowDialog.getLatestDialog() as ComponentDialog

    private fun viewModel() = ProfileViewModel(FakeProfileUser("Aron"), account, scope, scope)

    private fun show() {
        val viewModel = viewModel()
        rule.setContent {
            DenzTheme {
                ProfileRoute(viewModel = viewModel, onOpenSettings = {}, onDeleteAccount = { deletionsOpened++ })
            }
        }
    }

    private fun showRestorable() {
        val viewModel = viewModel()
        restoration.setContent { DenzTheme { ProfileRoute(viewModel = viewModel, onOpenSettings = {}) } }
    }
}
