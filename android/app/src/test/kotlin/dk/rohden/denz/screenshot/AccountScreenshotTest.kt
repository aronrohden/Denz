package dk.rohden.denz.screenshot

import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.checkRoboAccessibility
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.auth.ui.SignOutChoice
import dk.rohden.denz.data.user.validateDisplayName
import dk.rohden.denz.profile.ui.ProfileScreen
import dk.rohden.denz.profile.ui.ProfileUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** The account states of Profile beside the signed-out one, which the Profile goldens show, and the two prompts. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class AccountScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun signingInMatchesItsGoldenAndIsAccessible() = assertState("AccountSigningIn", AccountState.SigningIn)

    @Test
    fun signedInMatchesItsGoldenAndIsAccessible() =
        assertState("AccountSignedIn", AccountState.SignedIn("aron@example.com"))

    @Test
    fun signInAgainMatchesItsGoldenAndIsAccessible() =
        assertState("AccountSignInAgain", AccountState.SignInAgain("aron@example.com"))

    @Test
    fun signingOutMatchesItsGoldenAndIsAccessible() = assertState("AccountSigningOut", AccountState.SigningOut)

    @Test
    fun deletingMatchesItsGoldenAndIsAccessible() = assertState("AccountDeleting", AccountState.Deleting())

    @Test
    fun aDeletionWaitingForAConnectionMatchesItsGoldenAndIsAccessible() =
        assertState("AccountDeletionWaiting", AccountState.Deleting(AccountState.WaitingFor.Connection))

    @Test
    fun aDeletionWaitingForASignInMatchesItsGoldenAndIsAccessible() =
        assertState("AccountDeletionSignIn", AccountState.Deleting(AccountState.WaitingFor.SignIn))

    @Test
    fun aFailedDeletionMatchesItsGoldenAndIsAccessible() =
        assertState("AccountDeletionError", AccountState.Deleting(AccountState.WaitingFor.Error))

    @Test
    fun theConflictPromptMatchesItsGoldenAndIsAccessible() =
        assertPrompt("AccountConflictPrompt", AccountState.Prompt.CloudOrStay)

    @Test
    fun theOtherAccountPromptMatchesItsGoldenAndIsAccessible() =
        assertPrompt("AccountOtherDataPrompt", AccountState.Prompt.UseOtherAccountData)

    @Test
    fun theSignOutDialogKeepingDataMatchesItsGoldenAndIsAccessible() =
        assertDialog("AccountSignOutKeep", AccountState.SignedIn("aron@example.com"), SignOutChoice.Keep)

    @Test
    fun theSignOutDialogRemovingDataMatchesItsGoldenAndIsAccessible() =
        assertDialog("AccountSignOutRemove", AccountState.SignedIn("aron@example.com"), SignOutChoice.Remove)

    private fun assertState(
        subject: String,
        state: AccountState,
    ) {
        show(state)

        rule.checkAccessibility()
        rule.captureMatrixScreenshot(subject, case)
    }

    private fun assertPrompt(
        subject: String,
        prompt: AccountState.Prompt,
    ) = assertDialog(subject, AccountState.Deciding(prompt))

    // A dialog is a window of its own, so it is checked and captured as one.
    @OptIn(ExperimentalRoborazziApi::class)
    private fun assertDialog(
        subject: String,
        state: AccountState,
        signOut: SignOutChoice? = null,
    ) {
        show(state, signOut)

        rule.onNode(isDialog()).checkRoboAccessibility(roborazziATFAccessibilityCheckOptions = strictAccessibility())
        rule.onNode(isDialog()).captureRoboImage("src/test/screenshots/${subject}_${case.name}.png")
    }

    private fun show(
        state: AccountState,
        signOut: SignOutChoice? = null,
    ) {
        rule.setContent {
            MatrixHost {
                ProfileScreen(
                    ProfileUiState(
                        displayName = "Aron Rohden",
                        avatarInitial = "A",
                        account = state,
                        signOut = signOut,
                    ),
                    onNameChange = ::validateDisplayName,
                    onOpenSettings = {},
                )
            }
        }
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
