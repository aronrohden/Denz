package dk.rohden.denz.navigation

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import dk.rohden.denz.screenshot.MatrixCase
import dk.rohden.denz.screenshot.MatrixHost
import dk.rohden.denz.screenshot.captureMatrixScreenshot
import dk.rohden.denz.screenshot.checkAccessibility
import dk.rohden.denz.testing.rememberHomeViewModel
import dk.rohden.denz.testing.rememberProfileViewModel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class NavigationScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun homeWithNavigationMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                DenzApp(
                    homeViewModelProvider = { rememberHomeViewModel() },
                    profileViewModelProvider = { rememberProfileViewModel() },
                )
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("NavigationHome", case)
    }

    @Test
    fun profileWithSettingsGearMatchesItsGoldenAndIsAccessible() {
        lateinit var navController: NavHostController
        rule.setContent {
            navController = rememberNavController()
            MatrixHost {
                DenzApp(
                    navController,
                    homeViewModelProvider = { rememberHomeViewModel() },
                    profileViewModelProvider = { rememberProfileViewModel() },
                )
            }
        }
        rule.runOnIdle { navController.navigate(ProfileGraph) }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("NavigationProfile", case)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
