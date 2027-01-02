package dk.rohden.denz.home.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isLessThanOrEqualTo
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.TopLevelDestination
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.FakeHomeSchedule
import dk.rohden.denz.testing.FakeHomeWorkouts
import dk.rohden.denz.testing.FontScaleCase
import dk.rohden.denz.testing.HOME_TODAY
import dk.rohden.denz.testing.TALL_CONTENT_ROWS
import dk.rohden.denz.testing.TestHomeRoute
import dk.rohden.denz.testing.homeSchedule
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import dk.rohden.denz.testing.plannedPlan
import dk.rohden.denz.testing.projectedSession
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.scrollCurrentViewToEnd
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import dk.rohden.denz.testing.tallWorkoutContent
import dk.rohden.denz.testing.workoutRow
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class HomeFontScaleTest(
    private val case: FontScaleCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theTitleNavigationToggleAndPinnedActionStayReachable() {
        rule.showApp()

        rule.screenTitle(R.string.home_title).assertIsDisplayed()
        TopLevelDestination.entries.forEach { rule.navigationItem(it.label).assertIsDisplayed() }
        listOf(R.string.home_view_current, R.string.home_view_progress).forEach {
            rule.onNodeWithText(string(it)).assertIsDisplayed()
        }
        val pinnedAction = rule.onNodeWithText(string(R.string.workout_start_empty)).assertIsDisplayed()
        assertThat(pinnedAction.bounds().left).isGreaterThanOrEqualTo(0f)
        assertThat(pinnedAction.bounds().right).isLessThanOrEqualTo(rule.onRoot().bounds().right)
        assertThat(pinnedAction.bounds().bottom).isLessThanOrEqualTo(rule.onRoot().bounds().bottom)
    }

    @Test
    fun theContentStaysScrollableToItsLastRowAboveThePinnedAction() {
        val scope = newTestScope()
        val viewModel =
            newHomeViewModel(scope = scope, workouts = FakeHomeWorkouts(reviews = tallWorkoutContent()))
        rule.setContent { DenzTheme { TestHomeRoute(viewModel) } }

        rule.scrollCurrentViewToEnd()

        // The empty message's button is the last of the content, which ends above the pinned action.
        val last = rule.onNodeWithText(string(R.string.home_empty_programs)).assertIsDisplayed()
        assertThat(last.bounds().bottom).isLessThanOrEqualTo(startEmptyTop())
        // On a phone on its side the message can fill what the toggle leaves, so the row is scrolled back to.
        currentList().performScrollToNode(hasText(workoutRow(TALL_CONTENT_ROWS - 1)))
        val lastRow = rule.onNodeWithText(workoutRow(TALL_CONTENT_ROWS - 1)).assertIsDisplayed()
        assertThat(lastRow.bounds().bottom).isLessThanOrEqualTo(startEmptyTop())
        scope.cancel()
    }

    @Test
    fun everyStartOfTodayAndNextUpCanBeReachedAndNoTextIsClipped() {
        val scope = newTestScope()
        val schedule =
            FakeHomeSchedule(
                homeSchedule(
                    projectedSession("Pull"),
                    projectedSession("Run", planOrder = 1),
                    projectedSession("Legs", HOME_TODAY.plusDays(1)),
                ),
            )
        schedule.sessions.value =
            listOf("Pull", "Run", "Legs").associateWith { plannedPlan(it, 45) }
        val viewModel = newHomeViewModel(scope = scope, schedule = schedule)
        rule.setContent { DenzTheme { TestHomeRoute(viewModel) } }

        listOf(
            "Pull" to R.string.program_start,
            "Run" to R.string.program_start,
            "Legs" to R.string.schedule_start_early,
        ).forEach { (name, action) ->
            val button =
                hasText(string(action)) and hasClickAction() and
                    hasAnyAncestor(hasTestTag(WORKOUT_CARD_TAG) and hasText(name))
            reachAbovePinnedAction(button)
        }
        rule.onNodeWithText(string(R.string.workout_start_empty)).assertIsDisplayed()
        scope.cancel()
    }

    @Test
    fun resumeCanBeReachedOnTheActiveCardAndNoTextIsClipped() {
        val scope = newTestScope()
        val viewModel = newHomeViewModel(scope = scope, workouts = FakeHomeWorkouts(live = true))
        rule.setContent { DenzTheme { TestHomeRoute(viewModel) } }
        val resume = hasText(string(R.string.home_active_resume)) and hasClickAction()

        reachAbovePinnedAction(resume, pinned = false)
        scope.cancel()
    }

    private fun reachAbovePinnedAction(
        button: SemanticsMatcher,
        pinned: Boolean = true,
    ) {
        val list = currentList()
        list.performScrollToNode(button)
        // That can leave the button behind the pinned action, above which a further scroll takes it.
        // The bounds are cut off at the screen's edge, so one step may not be enough.
        if (pinned) {
            repeat(SCROLL_STEPS) {
                val covered = rule.onNode(button).bounds().bottom - startEmptyTop()
                if (covered > 0) list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, covered) }
            }
        }
        val node = rule.onNode(button).assertIsDisplayed()
        assertThat(node.bounds().height).isGreaterThanOrEqualTo(with(rule.density) { 40.dp.toPx() })
        assertThat(node.bounds().bottom).isLessThanOrEqualTo(list.bounds().bottom)
        if (pinned) {
            assertThat(node.bounds().bottom).isLessThanOrEqualTo(startEmptyTop())
        }
        assertNothingClipped()
    }

    // The Current view is the list that scrolls up and down.
    private fun currentList() =
        rule.onNode(
            hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
        )

    private fun startEmptyTop() =
        rule
            .onNodeWithText(string(R.string.workout_start_empty))
            .assertIsDisplayed()
            .bounds()
            .top

    private fun assertNothingClipped() {
        val texts =
            rule
                .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
                .fetchSemanticsNodes()
        texts.forEach { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            layouts.forEach {
                // Not hasVisualOverflow, which also tells of a width that is rounded away from the text's own.
                val text = it.layoutInput.text.text
                assertThat(it.didOverflowHeight, name = text).isFalse()
                assertThat(it.getLineEnd(it.lineCount - 1, visibleEnd = true), name = text).isEqualTo(text.length)
                assertThat((0 until it.lineCount).none(it::isLineEllipsized), name = text).isTrue()
            }
        }
    }

    private fun SemanticsNodeInteraction.bounds() = fetchSemanticsNode().boundsInRoot

    companion object {
        private const val SCROLL_STEPS = 3

        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<FontScaleCase> = FontScaleCase.all
    }
}
