package dk.rohden.denz

import android.view.Surface
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import assertk.assertThat
import assertk.assertions.hasSize
import dk.rohden.denz.testing.DeviceRotationRule
import dk.rohden.denz.testing.assertScreenClearOfSystemBarsAndCutout
import dk.rohden.denz.testing.hasDisplayCutout
import dk.rohden.denz.testing.hasNavigationBarOnASide
import dk.rohden.denz.testing.isGestureNavigation
import dk.rohden.denz.testing.isThreeButtonNavigation
import dk.rohden.denz.testing.string
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ContentRespectsSystemBarsTest {
    @get:Rule(order = 0)
    val rotation = DeviceRotationRule()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun withGestureNavigationNoScreenPlacesContentUnderTheStatusBarOrGestureHandle() {
        assumeTrue("needs gesture navigation on the device", isGestureNavigation())

        forEveryScreen { rule.assertScreenClearOfSystemBarsAndCutout() }
    }

    @Test
    fun withThreeButtonNavigationNothingOnAnyScreenIsHiddenBehindTheNavigationButtons() {
        assumeTrue("needs 3-button navigation on the device", isThreeButtonNavigation())

        forEveryScreen { rule.assertScreenClearOfSystemBarsAndCutout() }
    }

    @Test
    fun inLandscapeWithTheNavigationButtonsOnTheEndSideContentAndRailClearTheButtonsAndCutout() {
        assertLandscapeClearsSideNavigationButtonsAndCutout(Surface.ROTATION_90)
    }

    @Test
    fun inLandscapeWithTheNavigationButtonsOnTheStartSideContentAndRailClearTheButtonsAndCutout() {
        assertLandscapeClearsSideNavigationButtonsAndCutout(Surface.ROTATION_270)
    }

    private fun assertLandscapeClearsSideNavigationButtonsAndCutout(landscapeRotation: Int) {
        assumeTrue("needs 3-button navigation on the device", isThreeButtonNavigation())
        rotation.rotateTo(landscapeRotation)
        rule.waitForIdle()
        assumeTrue("needs a display cutout", rule.runOnIdle { rule.activity.hasDisplayCutout() })
        assumeTrue("needs the navigation buttons on a side", rule.runOnIdle { rule.activity.hasNavigationBarOnASide() })
        assertNavigationIsARail()

        forEveryScreen { rule.assertScreenClearOfSystemBarsAndCutout() }
    }

    private fun assertNavigationIsARail() {
        val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        val itemLefts = rule.onAllNodes(isTab).fetchSemanticsNodes().map { it.boundsInWindow.left }
        assertThat(itemLefts.distinct()).hasSize(1)
    }

    private fun forEveryScreen(assertScreen: () -> Unit) {
        assertScreen()
        listOf(R.string.plan_title, R.string.profile_title).forEach { label ->
            rule.onNode(isSelectable() and hasText(string(label))).performClick()
            rule.waitForIdle()
            // Plan keeps the tab the user last chose; a configuration change can bring the test back to it.
            if (label == R.string.plan_title) {
                rule.onNode(isSelectable() and hasText(string(R.string.plan_tab_calendar))).performClick()
                rule.waitForIdle()
            }
            assertScreen()
        }
        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()
        rule.waitForIdle()
        assertScreen()
    }
}
