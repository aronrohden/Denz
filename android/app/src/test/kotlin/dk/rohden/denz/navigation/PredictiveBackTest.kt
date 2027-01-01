package dk.rohden.denz.navigation

import androidx.activity.BackEventCompat
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import assertk.assertThat
import assertk.assertions.isCloseTo
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isGreaterThan
import assertk.assertions.isLessThan
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzMotion
import dk.rohden.denz.settings.ui.SETTINGS_CONTENT_TAG
import dk.rohden.denz.testing.AppHandles
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val SETTINGS_ABOUT_ITEM_INDEX = 26
private const val SETTINGS_WEIGHT_ITEM_INDEX = 1

@RunWith(RobolectricTestRunner::class)
class PredictiveBackTest {
    @get:Rule
    val rule = createComposeRule()

    private fun showSettings(): AppHandles {
        val app = rule.showApp()
        rule.navigationItem(R.string.profile_title).performClick()
        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()
        rule.waitForIdle()
        return app
    }

    private fun AppHandles.startBackGesture(progress: Float) =
        rule.runOnIdle {
            backDispatcher.dispatchOnBackStarted(backEvent(0f))
            backDispatcher.dispatchOnBackProgressed(backEvent(progress))
        }

    private fun backEvent(progress: Float) = BackEventCompat(0f, 0f, progress, BackEventCompat.EDGE_LEFT)

    @Test
    fun backSwipeMovesAndScalesSettingsWithProfileVisibleBehindIt() {
        val app = showSettings()
        val atRest = rule.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot

        app.startBackGesture(progress = 0.5f)
        rule.waitForIdle()

        rule.screenTitle(R.string.profile_title).assertIsDisplayed()
        val previewing =
            rule
                .onAllNodes(
                    hasScrollAction(),
                ).fetchSemanticsNodes()
                .map { it.boundsInRoot }
                .minBy { it.width }
        assertThat(previewing.width).isLessThan(atRest.width)
        assertThat(previewing.center.x).isGreaterThan(atRest.center.x)
        rule.runOnIdle { assertThat(app.navController.countInBackStack<SettingsRoute>()).isEqualTo(1) }
    }

    @Test
    fun backSwipeHeldFullyShrinksSettingsToTheMotionSystemPreviewScale() {
        val app = showSettings()
        val atRest = rule.screenTitle(R.string.settings_title).fetchSemanticsNode().boundsInRoot

        app.startBackGesture(progress = 1f)
        rule.waitForIdle()

        val previewing = rule.screenTitle(R.string.settings_title).fetchSemanticsNode().boundsInRoot
        assertThat(previewing.width / atRest.width).isCloseTo(DenzMotion.PREDICTIVE_BACK_SCALE, 0.01f)
    }

    @Test
    fun profileStaysInPlaceBehindThePreview() {
        val app = rule.showApp()
        rule.navigationItem(R.string.profile_title).performClick()
        rule.waitForIdle()
        val profileAtRest = rule.screenTitle(R.string.profile_title).fetchSemanticsNode().boundsInRoot
        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()
        rule.waitForIdle()

        app.startBackGesture(progress = 0.5f)
        rule.waitForIdle()

        assertThat(rule.screenTitle(R.string.profile_title).fetchSemanticsNode().boundsInRoot).isEqualTo(profileAtRest)
    }

    @Test
    fun cancellingTheBackSwipeReturnsSettingsToItsFullPositionWithItsStateUnchanged() {
        val app = showSettings()
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToIndex(SETTINGS_ABOUT_ITEM_INDEX)
        rule.onNodeWithText("About").assertIsDisplayed()
        rule.waitForIdle()
        val atRest = rule.screenTitle(R.string.settings_title).fetchSemanticsNode().boundsInRoot
        val aboutAtRest = rule.onNodeWithText("About").fetchSemanticsNode().boundsInRoot
        app.startBackGesture(progress = 0.5f)
        rule.waitForIdle()

        rule.runOnIdle { app.backDispatcher.dispatchOnBackCancelled() }
        rule.waitForIdle()

        assertThat(rule.screenTitle(R.string.settings_title).fetchSemanticsNode().boundsInRoot).isEqualTo(atRest)
        rule.screenTitle(R.string.profile_title).assertDoesNotExist()
        assertThat(
            rule
                .onNodeWithText("About")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot,
        ).isEqualTo(aboutAtRest)
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToIndex(SETTINGS_WEIGHT_ITEM_INDEX)
        rule.onNodeWithContentDescription("Weight unit, kg").assertIsDisplayed()
        rule.runOnIdle { assertThat(app.navController.countInBackStack<SettingsRoute>()).isEqualTo(1) }
    }

    @Test
    fun committingTheBackSwipeLandsOnProfile() {
        val app = showSettings()
        app.startBackGesture(progress = 0.5f)

        rule.runOnIdle { app.backDispatcher.onBackPressed() }
        rule.waitForIdle()

        rule.screenTitle(R.string.profile_title).assertIsDisplayed()
        rule.screenTitle(R.string.settings_title).assertDoesNotExist()
        rule.runOnIdle { assertThat(app.navController.countInBackStack<SettingsRoute>()).isEqualTo(0) }
    }

    @Test
    fun backSwipeAtHomeRootIsLeftToTheSystemBackToHomePreview() {
        val app = rule.showApp()

        app.startBackGesture(progress = 0.5f)
        rule.waitForIdle()

        rule.screenTitle(R.string.home_title).assertIsDisplayed()
        rule.runOnIdle { assertThat(app.backDispatcher.hasEnabledCallbacks()).isFalse() }
    }
}
