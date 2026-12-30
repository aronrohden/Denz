package dk.rohden.denz.navigation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.R
import dk.rohden.denz.testing.AppHandles
import dk.rohden.denz.testing.LongAgenda
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HideOnScrollTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun scrollingPlanDownSlidesBothBarsOutOfView() {
        openPlan()

        rule.onNode(hasScrollAction()).performTouchInput { swipeUp() }

        rule.screenTitle(R.string.plan_title).assertIsNotDisplayed()
        rule.navigationItem(R.string.plan_title).assertIsNotDisplayed()
    }

    @Test
    fun scrollingUpByAnyAmountStartsBringingBothBarsBackBeforeTheGestureEnds() {
        openPlan()
        rule.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        rule.screenTitle(R.string.plan_title).assertIsNotDisplayed()

        rule.onNode(hasScrollAction()).performTouchInput {
            down(center)
            moveBy(Offset(0f, SMALL_REVERSE_SCROLL_PX))
        }

        rule.screenTitle(R.string.plan_title).assertIsDisplayed()
        rule.navigationItem(R.string.plan_title).assertIsDisplayed()
    }

    @Test
    fun contentReachingItsTopWithoutAnUpwardScrollShowsBothBarsFully() {
        openPlan()
        val shownTitleTop = rule.titleTop()
        rule.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        rule.navigationItem(R.string.plan_title).assertIsNotDisplayed()
        rule.screenTitle(R.string.plan_title).assertIsNotDisplayed()

        rule.onNode(hasScrollAction()).performScrollToIndex(0)
        rule.waitForIdle()

        assertThat(rule.titleTop()).isEqualTo(shownTitleTop)
        rule.navigationItem(R.string.plan_title).assertIsDisplayed()
    }

    @Test
    fun tappingTheContentAreaWhileBarsAreHiddenBringsThemBackStartingAtOnce() {
        openPlan()
        val shownTitleTop = rule.titleTop()
        rule.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        val hiddenTitleTop = rule.titleTop()
        rule.mainClock.autoAdvance = false

        rule.tapContentMargin()
        rule.mainClock.advanceTimeBy(FRAMES_INTO_REVEAL * FRAME_MILLIS)

        assertThat(rule.titleTop()).isGreaterThan(hiddenTitleTop)
        rule.navigationItem(R.string.plan_title).assertIsDisplayed()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertThat(rule.titleTop()).isEqualTo(shownTitleTop)
        rule.navigationItem(R.string.plan_title).assertIsDisplayed()
    }

    @Test
    fun contentThatFitsTheScreenKeepsBothBarsFullyVisibleWhenDragged() {
        rule.setContent {
            BarsFixture { padding ->
                Column(
                    Modifier.testTag(CONTENT_TAG).padding(padding).fillMaxSize(),
                ) { Text(string(R.string.plan_calendar_placeholder)) }
            }
        }
        val shownTitleTop = rule.titleTop()

        rule.onNodeWithTag(CONTENT_TAG).performTouchInput { swipeUp() }

        assertThat(rule.titleTop()).isEqualTo(shownTitleTop)
        rule.navigationItem(R.string.plan_title).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun navigationRailAndPinnedActionsStayFullyVisibleWhileContentScrollsDown() {
        rule.setContent {
            BarsFixture(
                pinnedActions = { Text(string(R.string.plan_calendar_placeholder), Modifier.testTag(PINNED_TAG)) },
            ) { padding ->
                LazyColumn(Modifier.testTag(CONTENT_TAG), contentPadding = padding) {
                    items(SCROLLING_ROWS) { Text(string(R.string.placeholder_row, it)) }
                }
            }
        }
        val railTop = rule.navigationItem(R.string.plan_title).getBoundsInRoot().top
        val pinnedTop = rule.onNodeWithTag(PINNED_TAG).getBoundsInRoot().top

        rule.onNodeWithTag(CONTENT_TAG).performTouchInput { swipeUp() }

        assertThat(rule.navigationItem(R.string.plan_title).getBoundsInRoot().top).isEqualTo(railTop)
        assertThat(rule.onNodeWithTag(PINNED_TAG).getBoundsInRoot().top).isEqualTo(pinnedTop)
    }

    @Test
    fun withTalkBackOnScrollingLeavesBothBarsVisible() {
        turnOnTalkBack()
        openPlan()
        val shownTitleTop = rule.titleTop()

        rule.onNode(hasScrollAction()).performTouchInput { swipeUp() }

        assertThat(rule.titleTop()).isEqualTo(shownTitleTop)
        rule.navigationItem(R.string.plan_title).assertIsDisplayed()
    }

    @Test
    fun withSwitchAccessOnScrollingLeavesBothBarsVisible() {
        turnOnSwitchAccess()
        openPlan()
        val shownTitleTop = rule.titleTop()

        rule.onNode(hasScrollAction()).performTouchInput { swipeUp() }

        assertThat(rule.titleTop()).isEqualTo(shownTitleTop)
        rule.navigationItem(R.string.plan_title).assertIsDisplayed()
    }

    @Test
    fun turningOnTalkBackWhileBarsAreHiddenShowsBothFully() {
        openPlan()
        val shownTitleTop = rule.titleTop()
        rule.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        rule.screenTitle(R.string.plan_title).assertIsNotDisplayed()

        rule.runOnUiThread { turnOnTalkBack() }
        rule.waitForIdle()

        assertThat(rule.titleTop()).isEqualTo(shownTitleTop)
        rule.navigationItem(R.string.plan_title).assertIsDisplayed()
    }

    @Test
    fun turningOnSwitchAccessWhileBarsAreHiddenShowsBothFully() {
        openPlan()
        val shownTitleTop = rule.titleTop()
        rule.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        rule.screenTitle(R.string.plan_title).assertIsNotDisplayed()

        rule.runOnUiThread { turnOnSwitchAccess() }
        rule.waitForIdle()

        assertThat(rule.titleTop()).isEqualTo(shownTitleTop)
        rule.navigationItem(R.string.plan_title).assertIsDisplayed()
    }

    @Test
    fun openingAnotherScreenWhileBarsAreHiddenShowsBothBarsFully() {
        val app = rule.showApp(calendarSource = LongAgenda)
        val shownHomeTitleTop = rule.screenTitle(R.string.home_title).getBoundsInRoot().top
        rule.navigationItem(R.string.plan_title).performClick()
        // A tab with rows to scroll.
        rule.planTab(R.string.plan_tab_calendar).performClick()
        rule.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        rule.navigationItem(R.string.plan_title).assertIsNotDisplayed()
        rule.screenTitle(R.string.plan_title).assertIsNotDisplayed()

        rule.runOnUiThread { app.navController.openTopLevel(HomeGraph) }
        rule.waitForIdle()

        assertThat(rule.screenTitle(R.string.home_title).getBoundsInRoot().top).isEqualTo(shownHomeTitleTop)
        rule.navigationItem(R.string.plan_title).assertIsDisplayed()
    }

    @Test
    fun returningToPlanWhileBarsAreHiddenShowsBothBarsFully() {
        val app = openPlan()
        val shownTitleTop = rule.titleTop()
        rule.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        rule.navigationItem(R.string.plan_title).assertIsNotDisplayed()
        rule.runOnUiThread { app.navController.openTopLevel(HomeGraph) }
        rule.screenTitle(R.string.home_title).assertIsDisplayed()

        rule.navigationItem(R.string.plan_title).performClick()
        rule.waitForIdle()

        assertThat(rule.titleTop()).isEqualTo(shownTitleTop)
        rule.navigationItem(R.string.plan_title).assertIsDisplayed()
    }

    @Test
    fun topBarLeftMostlyShownSettlesFullyShown() {
        openPlan()
        val shownTitleTop = rule.titleTop()

        rule.dragContentWithoutFling(SHORT_DRAG_PX)

        assertThat(rule.titleTop()).isEqualTo(shownTitleTop)
    }

    @Test
    fun topBarLeftMostlyHiddenSettlesFullyHidden() {
        openPlan()

        rule.dragContentWithoutFling(LONG_DRAG_PX)

        rule.screenTitle(R.string.plan_title).assertIsNotDisplayed()
    }

    @Test
    fun tappingAClickableWhileBarsAreHiddenStillClicksItAndShowsTheBars() {
        var clicks = 0
        rule.setContent {
            BarsFixture { padding ->
                LazyColumn(Modifier.testTag(CONTENT_TAG), contentPadding = padding) {
                    items(SCROLLING_ROWS) { Text(string(R.string.placeholder_row, it)) }
                    item {
                        Text(
                            string(R.string.plan_calendar_placeholder),
                            Modifier.testTag(CLICKABLE_TAG).clickable { clicks++ },
                        )
                    }
                    items(SCROLLING_ROWS) { Text(string(R.string.placeholder_row, it)) }
                }
            }
        }
        rule.onNodeWithTag(CONTENT_TAG).performTouchInput { swipeUp() }
        rule.onNodeWithTag(CONTENT_TAG).performScrollToNode(hasTestTag(CLICKABLE_TAG))
        rule.navigationItem(R.string.plan_title).assertIsNotDisplayed()
        rule.screenTitle(R.string.plan_title).assertIsNotDisplayed()

        rule.onNodeWithTag(CLICKABLE_TAG).performClick()
        rule.waitForIdle()

        assertThat(clicks).isEqualTo(1)
        rule.navigationItem(R.string.plan_title).assertIsDisplayed()
        rule.screenTitle(R.string.plan_title).assertIsDisplayed()
    }

    @Test
    fun tappingWhileTheTopBarIsSettlingToHiddenEndsFullyShown() {
        openPlan()
        val shownTitleTop = rule.titleTop()
        rule.mainClock.autoAdvance = false
        rule.onNode(hasScrollAction()).performTouchInput {
            down(center)
            moveBy(Offset(0f, -LONG_DRAG_PX))
            up()
        }
        rule.mainClock.advanceTimeBy(FRAME_MILLIS * 2)
        assertThat(rule.titleTop()).isLessThan(shownTitleTop)

        rule.tapContentMargin()
        var previousTop = rule.titleTop()
        repeat(SETTLE_FRAMES) {
            rule.mainClock.advanceTimeBy(FRAME_MILLIS)
            assertThat(rule.titleTop()).isGreaterThanOrEqualTo(previousTop)
            previousTop = rule.titleTop()
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        assertThat(rule.titleTop()).isEqualTo(shownTitleTop)
    }

    @Test
    fun tappingThePinnedActionAreaWhileBarsAreHiddenDoesNotShowThem() {
        rule.setContent {
            BarsFixture(
                pinnedActions = { Text(string(R.string.plan_calendar_placeholder), Modifier.testTag(PINNED_TAG)) },
            ) { padding ->
                LazyColumn(Modifier.testTag(CONTENT_TAG), contentPadding = padding) {
                    items(SCROLLING_ROWS) { Text(string(R.string.placeholder_row, it)) }
                }
            }
        }
        rule.onNodeWithTag(CONTENT_TAG).performTouchInput { swipeUp() }
        rule.navigationItem(R.string.plan_title).assertIsNotDisplayed()

        rule.onNodeWithTag(PINNED_TAG).performClick()
        rule.waitForIdle()

        rule.navigationItem(R.string.plan_title).assertIsNotDisplayed()
        rule.screenTitle(R.string.plan_title).assertIsNotDisplayed()
    }

    /** Taps the content beside its rows. A tap on a session row opens its preview. */
    private fun ComposeTestRule.tapContentMargin() =
        onNode(hasScrollAction()).performTouchInput { click(Offset(CONTENT_MARGIN_PX, centerY)) }

    private fun ComposeTestRule.dragContentWithoutFling(distancePx: Float) {
        val shownTitleTop = titleTop()
        onNode(hasScrollAction()).performTouchInput {
            down(center)
            moveBy(Offset(0f, -distancePx))
        }
        assertThat(titleTop()).isLessThan(shownTitleTop)
        onNode(hasScrollAction()).performTouchInput { up() }
        waitForIdle()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun returningToPlanThroughTheRailWhileTheTopBarIsHiddenShowsItFully() {
        openPlan()
        val shownTitleTop = rule.titleTop()
        rule.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        rule.screenTitle(R.string.plan_title).assertIsNotDisplayed()
        rule.navigationItem(R.string.home_title).performClick()
        rule.screenTitle(R.string.home_title).assertIsDisplayed()

        rule.navigationItem(R.string.plan_title).performClick()
        rule.waitForIdle()

        assertThat(rule.titleTop()).isEqualTo(shownTitleTop)
        rule.navigationItem(R.string.plan_title).assertIsDisplayed()
    }

    private fun NavHostController.openTopLevel(graph: Any) =
        navigate(graph) {
            popUpTo(this@openTopLevel.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }

    private fun ComposeTestRule.titleTop(): Dp = screenTitle(R.string.plan_title).getBoundsInRoot().top

    private fun openPlan(): AppHandles {
        val app = rule.showApp(calendarSource = LongAgenda)
        rule.navigationItem(R.string.plan_title).performClick()
        rule.screenTitle(R.string.plan_title).assertIsDisplayed()
        // A tab with rows to scroll.
        rule.planTab(R.string.plan_tab_calendar).performClick()
        return app
    }

    private companion object {
        const val SMALL_REVERSE_SCROLL_PX = 40f
        const val CONTENT_MARGIN_PX = 4f
        const val CONTENT_TAG = "content"
        const val PINNED_TAG = "pinned"
        const val CLICKABLE_TAG = "clickable"
        const val SCROLLING_ROWS = 100
        const val SHORT_DRAG_PX = 30f
        const val LONG_DRAG_PX = 70f
        const val SETTLE_FRAMES = 12
        const val FRAME_MILLIS = 16L
        const val FRAMES_INTO_REVEAL = 3
    }
}
