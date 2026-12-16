package dk.rohden.denz.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.SCROLLED_ROW
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class NavigationAdaptsToWidthTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun phoneInPortraitShowsABottomBarAndNoRail() {
        rule.showApp()

        assertThat(rule.navigationLayout()).isEqualTo(NavigationLayout.Bar)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun tabletShowsARailAtTheStartEdgeAndNoBottomBar() {
        rule.showApp()

        assertThat(rule.navigationLayout()).isEqualTo(NavigationLayout.Rail)
        assertThat(rule.navigationItems()[0].getBoundsInRoot().left).isLessThan(RAIL_START_EDGE)
    }

    @Test
    @Config(qualifiers = "w599dp-h891dp")
    fun justBelowTheBreakpointStillShowsABottomBar() {
        rule.showApp()

        assertThat(rule.navigationLayout()).isEqualTo(NavigationLayout.Bar)
    }

    @Test
    @Config(qualifiers = "w600dp-h891dp")
    fun exactlyAtTheBreakpointShowsTheRail() {
        rule.showApp()

        assertThat(rule.navigationLayout()).isEqualTo(NavigationLayout.Rail)
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp")
    fun phoneInLandscapeShowsTheRailBecauseOnlyTheWidthDecides() {
        rule.showApp()

        assertThat(rule.navigationLayout()).isEqualTo(NavigationLayout.Rail)
    }

    @Test
    @Config(qualifiers = "w840dp-h800dp")
    fun resizingFromRailWidthToBarWidthKeepsPlanSelectedAtItsScrollPosition() {
        var widthDp by mutableIntStateOf(840)
        rule.setContent { DenzTheme { WithWindowWidth(widthDp) { DenzApp() } } }
        rule.navigationItem(R.string.plan_title).performClick()
        rule.onNode(hasScrollAction()).performScrollToIndex(SCROLLED_ROW)
        assertThat(rule.navigationLayout()).isEqualTo(NavigationLayout.Rail)

        rule.runOnIdle { widthDp = 400 }

        assertThat(rule.navigationLayout()).isEqualTo(NavigationLayout.Bar)
        rule.navigationItem(R.string.plan_title).assertIsSelected()
        rule.onNodeWithText(string(R.string.placeholder_row, SCROLLED_ROW)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.placeholder_row, 1)).assertDoesNotExist()
    }

    private companion object {
        val RAIL_START_EDGE = 100.dp
    }
}
