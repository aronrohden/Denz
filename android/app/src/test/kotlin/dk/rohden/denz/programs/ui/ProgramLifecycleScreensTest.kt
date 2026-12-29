package dk.rohden.denz.programs.ui

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.espresso.Espresso
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isLessThan
import dk.rohden.denz.R
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.insertPlanned
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** Start, Restart, Copy and Delete on the Programs tab and the program screen, over real storage. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ProgramLifecycleScreensTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private fun openPrograms(vararg listed: String) {
        rule.showApp(masterData = data)
        rule.navigationItem(R.string.plan_title).performClick()
        rule.showPlanTab(R.string.plan_tab_programs).performClick()
        listed.forEach { await(it) }
    }

    private fun open(name: String) {
        rule.onNodeWithText(name).performClick()
        rule.await(isHeading() and hasText(name))
        rule.await(hasContentDescription(string(R.string.action_more_options)))
    }

    private fun await(text: String) = rule.await(hasText(text))

    private fun absent(text: String) = assertThat(rule.onAllNodes(hasText(text)).fetchSemanticsNodes()).isEmpty()

    private fun click(action: Int) {
        await(string(action))
        rule.onNodeWithText(string(action)).performClick()
        rule.waitForIdle()
    }

    private fun top(matcher: SemanticsMatcher) =
        rule
            .onNode(matcher)
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun overflow() = rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()

    private fun navigateUp() = rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()

    private fun heading(group: Int) = isHeading() and hasText(string(group))

    private fun today() = LocalDate.ofInstant(data.clock.instant(), ZoneId.systemDefault()).toEpochDay()

    private fun runStartDays(programId: String) =
        runBlocking(Dispatchers.IO) { data.database.programRunDao().findLiveForProgram(programId) }.map { it.startDay }

    @Test
    fun aDraftHasStartPinnedAndItsOtherActionsInTheOverflow() {
        data.insert(programRow("r", "Running"))
        openPrograms("Running")

        open("Running")

        rule.onNodeWithText(string(R.string.program_start)).assertIsDisplayed()
        absent(string(R.string.program_restart))
        overflow()
        await(string(R.string.action_copy))
        listOf(R.string.action_copy, R.string.program_add_phase, R.string.action_delete).forEach {
            rule.onNode(hasText(string(it)) and hasAnyAncestor(isPopup())).assertIsDisplayed()
        }
    }

    @Test
    fun startingAsksForADateAndMakesTheProgramActiveFromToday() {
        data.insert(programRow("r", "Running"))
        data.insert(programRow("s", "Strength", "active"))
        openPrograms("Running")
        open("Running")

        click(R.string.program_start)
        await(string(R.string.schedule_start_date_title))
        Espresso.pressBack()
        rule.awaitGone(hasText(string(R.string.schedule_start_date_title)))
        data.awaitWrites()
        assertThat(data.programRow("r")!!.lifecycle).isEqualTo("draft")
        assertThat(runStartDays("r")).isEmpty()

        click(R.string.program_start)
        rule.confirmStartToday()

        rule.awaitGone(hasText(string(R.string.program_start)))
        assertThat(rule.onAllNodes(isDialog()).fetchSemanticsNodes()).isEmpty()
        data.awaitWrites()
        assertThat(data.programRow("r")!!.lifecycle).isEqualTo("active")
        assertThat(runStartDays("r")).containsExactly(today())
        navigateUp()
        rule.await(heading(R.string.program_group_active))
        rule.awaitGone(heading(R.string.program_group_drafts))
        rule.onNodeWithText("Running").assertIsDisplayed()
        rule.onNodeWithText("Strength").assertIsDisplayed()
    }

    @Test
    fun aCompletedProgramHasRestartPinnedAndBecomesActive() {
        data.insert(programRow("b", "Base 2025", "completed"))
        openPrograms("Base 2025")
        open("Base 2025")
        absent(string(R.string.program_start))

        click(R.string.program_restart)
        rule.confirmStartToday()

        rule.awaitGone(hasText(string(R.string.program_restart)))
        data.awaitWrites()
        assertThat(data.programRow("b")!!.lifecycle).isEqualTo("active")
        assertThat(runStartDays("b")).containsExactly(today())
        navigateUp()
        rule.await(heading(R.string.program_group_active))
        assertThat(top(heading(R.string.program_group_active))).isLessThan(top(hasText("Base 2025")))
    }

    @Test
    fun anActiveProgramShowsNoStart() {
        data.insert(programRow("s", "Strength", "active"))
        openPrograms("Strength")

        open("Strength")

        absent(string(R.string.program_start))
        absent(string(R.string.program_restart))
    }

    @Test
    fun deletingFromTheRowAsksNothingAndUndoBringsItBack() {
        data.insertPlanned()
        openPrograms("Strength")

        rule.onNode(itemActions("Strength")).performClick()
        click(R.string.action_delete)

        await("Strength deleted")
        assertThat(rule.onAllNodes(isDialog()).fetchSemanticsNodes()).isEmpty()
        rule.onNodeWithText(string(R.string.program_none)).assertIsDisplayed()

        click(R.string.action_undo)

        await("Strength")
        data.awaitWrites()
        assertThat(data.storedPlan().phases.map { it.name }).isEqualTo(listOf("Base", "Peak"))
    }

    @Test
    fun deletingFromTheProgramScreenReturnsToTheListWithUndo() {
        data.insertPlanned()
        openPrograms("Strength")
        open("Strength")

        overflow()
        click(R.string.action_delete)

        await("Strength deleted")
        assertThat(rule.onAllNodes(isDialog()).fetchSemanticsNodes()).isEmpty()
        rule.onNodeWithText(string(R.string.program_none)).assertIsDisplayed()
        data.awaitWrites()
        assertThat(data.storedPrograms()).isEmpty()

        click(R.string.action_undo)

        await("Strength")
    }

    @Test
    fun aLongPressOnARowOffersCopyWhichAddsADraft() {
        data.insert(programRow("s", "Strength", "active"))
        openPrograms("Strength")

        rule.onNodeWithText("Strength").performTouchInput { longClick() }
        click(R.string.action_copy)

        await("Strength (copy)")
        assertThat(top(hasText("Strength (copy)"))).isGreaterThan(top(heading(R.string.program_group_drafts)))
    }

    @Test
    fun copyingFromTheProgramScreenOpensTheCopy() {
        data.insertPlanned()
        openPrograms("Strength")
        open("Strength")

        overflow()
        click(R.string.action_copy)

        rule.await(isHeading() and hasText("Strength (copy)"))
        rule.await(hasText(string(R.string.program_start)))
        navigateUp()
        rule.await(heading(R.string.program_group_drafts))
        rule.onNodeWithText("Strength (copy)").assertIsDisplayed()
        rule.onNodeWithText("Strength").assertIsDisplayed()
    }
}
