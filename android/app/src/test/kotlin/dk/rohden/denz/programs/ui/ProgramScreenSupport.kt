package dk.rohden.denz.programs.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import dk.rohden.denz.R
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

private const val TIMEOUT_MILLIS = 10_000L

fun ComposeContentTestRule.await(matcher: SemanticsMatcher) =
    waitUntil(TIMEOUT_MILLIS) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

fun ComposeContentTestRule.awaitGone(matcher: SemanticsMatcher) =
    waitUntil(TIMEOUT_MILLIS) { onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }

/**
 * Waits for something other than the screen, such as what is stored. The main thread is the thread of the test, so
 * what an edit still has to do there only runs while the rule waits to be idle.
 */
fun ComposeContentTestRule.awaitTrue(condition: () -> Boolean) =
    waitUntil(TIMEOUT_MILLIS) {
        waitForIdle()
        condition()
    }

/** Confirms the start date sheet, on which today is preselected. */
fun ComposeContentTestRule.confirmStartToday() {
    await(hasText(string(R.string.schedule_start_confirm)))
    onNodeWithText(string(R.string.schedule_start_confirm)).performClick()
    waitForIdle()
}

/** Goes from the start of the app to the screen of the program called [name]. */
fun ComposeContentTestRule.openProgram(
    data: MasterDataFixture,
    name: String,
) {
    showApp(masterData = data)
    navigationItem(R.string.plan_title).performClick()
    showPlanTab(R.string.plan_tab_programs).performClick()
    await(hasText(name))
    onNodeWithText(name).performClick()
    await(isHeading() and hasText(name))
    await(hasText(string(R.string.program_day, 1)))
}

fun ComposeContentTestRule.showItem(matcher: SemanticsMatcher) =
    onNodeWithTag(PROGRAM_ITEMS_TAG).performScrollToNode(matcher)

/** Waits until the program's list has the item, which an edit or a recovery result adds off the main thread. */
fun ComposeContentTestRule.awaitItem(matcher: SemanticsMatcher) =
    waitUntil(TIMEOUT_MILLIS) { runCatching { showItem(matcher) }.isSuccess }

fun itemActions(name: String): SemanticsMatcher = hasContentDescription(string(R.string.item_actions, name))

/** Opens the actions of the item called [name], as a screen reader does, since a row can lie behind a bar. */
fun ComposeContentTestRule.openActions(name: String) {
    showItem(itemActions(name))
    onNode(itemActions(name)).performSemanticsAction(SemanticsActions.OnClick)
    waitForIdle()
}

fun ComposeContentTestRule.choose(
    name: String,
    action: Int,
) {
    openActions(name)
    await(hasText(string(action)))
    onNodeWithText(string(action)).performClick()
    waitForIdle()
}

/** The only program as storage has it, after the writes that were asked for. */
fun MasterDataFixture.storedPlan(): Program {
    awaitWrites()
    val id = storedPrograms().single().id
    return checkNotNull(runBlocking { programRepository.observeTree(id).first() })
}
