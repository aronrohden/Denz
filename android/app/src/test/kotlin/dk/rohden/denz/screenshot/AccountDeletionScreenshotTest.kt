package dk.rohden.denz.screenshot

import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesCheckNames
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesElements
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.matcher.ElementMatchers.withText
import dk.rohden.denz.account.data.LocalDataChoice
import dk.rohden.denz.account.ui.AccountDeletionScreen
import dk.rohden.denz.account.ui.AccountDeletionUiState
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.equalTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** The deletion screen as it opens, and with removing the data chosen and acknowledged. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class AccountDeletionScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theScreenAsItOpensMatchesItsGoldenAndIsAccessible() =
        assertScreen(
            "AccountDeletion",
            AccountDeletionUiState(email = "aron@example.com"),
            exemptingTheDisabledButtonFromContrast(),
        )

    @Test
    fun theAcknowledgedRemovalMatchesItsGoldenAndIsAccessible() =
        assertScreen(
            "AccountDeletionRemove",
            AccountDeletionUiState(email = "aron@example.com", choice = LocalDataChoice.Remove, acknowledged = true),
        )

    private fun assertScreen(
        subject: String,
        state: AccountDeletionUiState,
        accessibility: RoborazziATFAccessibilityCheckOptions = strictAccessibility(),
    ) {
        rule.setContent {
            MatrixHost {
                AccountDeletionScreen(
                    uiState = state,
                    onNavigateUp = {},
                    onChoose = {},
                    onAcknowledge = {},
                    onDelete = {},
                    onMessageDismiss = {},
                )
            }
        }

        rule.checkAccessibility(accessibility)
        rule.captureMatrixScreenshot(subject, case)
    }

    // WCAG 1.4.3 asks no contrast of an inactive control; the enabled button is checked by the other test.
    @OptIn(ExperimentalRoborazziApi::class)
    private fun exemptingTheDisabledButtonFromContrast() =
        RoborazziATFAccessibilityCheckOptions(
            checker =
                RoborazziATFAccessibilityChecker(
                    preset = AccessibilityCheckPreset.LATEST,
                    suppressions =
                        allOf(
                            matchesCheckNames(equalTo(TextContrastCheck::class.java.simpleName)),
                            matchesElements(withText("Delete account")),
                        ),
                ),
            failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
        )

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
