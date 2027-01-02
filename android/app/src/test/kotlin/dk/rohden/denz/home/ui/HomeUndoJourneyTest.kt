package dk.rohden.denz.home.ui

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import dk.rohden.denz.R
import dk.rohden.denz.data.program.start
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
import dk.rohden.denz.testing.string
import dk.rohden.denz.workout.ui.WorkoutFlowBase
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.LocalDate

/** Schedule changes made outside Home's cards and undone on Home, over real storage. */
internal class HomeUndoJourneyTest : WorkoutFlowBase() {
    @Test
    fun aSkipMadeOnTheCalendarCanBeUndoneOnHome() {
        seedStrength()
        showPlan()
        val legs = string(R.string.calendar_session_heading, "Strength", "Legs")
        awaitText(legs)
        assertThat(decisions()).isEmpty()

        rule.onNodeWithText(legs).performClick()
        skipInThePreview()
        closeThePreview()

        openHome()
        awaitStored { shows("Row", string(R.string.schedule_start_early)) }
        rule.onNodeWithText("Legs").assertDoesNotExist()
        undoOnHome()
    }

    @Test
    fun aSkipMadeInAPreviewOpenedFromHomeCanBeUndoneOnHome() {
        seedStrength()
        showPlan()
        openHome()
        awaitStored { shows("Legs", string(R.string.home_card_tomorrow)) }
        assertThat(decisions()).isEmpty()

        rule.onNodeWithText("Legs").performClick()
        skipInThePreview()
        closeThePreview()

        awaitStored { shows("Row", string(R.string.schedule_start_early)) }
        rule.onNodeWithText("Legs").assertDoesNotExist()
        undoOnHome()
    }

    private fun skipInThePreview() {
        awaitTag("session_preview_screen")
        val skip = string(R.string.home_detail_skip)
        awaitStored { rule.onAllNodesWithContentDescription(skip).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription(skip).performClick()
        awaitStored { decisions().isNotEmpty() }
    }

    private fun closeThePreview() {
        rule.runOnIdle { navController.popBackStack() }
        rule.waitForIdle()
    }

    private fun undoOnHome() {
        awaitText(string(R.string.schedule_applied_skip))
        assertThat(decisions().map { it.kind to it.sessionId }).containsExactly("skip_session" to "Legs")

        rule.onNodeWithText(string(R.string.action_undo)).performClick()

        awaitStored { decisions().isEmpty() && shows("Legs", string(R.string.home_card_tomorrow)) }
    }

    /** "Pull" today, "Legs" tomorrow and "Row" the day after. */
    private fun seedStrength() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("base", "strength", name = "Base"))
        listOf("Pull", "Legs", "Row").forEachIndexed { index, name ->
            data.insertDays(dayRow("day-$index", "strength", "base", position = index))
            data.insertSessions(sessionRow(name, "strength", "day-$index", name = name))
            data.insertBlocks(blockRow("$name-block", "strength", name, "press"))
            data.insertSets(setRow("$name-set", "strength", "$name-block"))
        }
        runBlocking { data.planWriter.start("strength", LocalDate.now(data.clock)).await() }
    }

    private fun decisions() = runBlocking { data.database.scheduleDecisionDao().findLiveForProgram("strength") }

    private fun openHome() = rule.navigationItem(R.string.home_title).performClick()

    private fun shows(
        name: String,
        text: String,
    ) = rule
        .onAllNodes(
            hasText(text) and hasAnyAncestor(hasTestTag(WORKOUT_CARD_TAG) and hasAnyDescendant(hasText(name))),
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        .isNotEmpty()
}
