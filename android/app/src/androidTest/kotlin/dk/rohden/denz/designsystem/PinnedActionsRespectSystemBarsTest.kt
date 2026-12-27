package dk.rohden.denz.designsystem

import androidx.activity.ComponentActivity
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.DenzNavigationScaffold
import dk.rohden.denz.navigation.TopLevelDestination
import dk.rohden.denz.testing.assertScreenClearOfSystemBarsAndCutout
import dk.rohden.denz.testing.isThreeButtonNavigation
import dk.rohden.denz.testing.string
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PinnedActionsRespectSystemBarsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun withThreeButtonNavigationPinnedActionsAreNeverHiddenBehindTheNavigationButtons() {
        assumeTrue("needs 3-button navigation on the device", isThreeButtonNavigation())

        showScreenWithPinnedAction()

        rule.assertScreenClearOfSystemBarsAndCutout()
    }

    private fun showScreenWithPinnedAction() {
        rule.setContent {
            DenzTheme {
                DenzNavigationScaffold(selected = TopLevelDestination.Plan, onSelect = {}) {
                    DenzScaffold(
                        title = string(R.string.plan_title),
                        pinnedActions = { Button(onClick = {}) { Text(string(R.string.plan_calendar_placeholder)) } },
                    ) { padding ->
                        PlaceholderList(
                            notice = string(R.string.plan_calendar_placeholder),
                            contentPadding = padding,
                        )
                    }
                }
            }
        }
    }
}
