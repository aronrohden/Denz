package dk.rohden.denz.programs.ui

import android.os.Looper
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.R
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.planTab
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.navigation.turnOnTalkBack
import dk.rohden.denz.screenshot.checkAccessibility
import dk.rohden.denz.testing.AppHandles
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

private const val TIMEOUT_MILLIS = 10_000L
private const val DEBOUNCE_MILLIS = 300L

/** The Programs tab of Plan and the program screen, over real storage and without an account or a network. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ProgramScreensTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private val nameField = hasSetTextAction() and hasText(string(R.string.program_name))

    private fun openPrograms(restoration: StateRestorationTester? = null): AppHandles {
        val app =
            if (restoration == null) {
                rule.showApp(masterData = data)
            } else {
                rule.showApp(restoration::setContent, masterData = data)
            }
        rule.navigationItem(R.string.plan_title).performClick()
        rule.showPlanTab(R.string.plan_tab_programs).performClick()
        return app
    }

    private fun await(matcher: SemanticsMatcher) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun await(text: String) = await(hasText(text))

    private fun absent(text: String) = assertThat(rule.onAllNodes(hasText(text)).fetchSemanticsNodes()).isEmpty()

    private fun top(text: String) =
        rule
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun heading(text: String) =
        rule
            .onNode(isHeading() and hasText(text))
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun startBlank() {
        await(string(R.string.program_new))
        rule.onNodeWithText(string(R.string.program_new)).performClick()
        // The empty tab behind the sheet offers Start blank too.
        await(isHeading() and hasText(string(R.string.program_new)))
        val choices = rule.onAllNodes(hasText(string(R.string.program_start_blank)) and hasClickAction())
        choices[choices.fetchSemanticsNodes().lastIndex].performClick()
        await(nameField)
    }

    private fun create(name: String) {
        startBlank()
        rule.onNode(nameField).performTextReplacement(name)
        rule.onNodeWithText(string(R.string.program_create)).performClick()
        await(string(R.string.program_day, 1))
    }

    private fun storedName() = data.storedPrograms().single().name

    // As when the user stops typing, after which the name is stored.
    private fun pause() {
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DEBOUNCE_MILLIS))
        data.awaitWrites()
    }

    private fun openStored(name: String) {
        await(name)
        rule.onNodeWithText(name).performClick()
        await(string(R.string.program_day, 1))
    }

    @Test
    fun aBlankProgramIsCreatedAndItsEditorListsTheDayAndEmptySessionDirectly() {
        openPrograms()

        create("My split")

        assertThat(data.storedPrograms().single().lifecycle).isEqualTo("draft")
        rule.onNode(isHeading() and hasText("My split")).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.program_session, 1)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.program_no_exercises)).assertIsDisplayed()
        assertThat(
            rule.onAllNodes(hasText("phase", substring = true, ignoreCase = true)).fetchSemanticsNodes(),
        ).isEmpty()
        absent(string(R.string.account_message_offline))

        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()

        await("My split")
        assertThat(heading(string(R.string.program_group_drafts))).isLessThan(top("My split"))
        rule.onNodeWithText("1 day").assertIsDisplayed()
        absent(string(R.string.account_message_offline))

        openStored("My split")
        rule.onNodeWithText(string(R.string.program_session, 1)).assertIsDisplayed()
    }

    @Test
    fun leavingWithoutANameStoresNothing() {
        openPrograms()
        startBlank()

        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .performSemanticsAction(SemanticsActions.Dismiss)
        rule.waitForIdle()

        data.awaitWrites()
        assertThat(data.storedPrograms()).isEmpty()
        rule.onNodeWithText(string(R.string.program_none)).assertIsDisplayed()
    }

    @Test
    fun programsAreGroupedUnderTheirLifecycleWithNewProgramPinned() {
        data.insert(programRow("r", "Running"))
        data.insert(programRow("b", "Base 2025", "completed"))
        data.insert(programRow("s", "Strength", "active"))

        openPrograms()

        await("Base 2025")
        val order =
            listOf(
                heading(string(R.string.program_group_active)),
                top("Strength"),
                heading(string(R.string.program_group_drafts)),
                top("Running"),
                heading(string(R.string.program_group_completed)),
                top("Base 2025"),
                top(string(R.string.program_new)),
            )
        assertThat(order).isEqualTo(order.sorted())
    }

    @Test
    fun tappingTheLifecyclePillExplainsIt() {
        data.insert(programRow("r", "Running"))
        openPrograms()
        await("Running")

        rule.onNodeWithContentDescription(string(R.string.program_draft)).performClick()

        await(string(R.string.program_draft_reason))
        rule.onNodeWithText(string(R.string.program_draft_reason)).assertIsDisplayed()
    }

    @Test
    fun aLongPressOnTheLifecyclePillOnlyNamesIt() {
        data.insert(programRow("r", "Running"))
        openPrograms()
        await("Running")

        rule.onNodeWithContentDescription(string(R.string.program_draft)).performTouchInput { longClick() }

        rule
            .onNode(hasText(string(R.string.program_draft)) and hasAnyAncestor(isPopup()), useUnmergedTree = true)
            .assertIsDisplayed()
        absent(string(R.string.program_draft_reason))
    }

    @Test
    fun theScrollPositionIsKeptAcrossTabsAndProcessDeath() {
        repeat(30) { data.insert(programRow("p$it", "Program ${it + 10}")) }
        val restoration = StateRestorationTester(rule)
        openPrograms(restoration)
        await("Program 10")
        rule.onNodeWithTag(PROGRAMS_LIST_TAG).performScrollToNode(hasText("Program 35"))

        rule.showPlanTab(R.string.plan_tab_gyms).performClick()
        rule.showPlanTab(R.string.plan_tab_programs).performClick()

        await("Program 35")
        rule.onNodeWithText("Program 35").assertIsDisplayed()
        absent("Program 10")

        restoration.emulateSavedInstanceStateRestore()

        await("Program 35")
        rule.onNodeWithText("Program 35").assertIsDisplayed()
        absent("Program 10")
    }

    @Test
    fun aChangedNameShowsAtOnceAndIsStoredWithoutSaving() {
        data.insert(programRow("r", "Running"))
        openPrograms()
        // A program without days still opens.
        await("Running")
        rule.onNodeWithText("Running").performClick()
        await(nameField)

        rule.onNode(nameField).performTextReplacement("Running 5k")

        await(isHeading() and hasText("Running 5k"))
        pause()
        assertThat(storedName()).isEqualTo("Running 5k")
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        await("Running 5k")
    }

    @Test
    fun leavingAndRestoringKeepTheChangedName() {
        val restoration = StateRestorationTester(rule)
        openPrograms(restoration)
        create("My split")
        rule.onNode(nameField).performTextReplacement("Upper lower")

        restoration.emulateSavedInstanceStateRestore()

        await(isHeading() and hasText("Upper lower"))
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        await("Upper lower")
        data.awaitWrites()
        assertThat(storedName()).isEqualTo("Upper lower")
    }

    @Test
    fun aNameWithALineBreakIsNotStored() {
        openPrograms()
        create("My split")

        rule.onNode(nameField).performTextReplacement("Push\nPull")

        await(string(R.string.program_name_invalid))
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        await("My split")
        data.awaitWrites()
        assertThat(storedName()).isEqualTo("My split")
    }

    @Test
    fun aRejectedNameGivesTheFieldTheStoredNameBack() {
        openPrograms()
        create("My split")
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_programs BEFORE UPDATE ON program BEGIN SELECT RAISE(ABORT, 'full'); END",
        )

        rule.onNode(nameField).performTextReplacement("Renamed")
        pause()

        await(string(R.string.program_save_failed))
        // The message and the stored name can arrive in separate frames.
        await(nameField and hasText("My split"))
        rule.onNode(nameField and hasText("My split")).assertIsDisplayed()
        assertThat(storedName()).isEqualTo("My split")
    }

    @Test
    fun atTwiceTheFontSizeAProgramCanStillBeCreatedAndRead() {
        RuntimeEnvironment.setFontScale(2f)
        openPrograms()
        startBlank()
        rule.onNode(nameField).performTextReplacement("My split")
        rule.onNodeWithText(string(R.string.program_create)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(string(R.string.program_create)).performClick()
        await(string(R.string.program_day, 1))

        rule.onNodeWithText(string(R.string.program_day, 1)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.program_session, 1)).assertIsDisplayed()
        rule.checkAccessibility()
    }

    @Test
    fun onATabletTheListsStayCentredAndCapped() {
        RuntimeEnvironment.setQualifiers("w1280dp-h800dp")
        data.insert(programRow("r", "Running"))
        openPrograms()
        await("Running")

        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val list = rule.onNodeWithTag(PROGRAMS_LIST_TAG).fetchSemanticsNode().boundsInRoot
        assertThat(list.width).isLessThan(root.width * 0.8f)

        rule.onNodeWithText("Running").performClick()
        await(nameField)
        val items = rule.onNodeWithTag(PROGRAM_ITEMS_TAG).fetchSemanticsNode().boundsInRoot
        val screen = rule.onRoot().fetchSemanticsNode().boundsInRoot
        assertThat(items.width).isLessThan(screen.width * 0.8f)
        // The editor shows its panes side by side, with the program in the first.
        assertThat(items.right).isLessThan(list.center.x)
    }

    @Test
    fun aScreenReaderFindsTheGroupsRowsAndPills() {
        turnOnTalkBack()
        data.insert(programRow("r", "Running"))
        openPrograms()
        await("Running")

        rule.onNode(isHeading() and hasText(string(R.string.program_group_drafts))).assertIsDisplayed()
        rule
            .onNode(hasText("Running") and hasClickAction())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        rule.onNode(hasContentDescription(string(R.string.program_draft)) and hasClickAction()).assertIsDisplayed()
        rule.checkAccessibility()
    }
}
