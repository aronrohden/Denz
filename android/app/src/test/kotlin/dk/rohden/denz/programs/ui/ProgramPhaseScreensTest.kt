package dk.rohden.denz.programs.ui

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isLessThan
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.checkRoboAccessibility
import dk.rohden.denz.R
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.navigation.turnOnTalkBack
import dk.rohden.denz.screenshot.strictAccessibility
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.insertPhase
import dk.rohden.denz.testing.insertStrength
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val TIMEOUT_MILLIS = 10_000L

// Longer than a long snackbar, which the accessibility settings of the test leave alone.
private const val SNACKBAR_GONE_MILLIS = 11_000L

/** The phases of a program on its screen, over real storage. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ProgramPhaseScreensTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private fun plural(
        id: Int,
        quantity: Int,
    ) = ApplicationProvider.getApplicationContext<Context>().resources.getQuantityString(id, quantity, quantity)

    private fun await(matcher: SemanticsMatcher) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun await(text: String) = await(hasText(text))

    private fun awaitGone(matcher: SemanticsMatcher) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }

    private fun absent(matcher: SemanticsMatcher) = assertThat(rule.onAllNodes(matcher).fetchSemanticsNodes()).isEmpty()

    // The one Delete of the overflow is the program's, listed among the program's other actions.
    private fun assertOnlyTheProgramCanBeDeleted() {
        val offered =
            rule
                .onAllNodes(hasClickAction() and hasAnyAncestor(isPopup()))
                .fetchSemanticsNodes()
                .map { node -> node.config[SemanticsProperties.Text].joinToString() }
        assertThat(offered).containsExactly(
            string(R.string.action_share),
            string(R.string.action_copy),
            string(R.string.program_add_phase),
            string(R.string.program_add_from_file),
            string(R.string.program_length_and_gap),
            string(R.string.action_delete),
        )
    }

    private fun open(
        name: String,
        restoration: StateRestorationTester? = null,
    ) {
        if (restoration == null) {
            rule.showApp(masterData = data)
        } else {
            rule.showApp(restoration::setContent, masterData = data)
        }
        rule.navigationItem(R.string.plan_title).performClick()
        rule.showPlanTab(R.string.plan_tab_programs).performClick()
        await(name)
        rule.onNodeWithText(name).performClick()
        await(isHeading() and hasText(name))
        await(string(R.string.program_day, 1))
    }

    private fun program(): Program {
        data.awaitWrites()
        val id = data.storedPrograms().single().id
        return checkNotNull(runBlocking { data.programRepository.observeTree(id).first() })
    }

    private fun phases() = program().phases

    private fun header(name: String) = isHeading() and hasText(name)

    private fun showItem(matcher: SemanticsMatcher) = rule.onNodeWithTag(PROGRAM_ITEMS_TAG).performScrollToNode(matcher)

    private fun menu(
        name: String,
        action: Int,
    ) {
        val button = hasContentDescription(string(R.string.item_actions, name))
        showItem(button)
        // As a screen reader does, since a row at the edge of the list can lie behind a bar.
        rule.onNode(button).performSemanticsAction(SemanticsActions.OnClick)
        await(string(action))
        rule.onNodeWithText(string(action)).performClick()
    }

    private fun overflow(action: Int) {
        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        await(string(action))
        rule.onNodeWithText(string(action)).performClick()
    }

    private fun settings(name: String) {
        menu(name, R.string.program_phase_settings)
        await(string(R.string.program_length))
    }

    private fun choose(option: Int) = rule.onNodeWithText(string(option)).performScrollTo().performClick()

    private fun step(
        label: Int,
        times: Int,
    ) = repeat(times) {
        rule
            .onNodeWithContentDescription(string(R.string.stepper_increase, string(label)))
            .performScrollTo()
            .performClick()
        rule.waitForIdle()
    }

    /** Taps in one go on the main thread, so that every tap meets the value of before the first. */
    private fun tapBeforeTheScreenFollows(
        button: Int,
        label: Int,
        times: Int,
    ) {
        val node = rule.onNodeWithContentDescription(string(button, string(label))).performScrollTo()
        val tap = checkNotNull(node.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        rule.runOnUiThread { repeat(times) { assertThat(tap()).isEqualTo(true) } }
    }

    private fun closeSheet() {
        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .performSemanticsAction(SemanticsActions.Dismiss)
        awaitGone(hasText(string(R.string.program_length)))
    }

    private fun summary(vararg parts: String) = parts.reduce { first, second -> "$first · $second" }

    private fun timelineDescriptions(): String {
        await(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions) and hasTestTag(TIMELINE_TAG))
        return rule
            .onNodeWithTag(TIMELINE_TAG)
            .fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription]
            .single()
    }

    private fun timelinePhases() =
        rule
            .onAllNodes(hasTestTag(TIMELINE_PHASE_TAG), useUnmergedTree = true)

    private fun undoOffered(message: String) {
        await(message)
        rule.onNodeWithText(message).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.action_undo)).assertIsDisplayed()
    }

    private fun undo() {
        rule.onNodeWithText(string(R.string.action_undo)).performClick()
        rule.waitForIdle()
    }

    @Test
    fun aSevenDayPhaseRepeatedFourTimesIs28DaysLong() {
        data.insert(programRow("p", "Strength"))
        data.insertPhase("p", "base", 0, "Base", days = 7)
        data.insertPhase("p", "peak", 1, "Peak")
        open("Strength")

        settings("Base")
        choose(R.string.program_length_repeat)
        await(hasStateDescription(plural(R.plurals.program_times, 2)))
        step(R.string.program_repeat_count, 2)
        closeSheet()

        val expected =
            summary(
                plural(R.plurals.program_repeats_times, 4),
                plural(R.plurals.program_days, 28),
                plural(R.plurals.program_training_days, 7),
            )
        await(expected)
        rule.onNodeWithText(expected).assertIsDisplayed()
        assertThat(phases().first().length).isEqualTo(PhaseLength.Repeat(4))
        assertThat(timelineDescriptions().contains(plural(R.plurals.program_repeats_times, 4))).isEqualTo(true)
    }

    @Test
    fun rapidTapsOnTheRepeatCountAllCount() {
        data.insert(programRow("p", "Strength"))
        data.insertPhase("p", "base", 0, "Base", lengthKind = "repeat", repeatCount = 2)
        data.insertPhase("p", "peak", 1, "Peak")
        open("Strength")
        settings("Base")

        tapBeforeTheScreenFollows(R.string.stepper_increase, R.string.program_repeat_count, times = 4)

        await(hasStateDescription(plural(R.plurals.program_times, 6)))
        assertThat(phases().first().length).isEqualTo(PhaseLength.Repeat(6))

        tapBeforeTheScreenFollows(R.string.stepper_decrease, R.string.program_repeat_count, times = 3)

        await(hasStateDescription(plural(R.plurals.program_times, 3)))
        assertThat(phases().first().length).isEqualTo(PhaseLength.Repeat(3))
    }

    @Test
    fun foreverIsOfferedOnlyForTheLastPhase() {
        data.insert(programRow("p", "Strength"))
        data.insertPhase("p", "base", 0, "Base")
        data.insertPhase("p", "peak", 1, "Peak")
        open("Strength")

        settings("Base")
        absent(hasText(string(R.string.program_length_forever)))
        closeSheet()

        settings("Peak")
        rule.onNodeWithText(string(R.string.program_length_forever)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun addingAPhaseAfterAForeverPhaseChangesItToOnceAndOffersUndo() {
        data.insertStrength()
        open("Strength")

        overflow(R.string.program_add_phase)

        undoOffered(string(R.string.program_phase_forever_ended, "Peak"))
        assertThat(phases()[2].length).isEqualTo(PhaseLength.Once)
        undo()
        assertThat(phases().map { it.length })
            .containsExactly(PhaseLength.Repeat(4), PhaseLength.Repeat(3), PhaseLength.Forever)
    }

    @Test
    fun movingAForeverPhaseBeforeAnotherChangesItToOnceAndOffersUndo() {
        data.insertStrength()
        open("Strength")

        menu("Peak", R.string.action_move_up)

        undoOffered(string(R.string.program_item_moved, "Peak", 2))
        assertThat(phases().map { it.name }).containsExactly("Base", "Peak", "Build")
        assertThat(phases()[1].length).isEqualTo(PhaseLength.Once)
    }

    @Test
    fun aGapOfAWeekShowsAsABreakAndLeavesTheDaysAsTheyWere() {
        data.insert(programRow("p", "Strength"))
        data.insertPhase("p", "base", 0, "Base", days = 3)
        data.insertPhase("p", "peak", 1, "Peak")
        open("Strength")
        absent(hasTestTag(TIMELINE_BREAK_TAG))

        settings("Base")
        step(R.string.program_gap, 7)
        closeSheet()

        val expectedSummary =
            summary(
                string(R.string.program_length_once),
                plural(R.plurals.program_days, 3),
                plural(R.plurals.program_training_days, 3),
                plural(R.plurals.program_break_days, 7),
            )
        try {
            await(expectedSummary)
        } catch (failure: Throwable) {
            val visibleText =
                rule
                    .onAllNodes(hasText("", substring = true), useUnmergedTree = true)
                    .fetchSemanticsNodes()
                    .mapNotNull { node ->
                        node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
                    }
            throw AssertionError(
                "Never showed summary=[$expectedSummary]; storedGap=${phases().first().gapDays}; " +
                    "visibleText=$visibleText",
                failure,
            )
        }
        rule.onNodeWithTag(TIMELINE_BREAK_TAG, useUnmergedTree = true).assertIsDisplayed()
        assertThat(phases().first().gapDays).isEqualTo(7)
        assertThat(phases().first().days.size).isEqualTo(3)
    }

    @Test
    fun aStoredGapAndRepeatCountOutsideTheirRangesAreShownInRangeAndKept() {
        data.insert(programRow("p", "Strength"))
        data.insertPhase("p", "base", 0, "Base", days = 7, lengthKind = "repeat", repeatCount = 500, gapDays = 500)
        data.insertPhase("p", "peak", 1, "Peak")
        open("Strength")

        val repeats = plural(R.plurals.program_repeats_times, 99)
        val days = plural(R.plurals.program_days, 693)
        val gap = plural(R.plurals.program_break_days, 90)
        rule
            .onNodeWithText(summary(repeats, days, plural(R.plurals.program_training_days, 7), gap))
            .assertIsDisplayed()
        val base = string(R.string.program_timeline_current, "Base", summary(repeats, days))
        assertThat(timelineDescriptions().startsWith("$base. $gap. ")).isEqualTo(true)
        assertThat(phases().first().length).isEqualTo(PhaseLength.Repeat(500))
        assertThat(phases().first().gapDays).isEqualTo(500)
    }

    @Test
    fun aForeverPhaseHasNoGapSetting() {
        data.insertStrength()
        open("Strength")

        settings("Peak")

        absent(hasText(string(R.string.program_gap)))
    }

    @Test
    fun theTimelineShowsThePhasesInOrderWithTheirBreakAndOpenEnd() {
        data.insertStrength()
        open("Strength")

        val segments = timelinePhases().fetchSemanticsNodes().map { it.boundsInRoot }
        val gap =
            rule
                .onNodeWithTag(TIMELINE_BREAK_TAG, useUnmergedTree = true)
                .fetchSemanticsNode()
                .boundsInRoot

        assertThat(segments.size).isEqualTo(3)
        val (base, build, peak) = segments
        assertThat(gap.left).isEqualTo(base.right)
        assertThat(build.left).isEqualTo(gap.right)
        assertThat(peak.left).isEqualTo(build.right)
        // 28 days against 21.
        assertThat(base.width).isGreaterThan(build.width)
        rule
            .onNode(hasText("Base") and hasAnyAncestor(hasTestTag(TIMELINE_PHASE_TAG)), useUnmergedTree = true)
            .assertExists()
        rule
            .onNode(hasText(string(R.string.program_timeline_open_ended, "Peak")), useUnmergedTree = true)
            .assertExists()
    }

    @Test
    fun tappingASegmentScrollsToThePhaseAndOpensIt() {
        data.insertStrength()
        open("Strength")

        timelinePhases()[1].performClick()

        await(hasStateDescription(string(R.string.program_phase_open)) and header("Build"))
        rule.waitForIdle()
        val list = rule.onNodeWithTag(PROGRAM_ITEMS_TAG).fetchSemanticsNode().boundsInRoot
        val build = rule.onNode(header("Build")).fetchSemanticsNode().boundsInRoot
        assertThat(build.top - list.top).isLessThan(list.height / 3)
    }

    @Test
    fun theTimelineIsReadAsOnePhaseByPhaseDescription() {
        turnOnTalkBack()
        data.insertStrength()
        open("Strength")

        val base =
            string(
                R.string.program_timeline_current,
                "Base",
                summary(plural(R.plurals.program_repeats_times, 4), plural(R.plurals.program_days, 28)),
            )
        val build =
            string(
                R.string.program_timeline_phase,
                "Build",
                summary(plural(R.plurals.program_repeats_times, 3), plural(R.plurals.program_days, 21)),
            )
        val peak =
            string(R.string.program_timeline_phase, "Peak", string(R.string.program_repeats_forever))
        assertThat(timelineDescriptions())
            .isEqualTo("$base. ${plural(R.plurals.program_break_days, 7)}. $build. $peak")
        rule.onNodeWithTag(TIMELINE_TAG).checkRoboAccessibility(
            roborazziATFAccessibilityCheckOptions = strictAccessibility(),
        )
    }

    @Test
    fun aProgramOpensOnItsCurrentPhaseAndFoldedPhasesAreSummed() {
        data.insertStrength()
        open("Strength")

        rule.onNode(header("Base") and hasStateDescription(string(R.string.program_phase_open))).assertExists()
        absent(hasText(string(R.string.program_day, 8)))
        showItem(header("Peak"))
        rule.onNode(header("Build") and hasStateDescription(string(R.string.program_phase_folded))).assertExists()
        rule.onNode(header("Peak") and hasStateDescription(string(R.string.program_phase_folded))).assertExists()
        rule
            .onNodeWithText(
                summary(
                    plural(R.plurals.program_repeats_times, 3),
                    plural(R.plurals.program_days, 21),
                    plural(R.plurals.program_training_days, 7),
                ),
            ).assertIsDisplayed()
    }

    @Test
    fun openedAndFoldedPhasesStayThatWayWhileInTheProgram() {
        data.insertStrength()
        val restoration = StateRestorationTester(rule)
        open("Strength", restoration)
        rule.onNode(header("Base")).performClick()
        await(header("Base") and hasStateDescription(string(R.string.program_phase_folded)))

        restoration.emulateSavedInstanceStateRestore()

        await(header("Base") and hasStateDescription(string(R.string.program_phase_folded)))
    }

    @Test
    fun aProgramWithOnePhaseListsItsDaysWithoutATimelineOrHeaderAndCannotLoseIt() {
        data.insert(programRow("p", "My split"))
        data.insertPhase("p", "only", 0, null, days = 4)
        open("My split")

        (1..4).forEach {
            showItem(hasText(string(R.string.program_day, it)))
            rule.onNodeWithText(string(R.string.program_day, it)).assertIsDisplayed()
        }
        absent(hasTestTag(TIMELINE_TAG))
        absent(hasText(string(R.string.program_phase, 1)))
        absent(hasContentDescription(string(R.string.item_actions, string(R.string.program_phase, 1))))
        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        await(string(R.string.program_length_and_gap))
        assertOnlyTheProgramCanBeDeleted()
    }

    @Test
    fun aProgramWithOnePhaseAndOneDayOffersNoDelete() {
        data.insert(programRow("p", "My split"))
        data.insertPhase("p", "only", 0, null)
        open("My split")

        absent(hasContentDescription(string(R.string.item_actions, string(R.string.program_phase, 1))))
        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        await(string(R.string.program_length_and_gap))
        assertOnlyTheProgramCanBeDeleted()
        assertThat(phases().single().days.size).isEqualTo(1)
    }

    @Test
    fun aLengthOfANewerVersionIsShownAndCannotBeChanged() {
        data.insert(programRow("p", "My split"))
        data.insertPhase("p", "only", 0, null, lengthKind = "weekly")
        open("My split")

        overflow(R.string.program_length_and_gap)
        await(string(R.string.program_length_read_only))

        absent(hasText(string(R.string.program_length_forever)))
        absent(hasText(string(R.string.program_gap)))
        assertThat(phases().single().length).isEqualTo(PhaseLength.Unknown("weekly"))
    }

    @Test
    fun theLengthOfAOnePhaseProgramIsSetFromItsSettings() {
        data.insert(programRow("p", "My split"))
        data.insertPhase("p", "only", 0, null)
        open("My split")

        overflow(R.string.program_length_and_gap)
        await(string(R.string.program_length))
        absent(hasText(string(R.string.program_phase_name)))
        choose(R.string.program_length_forever)
        awaitGone(hasText(string(R.string.program_gap)))
        closeSheet()

        undoOffered(string(R.string.program_length_changed))
        assertThat(phases().single().length).isEqualTo(PhaseLength.Forever)
    }

    @Test
    fun addingAPhaseShowsTheTimelineAndBothHeadersWithTheDaysInTheFirst() {
        data.insert(programRow("p", "My split"))
        data.insertPhase("p", "only", 0, null, days = 2)
        open("My split")

        overflow(R.string.program_add_phase)

        await(header(string(R.string.program_phase, 1)))
        rule.onNodeWithTag(TIMELINE_TAG).assertIsDisplayed()
        val first = rule.onNode(header(string(R.string.program_phase, 1))).fetchSemanticsNode().boundsInRoot
        val day = rule.onNodeWithText(string(R.string.program_day, 2)).fetchSemanticsNode().boundsInRoot
        showItem(header(string(R.string.program_phase, 2)))
        rule.onNode(header(string(R.string.program_phase, 2))).assertIsDisplayed()
        assertThat(day.top).isGreaterThan(first.top)
        assertThat(phases().map { it.days.size }).containsExactly(2, 1)
    }

    @Test
    fun aChangedLengthShowsAtOnceInTheHeaderAndTimeline() {
        data.insertStrength()
        open("Strength")

        settings("Base")
        choose(R.string.program_length_once)
        closeSheet()

        await(
            summary(
                string(R.string.program_length_once),
                plural(R.plurals.program_days, 7),
                plural(R.plurals.program_training_days, 7),
                plural(R.plurals.program_break_days, 7),
            ),
        )
        assertThat(
            timelineDescriptions().contains(
                summary(string(R.string.program_length_once), plural(R.plurals.program_days, 7)),
            ),
        ).isEqualTo(true)
        undoOffered(string(R.string.program_phase_length_changed, "Base"))
    }

    @Test
    fun aPhaseIsNamedInItsSettings() {
        data.insertStrength()
        open("Strength")

        settings("Base")
        rule.onNode(hasText(string(R.string.program_phase_name))).performTextReplacement("Hypertrophy")
        closeSheet()

        await(header("Hypertrophy"))
        assertThat(phases().first().name).isEqualTo("Hypertrophy")
    }

    @Test
    fun aDuplicatedPhaseFollowsItsSourceWithTheSameDays() {
        data.insertStrength()
        open("Strength")

        menu("Base", R.string.action_duplicate)

        undoOffered(string(R.string.program_item_duplicated, "Base"))
        assertThat(phases().map { it.name }).containsExactly("Base", "Base (copy)", "Build", "Peak")
        assertThat(phases()[1].days.size).isEqualTo(7)
    }

    @Test
    fun aDeletedPhaseComesBackWithUndoAndNoDialogIsShown() {
        data.insertStrength()
        open("Strength")
        val before = phases()

        menu("Build", R.string.action_delete)

        absent(isDialog())
        undoOffered(string(R.string.item_deleted, "Build"))
        assertThat(phases().map { it.name }).containsExactly("Base", "Peak")

        undo()

        rule.awaitItem(header("Build"))
        assertThat(phases()).isEqualTo(before)
    }

    @Test
    fun aNewerChangeReplacesTheSnackbarAndTheSnackbarGoesByItself() {
        data.insertStrength()
        open("Strength")
        menu("Build", R.string.action_delete)
        undoOffered(string(R.string.item_deleted, "Build"))

        menu("Base", R.string.action_duplicate)

        undoOffered(string(R.string.program_item_duplicated, "Base"))
        absent(hasText(string(R.string.item_deleted, "Build")))

        rule.mainClock.advanceTimeBy(SNACKBAR_GONE_MILLIS)

        awaitGone(hasText(string(R.string.action_undo)))
        assertThat(phases().map { it.name }).containsExactly("Base", "Base (copy)", "Peak")
    }

    @Test
    fun phasesAreMovedWithMoveUpAndDownInTheMenuAndAsScreenReaderActions() {
        turnOnTalkBack()
        data.insertStrength()
        open("Strength")

        menu("Base", R.string.action_move_down)
        undoOffered(string(R.string.program_item_moved, "Base", 2))
        assertThat(phases().map { it.name }).containsExactly("Build", "Base", "Peak")

        showItem(header("Base"))
        val actions = rule.onNode(header("Base")).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertThat(actions.map { it.label })
            .containsExactly(string(R.string.action_move_up), string(R.string.action_move_down))
        rule.runOnUiThread { actions.first().action() }

        undoOffered(string(R.string.program_item_moved, "Base", 1))
        assertThat(phases().map { it.name }).containsExactly("Base", "Build", "Peak")
    }
}
