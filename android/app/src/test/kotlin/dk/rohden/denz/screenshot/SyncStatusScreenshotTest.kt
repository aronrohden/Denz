package dk.rohden.denz.screenshot

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.github.takahirom.roborazzi.checkRoboAccessibility
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.data.user.validateDisplayName
import dk.rohden.denz.navigation.DenzApp
import dk.rohden.denz.navigation.ProfileGraph
import dk.rohden.denz.profile.ui.ProfileScreen
import dk.rohden.denz.profile.ui.ProfileUiState
import dk.rohden.denz.sync.data.SyncError
import dk.rohden.denz.sync.data.SyncStatus
import dk.rohden.denz.testing.FakeProfileAccount
import dk.rohden.denz.testing.rememberHomeViewModel
import dk.rohden.denz.testing.rememberProfileViewModel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import java.time.Duration

/** Profile with its sync status, the explanation of an error, and the dot in the navigation. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class SyncStatusScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    private val signedIn = AccountState.SignedIn("aron@example.com")

    @Test
    fun theSyncStatusInTheProfileHeaderMatchesItsGoldenAndIsAccessible() {
        showProfile(SyncStatus.Offline(3, Duration.ofMinutes(5)))

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("ProfileSyncStatus", case)
    }

    // The explanation is a window of its own, so it is checked on its own and captured with the screen.
    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun theSyncErrorDetailsMatchTheirGoldenAndAreAccessible() {
        showProfile(SyncStatus.Error(SyncError.Refused(2)))
        // Not a touch, whose ripple would still be fading in the capture.
        rule.onNodeWithText("Sync error").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Try again").assertExists()

        rule.onNode(isPopup()).checkRoboAccessibility(roborazziATFAccessibilityCheckOptions = strictAccessibility())
        captureScreenRoboImage("src/test/screenshots/ProfileSyncErrorDetails_${case.name}.png")
    }

    @Test
    fun theNavigationDotMatchesItsGoldenAndIsAccessible() {
        lateinit var navController: NavHostController
        rule.setContent {
            navController = rememberNavController()
            MatrixHost {
                DenzApp(
                    navController,
                    syncNeedsAttention = true,
                    homeViewModelProvider = { rememberHomeViewModel() },
                    profileViewModelProvider = { rememberProfileViewModel(profileAccount = account) },
                )
            }
        }
        rule.runOnIdle { navController.navigate(ProfileGraph) }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("NavigationSyncAttention", case)
    }

    private val account = FakeProfileAccount(signedIn)

    private fun showProfile(status: SyncStatus) {
        rule.setContent {
            MatrixHost {
                ProfileScreen(
                    ProfileUiState(displayName = "Aron Rohden", avatarInitial = "A", account = signedIn),
                    onNameChange = ::validateDisplayName,
                    onOpenSettings = {},
                    syncStatus = status,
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
