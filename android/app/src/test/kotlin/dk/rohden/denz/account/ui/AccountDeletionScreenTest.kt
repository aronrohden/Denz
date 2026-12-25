package dk.rohden.denz.account.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import dk.rohden.denz.R
import dk.rohden.denz.account.data.LocalDataChoice
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.EMAIL
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val CONSEQUENCES =
    "Your Denz account and all of its data in the cloud are deleted permanently and cannot be restored. " +
        "Other devices signed in to this account stop syncing."
private const val EMAIL_LINE = "Account: $EMAIL"
private const val KEEP = "Keep data on this device"
private const val KEEP_TEXT = "It stays on this device, and Denz works without an account."
private const val REMOVE = "Remove data from this device"
private const val REMOVE_WARNING = "The data on this device will be deleted too."
private const val ACKNOWLEDGEMENT = "I understand that my account and cloud data will be deleted permanently"

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class AccountDeletionScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf(AccountDeletionUiState(email = EMAIL))
    private val calls = mutableListOf<String>()

    @Before
    fun resetFontScale() {
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test
    fun theScreenStatesTheConsequencesAndTheAccount() {
        show()

        rule.onNodeWithText(CONSEQUENCES).assertIsDisplayed()
        rule.onNodeWithText(EMAIL_LINE).assertIsDisplayed()
        rule.onNodeWithText(KEEP_TEXT).assertIsDisplayed()
    }

    @Test
    fun withoutAKnownAddressNoneIsShown() {
        state = AccountDeletionUiState()
        show()

        rule.onAllNodesWithText("Account:", substring = true).assertCountEquals(0)
    }

    @Test
    fun keepingIsSelectedAndRemovingSaysTheDataIsDeletedToo() {
        show()
        rule.onNodeWithText(KEEP).assertIsSelected().assert(hasRole(Role.RadioButton))
        rule.onNodeWithText(REMOVE).assertIsNotSelected().assert(hasRole(Role.RadioButton))
        rule.onAllNodesWithText(REMOVE_WARNING).assertCountEquals(0)

        rule.onNodeWithText(REMOVE).performClick()

        rule.onNodeWithText(REMOVE).assertIsSelected()
        rule.onNodeWithText(KEEP).assertIsNotSelected()
        rule.onNodeWithText(REMOVE_WARNING, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun theDeleteButtonIsDisabledUntilTheAcknowledgementRowIsChecked() {
        show()
        acknowledgement().assertIsOff().assert(hasRole(Role.Checkbox)).assertHeightIsAtLeast(48.dp)
        deleteButton().assertIsNotEnabled()
        deleteButton().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled))

        acknowledgement().performClick()

        acknowledgement().assertIsOn()
        deleteButton().assertIsEnabled().performClick()
        assertThat(calls).containsExactly("delete")
        rule.onAllNodes(isDialog()).assertCountEquals(0)
    }

    @Test
    fun theUpActionLeaves() {
        show()

        rule.onNodeWithContentDescription("Navigate up").performClick()

        assertThat(calls).containsExactly("up")
    }

    @Test
    fun atTwoHundredPercentEverythingIsReachedByScrollingAndNothingIsClipped() {
        RuntimeEnvironment.setFontScale(2f)
        state = AccountDeletionUiState(email = EMAIL, choice = LocalDataChoice.Remove, acknowledged = true)
        show()

        listOf(CONSEQUENCES, EMAIL_LINE, KEEP, KEEP_TEXT, REMOVE, REMOVE_WARNING, ACKNOWLEDGEMENT).forEach { text ->
            rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
            rule.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
            assertNotClipped(text)
        }
        deleteButton().assertIsDisplayed()
    }

    @Test
    fun aMessageIsShownAndReportedHandled() {
        state = state.copy(message = MessagePrompt(1, R.string.account_deletion_offline))
        show()

        rule.onNodeWithText("Deleting your account needs an internet connection").assertIsDisplayed()
        rule.mainClock.advanceTimeBy(15_000)
        rule.waitForIdle()

        assertThat(calls).containsExactly("handled 1")
    }

    private fun assertNotClipped(text: String) {
        val node = rule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)

        val layout = layouts.single()
        assertThat(layout.hasVisualOverflow, name = text).isFalse()
        assertThat(layout.getLineEnd(layout.lineCount - 1, visibleEnd = true), name = text).isEqualTo(text.length)
    }

    private fun hasRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    private fun acknowledgement() = rule.onNode(isToggleable() and hasText(ACKNOWLEDGEMENT))

    private fun deleteButton() = rule.onNode(hasClickAction() and hasText("Delete account"))

    private fun show() {
        rule.setContent {
            DenzTheme {
                AccountDeletionScreen(
                    uiState = state,
                    onNavigateUp = { calls += "up" },
                    onChoose = { state = state.copy(choice = it) },
                    onAcknowledge = { state = state.copy(acknowledged = it) },
                    onDelete = { calls += "delete" },
                    onMessageDismiss = { calls += "handled $it" },
                )
            }
        }
    }
}
