package dk.rohden.denz.progress.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dk.rohden.denz.domain.progress.ProgressLink
import dk.rohden.denz.navigation.HomeRoute
import dk.rohden.denz.navigation.openProgressLink
import dk.rohden.denz.screenshot.MatrixHost
import dk.rohden.denz.testing.highlightsState
import kotlinx.serialization.Serializable
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

@Serializable
internal data object AchievementDetail

/** An achievement leads to where the feature that earns it says. */
@RunWith(RobolectricTestRunner::class)
class HighlightNavigationTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var navController: NavHostController

    @Test
    fun anAchievementOpensItsDestinationAndBackReturnsToProgress() {
        val achievement =
            HighlightEntry.Achievement(
                "First 100 kg",
                Instant.parse("2027-01-01T12:00:00Z"),
                ProgressLink.Destination(AchievementDetail),
            )
        rule.setContent {
            navController = rememberNavController()
            MatrixHost {
                NavHost(navController, startDestination = HomeRoute) {
                    composable<HomeRoute> {
                        ProgressView(
                            highlightsState(achievement),
                            PaddingValues(),
                            onOpenMuscleGroup = {},
                            onOpenLink = navController::openProgressLink,
                        )
                    }
                    composable<AchievementDetail> { Text("Achievement detail") }
                }
            }
        }

        rule.onNodeWithText("First 100 kg").performClick()
        rule.onNodeWithText("Achievement detail").assertIsDisplayed()

        rule.runOnIdle { navController.popBackStack() }

        rule.onNodeWithText("First 100 kg").assertIsDisplayed()
    }
}
