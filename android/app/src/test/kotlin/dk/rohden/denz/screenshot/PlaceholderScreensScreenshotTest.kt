package dk.rohden.denz.screenshot

import androidx.compose.ui.test.junit4.v2.createComposeRule
import dk.rohden.denz.plan.ui.PlanScreen
import dk.rohden.denz.profile.ui.ProfileScreen
import dk.rohden.denz.settings.ui.SettingsScreen
import dk.rohden.denz.settings.ui.SettingsUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class PlaceholderScreensScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun planMatchesItsGoldenAndIsAccessible() {
        rule.setContent { MatrixHost { PlanScreen() } }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Plan", case)
    }

    @Test
    fun profileMatchesItsGoldenAndIsAccessible() {
        rule.setContent { MatrixHost { ProfileScreen(onOpenSettings = {}) } }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Profile", case)
    }

    @Test
    fun settingsMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                SettingsScreen(
                    uiState = SettingsUiState(),
                    onNavigateUp = {},
                    onWeightUnitSelect = {},
                    onDistanceUnitSelect = {},
                    onThemeSelect = {},
                )
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Settings", case)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
