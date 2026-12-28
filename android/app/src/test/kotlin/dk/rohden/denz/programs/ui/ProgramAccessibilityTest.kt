package dk.rohden.denz.programs.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isNotEmpty
import assertk.assertions.isTrue
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesCheckNames
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesElements
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityViewCheckResult
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.matcher.ElementMatchers.withText
import dk.rohden.denz.R
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.navigation.turnOnTalkBack
import dk.rohden.denz.screenshot.checkAccessibility
import dk.rohden.denz.screenshot.exemptingTheNameOfADetail
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.gymRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.starterBundle
import dk.rohden.denz.testing.string
import org.hamcrest.Matcher
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.equalTo
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val EXERCISE = "Barbell Chest Press"
private const val SUMMARY = "3 × 8 @ 60 kg"

/** The editor's screens at twice the font size and with a screen reader: every action is named, large and reached. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class ProgramAccessibilityTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    @Before
    fun program() {
        RuntimeEnvironment.setFontScale(2f)
        turnOnTalkBack()
        data.seed(starterBundle())
        data.useWeightUnit(WeightUnit.KG)
        data.addChestExercise("fly-exercise", "Fly")
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("base", "strength", 0, "Base"), phaseRow("peak", "strength", 1, "Peak"))
        data.insertDays(dayRow("d", "strength", "base"), dayRow("p", "strength", "peak"))
        data.insertSessions(sessionRow("push", "strength", "d", name = "Push"), sessionRow("max", "strength", "p"))
        data.insertBlocks(
            blockRow("press", "strength", "push", exerciseId("chest_press")),
            blockRow("fly", "strength", "push", "fly-exercise", position = 1),
        )
        data.insertSets(*Array(3) { setRow("press-$it", "strength", "press", it) })
        data.insert(gymRow("home", "Home", everythingAvailable = false))
    }

    private fun click(matcher: SemanticsMatcher) {
        rule.onNode(matcher).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun openStrength() {
        rule.showApp(masterData = data)
        click(hasText(string(R.string.plan_title)) and hasClickAction())
        rule.showPlanTab(R.string.plan_tab_programs).performSemanticsAction(SemanticsActions.OnClick)
        rule.await(hasText("Strength"))
        click(hasText("Strength"))
        rule.await(hasTestTag(TIMELINE_TAG))
    }

    private fun showIn(
        list: String,
        matcher: SemanticsMatcher,
    ) {
        rule.onNodeWithTag(list).performScrollToNode(matcher)
        rule.onNode(matcher).assertIsDisplayed()
    }

    private fun openSession() {
        rule.onNodeWithTag(PROGRAM_ITEMS_TAG).performScrollToNode(hasText("Push"))
        click(hasText("Push") and hasAnyAncestor(hasTestTag(STRUCTURE_PANE_TAG)))
        rule.await(hasTestTag(SESSION_ITEMS_TAG))
    }

    private fun openBlock() {
        click(hasContentDescription(EXERCISE) and hasClickAction())
        rule.await(hasText(string(R.string.program_working_sets)))
    }

    private fun named(node: SemanticsNode): Boolean {
        val config = node.config
        val words =
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                listOfNotNull(config.getOrNull(SemanticsProperties.EditableText)?.text)
        return words.any { it.isNotBlank() }
    }

    /** Everything that can be tapped or dragged on screen has a name and a touch target of 48 dp. */
    private fun assertActionsAreNamedAndLarge() {
        val handles =
            SemanticsMatcher("is a drag handle") { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any {
                    it.startsWith(string(R.string.program_reorder, ""))
                }
            }
        val nodes = rule.onAllNodes(hasClickAction() or handles).fetchSemanticsNodes()
        assertThat(nodes).isNotEmpty()
        val min = with(rule.density) { 48.dp.toPx() } - 1f
        nodes.forEach { node ->
            assertThat(named(node), "name of ${node.config}").isTrue()
            // What is scrolled partly out of view is clipped, and is checked where it is shown in full.
            if (node.boundsInRoot.height >= node.size.height && node.boundsInRoot.width >= node.size.width) {
                val bounds = node.touchBoundsInRoot
                assertThat(bounds.width, "width of ${node.config}").isGreaterThanOrEqualTo(min)
                assertThat(bounds.height, "height of ${node.config}").isGreaterThanOrEqualTo(min)
            }
        }
    }

    @Test
    fun theProgramScreenKeepsStartPinnedAndItsActionsNamedAndLarge() {
        openStrength()

        rule.onNode(hasText(string(R.string.program_start)) and hasClickAction()).assertIsDisplayed()
        rule
            .onNode(hasContentDescription("Base", substring = true) and hasContentDescription("Peak", substring = true))
            .assertIsDisplayed()
        assertActionsAreNamedAndLarge()
        rule.checkAccessibility()
        showIn(PROGRAM_ITEMS_TAG, hasContentDescription(string(R.string.program_reorder, "Day 1")))
        assertActionsAreNamedAndLarge()
    }

    @Test
    fun everySummaryLineAndThePinnedActionOfASessionAreReached() {
        openStrength()
        openSession()

        rule.onAllNodes(hasText(string(R.string.program_add_exercise)) and hasClickAction())[0].assertIsDisplayed()
        showIn(SESSION_ITEMS_TAG, hasContentDescription(SUMMARY))
        assertActionsAreNamedAndLarge()
        showIn(SESSION_ITEMS_TAG, hasContentDescription(string(R.string.program_reorder, "Barbell Fly")))
        showIn(SESSION_ITEMS_TAG, hasContentDescription(string(R.string.program_add_exercise_to, "Push")))
        assertActionsAreNamedAndLarge()
        rule.checkAccessibility()
    }

    @Test
    fun everyValueOfTheBlockEditorIsReached() {
        openStrength()
        openSession()
        openBlock()

        rule.onNode(isHeading() and hasText(string(R.string.program_block_editor))).assertIsDisplayed()
        val sets = string(R.string.program_sets)
        showIn(BLOCK_EDITOR_ITEMS_TAG, hasContentDescription(string(R.string.stepper_increase, sets)))
        rule.onNode(hasContentDescription(string(R.string.stepper_decrease, sets))).assertIsDisplayed()
        assertActionsAreNamedAndLarge()
        rule.onNodeWithTag(BLOCK_EDITOR_ITEMS_TAG).performScrollToNode(hasTestTag(setRowTag(null)))
        listOf(R.string.program_reps, R.string.program_weight).forEach {
            rule
                .onNode(hasSetTextAction() and hasText(string(it), substring = true))
                .performScrollTo()
                .assertIsDisplayed()
        }
        rule.onNode(hasContentDescription(string(R.string.exercise_cooldown))).performScrollTo().assertIsDisplayed()
        showIn(BLOCK_EDITOR_ITEMS_TAG, hasText(string(R.string.program_customise)))
        assertActionsAreNamedAndLarge()
        // ATF takes the outline of the field for the colour of its label. ColourContrastTest proves the theme's pairs.
        rule.checkAccessibility(
            exempting(
                allOf(
                    matchesCheckNames(equalTo(TextContrastCheck::class.java.simpleName)),
                    matchesElements(withText("8")),
                ),
            ),
        )
    }

    @Test
    @Config(qualifiers = "en-rUS-w1280dp-h800dp")
    fun threePanesKeepTheirPinnedActionsAndStayAccessible() {
        openStrength()
        openSession()
        openBlock()

        rule.onNode(hasText(string(R.string.program_start)) and hasClickAction()).assertIsDisplayed()
        rule.onAllNodes(hasText(string(R.string.program_add_exercise)) and hasClickAction())[0].assertIsDisplayed()
        assertActionsAreNamedAndLarge()
        rule.checkAccessibility(exemptingTheNameOfADetail(EXERCISE))
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun exempting(matcher: Matcher<in AccessibilityViewCheckResult>) =
        RoborazziATFAccessibilityCheckOptions(
            checker =
                RoborazziATFAccessibilityChecker(preset = AccessibilityCheckPreset.LATEST, suppressions = matcher),
            failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
        )
}
