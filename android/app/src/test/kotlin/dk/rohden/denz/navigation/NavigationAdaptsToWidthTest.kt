package dk.rohden.denz.navigation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.LongAgenda
import dk.rohden.denz.testing.SCROLLED_ROW
import dk.rohden.denz.testing.agendaSession
import dk.rohden.denz.testing.calendarViewModel
import dk.rohden.denz.testing.emptyCalendarViewModel
import dk.rohden.denz.testing.emptyExercisesViewModel
import dk.rohden.denz.testing.emptyGymsViewModel
import dk.rohden.denz.testing.emptyProgramsViewModel
import dk.rohden.denz.testing.rememberHomeViewModel
import dk.rohden.denz.testing.rememberProfileViewModel
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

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
    @Config(qualifiers = "w1280dp-h800dp")
    fun tabletRailDestinationsAreCentredVertically() {
        rule.showApp()

        val railBounds = rule.onRoot().getBoundsInRoot()
        val railCenter = (railBounds.top + railBounds.bottom) / 2

        assertRailDestinationsCentredAt(railCenter)
    }

    @Test
    @Config(qualifiers = "w1280dp-h1200dp")
    fun tabletRailDestinationsStayCentredWhenWindowHeightChanges() {
        var heightDp by mutableIntStateOf(800)
        rule.setContent {
            DenzTheme {
                WithWindowSize(840, heightDp) {
                    ProvideRegionalSettings {
                        DenzApp(
                            homeViewModelProvider = { rememberHomeViewModel() },
                            profileViewModelProvider = { rememberProfileViewModel() },
                            exercisesViewModelProvider = { emptyExercisesViewModel() },
                            gymsViewModelProvider = { emptyGymsViewModel() },
                            programsViewModelProvider = { emptyProgramsViewModel() },
                            calendarViewModelProvider = { emptyCalendarViewModel() },
                        )
                    }
                }
            }
        }
        assertThat(rule.navigationLayout()).isEqualTo(NavigationLayout.Rail)

        rule.runOnIdle { heightDp = 400 }

        val windowBounds = rule.onNodeWithTag(NAVIGATION_WINDOW_TAG).getBoundsInRoot()
        val windowCenter = (windowBounds.top + windowBounds.bottom) / 2

        assertThat(windowBounds.bottom - windowBounds.top).isEqualTo(400.dp)
        assertRailDestinationsCentredAt(windowCenter)
    }

    @Test
    @Config(qualifiers = "w1280dp-h1200dp")
    fun railDestinationsRemainVisibleAndSelectableAt200PercentFontScaleAt840DpWidth() {
        assertRailDestinationsVisibleAndSelectableAt200PercentFontScale(840)
    }

    @Test
    @Config(qualifiers = "w1280dp-h1200dp")
    fun railDestinationsRemainVisibleAndSelectableAt200PercentFontScaleAt600DpWidth() {
        assertRailDestinationsVisibleAndSelectableAt200PercentFontScale(600)
    }

    @Test
    @Config(qualifiers = "w1280dp-h1200dp")
    fun railDestinationsRemainVisibleAndSelectableAt200PercentFontScaleAt1200DpWidth() {
        assertRailDestinationsVisibleAndSelectableAt200PercentFontScale(1200)
    }

    private fun assertRailDestinationsVisibleAndSelectableAt200PercentFontScale(widthDp: Int) {
        rule.setContent {
            DenzTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale = 2f),
                ) {
                    WithWindowSize(widthDp, 262) {
                        ProvideRegionalSettings {
                            DenzApp(
                                homeViewModelProvider = { rememberHomeViewModel() },
                                profileViewModelProvider = { rememberProfileViewModel() },
                                exercisesViewModelProvider = { emptyExercisesViewModel() },
                                gymsViewModelProvider = { emptyGymsViewModel() },
                                programsViewModelProvider = { emptyProgramsViewModel() },
                                calendarViewModelProvider = { emptyCalendarViewModel() },
                            )
                        }
                    }
                }
            }
        }

        val windowBounds = rule.onNodeWithTag(NAVIGATION_WINDOW_TAG).getBoundsInRoot()
        listOf(R.string.home_title, R.string.plan_title, R.string.profile_title).forEach { label ->
            val item = rule.navigationItem(label)
            val itemBounds = item.getUnclippedBoundsInRoot()
            assertThat(itemBounds.top >= windowBounds.top).isEqualTo(true)
            assertThat(itemBounds.bottom <= windowBounds.bottom).isEqualTo(true)
            item.performClick()
            item.assertIsSelected()
        }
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
        rule.setContent {
            DenzTheme {
                WithWindowWidth(
                    widthDp,
                ) {
                    ProvideRegionalSettings {
                        DenzApp(
                            homeViewModelProvider = { rememberHomeViewModel() },
                            profileViewModelProvider = { rememberProfileViewModel() },
                            exercisesViewModelProvider = { emptyExercisesViewModel() },
                            gymsViewModelProvider = { emptyGymsViewModel() },
                            programsViewModelProvider = { emptyProgramsViewModel() },
                            calendarViewModelProvider = { calendarViewModel(LongAgenda) },
                        )
                    }
                }
            }
        }
        rule.navigationItem(R.string.plan_title).performClick()
        rule.planTab(R.string.plan_tab_calendar).performClick()
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(SCROLLED_ROW)
        assertThat(rule.navigationLayout()).isEqualTo(NavigationLayout.Rail)

        rule.runOnIdle { widthDp = 400 }

        assertThat(rule.navigationLayout()).isEqualTo(NavigationLayout.Bar)
        rule.navigationItem(R.string.plan_title).assertIsSelected()
        rule.onNodeWithText(agendaSession(SCROLLED_ROW / 2 + 1)).assertIsDisplayed()
        rule.onNodeWithText(agendaSession(1)).assertDoesNotExist()
    }

    private fun assertRailDestinationsCentredAt(railCenter: Dp) {
        val itemBounds =
            listOf(
                rule.navigationItem(R.string.home_title).getBoundsInRoot(),
                rule.navigationItem(R.string.plan_title).getBoundsInRoot(),
                rule.navigationItem(R.string.profile_title).getBoundsInRoot(),
            )
        val groupCenter = (itemBounds.minOf { it.top } + itemBounds.maxOf { it.bottom }) / 2

        assertThat(abs((groupCenter - railCenter).value)).isLessThan(8f)
    }

    private companion object {
        val RAIL_START_EDGE = 100.dp
    }
}
