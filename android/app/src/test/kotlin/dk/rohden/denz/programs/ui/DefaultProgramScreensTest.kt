package dk.rohden.denz.programs.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.app.ActivityOptionsCompat
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.recovery.ui.REFUSAL_SHEET_TAG
import dk.rohden.denz.testing.DEMO_CREDIT
import dk.rohden.denz.testing.DEMO_PROGRAM
import dk.rohden.denz.testing.DEMO_PROGRAM_ID
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.defaultBundle
import dk.rohden.denz.testing.demoBundle
import dk.rohden.denz.testing.openedFile
import dk.rohden.denz.testing.portableResource
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val URI = "content://files/program.denz.json"

/** The catalogue of default programs and the ways to a new program, over real storage. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class DefaultProgramScreensTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    /** Stands for the system file picker, in which the user chooses [URI]. */
    private class Picker : ActivityResultRegistryOwner {
        var launches = 0

        override val activityResultRegistry =
            object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) {
                    launches++
                    dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(Uri.parse(URI)))
                }
            }
    }

    private fun openPrograms(picker: Picker? = null) {
        if (picker == null) {
            rule.showApp(masterData = data)
        } else {
            rule.showApp(
                masterData = data,
                setContent = { content ->
                    rule.setContent {
                        CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) { content() }
                    }
                },
            )
        }
        rule.navigationItem(R.string.plan_title).performClick()
        rule.showPlanTab(R.string.plan_tab_programs).performClick()
        rule.await(hasText(string(R.string.program_new)))
    }

    private val startDemo = hasContentDescription(string(R.string.program_start_named, DEMO_PROGRAM))

    private fun click(text: Int) {
        rule.await(hasText(string(text)) and hasClickAction())
        rule.onNode(hasText(string(text)) and hasClickAction()).performClick()
    }

    private fun none(matcher: SemanticsMatcher) =
        assertThat(rule.onAllNodes(matcher).fetchSemanticsNodes(), name = matcher.description).isEmpty()

    private fun offered(vararg texts: Int) {
        rule.await(isHeading() and hasText(string(R.string.program_new)))
        val choices =
            listOf(
                R.string.program_from_catalogue,
                R.string.program_copy_mine,
                R.string.program_import_file,
                R.string.program_start_blank,
            )
        choices.forEach {
            val shown = rule.onAllNodes(hasText(string(it)) and hasClickAction()).fetchSemanticsNodes()
            assertThat(shown.isNotEmpty(), name = string(it)).isEqualTo(it in texts)
        }
    }

    private fun tree(id: String): Program = checkNotNull(runBlocking { data.programRepository.observeTree(id).first() })

    /** The plan without what tells one copy from another. */
    private fun Program.shape() =
        phases.map { phase ->
            listOf(phase.name, phase.length, phase.gapDays) to
                phase.days.map { day ->
                    day.rest to
                        day.sessions.map { session ->
                            listOf(session.name, session.timeOfDayMinutes) to
                                session.blocks.map { block ->
                                    listOf(block.exerciseId, block.optionId, block.notes) to
                                        block.sets.map { it.copy(id = "") }
                                }
                        }
                }
        }

    private fun seedDemo() = data.seed(demoBundle())

    private fun seedDemoWithRecoveryWarnings() {
        seedDemo()
        data.update(checkNotNull(data.storedNamed("Chest")).copy(recoverySeconds = 168.0 * 60 * 60))
        data.awaitWrites()
    }

    private fun refuseNewConflicts() {
        runBlocking { data.preferences.setRecoveryMode(RecoveryMode.REFUSE) }
        data.awaitWrites()
    }

    private fun openPreview() {
        click(R.string.program_new)
        click(R.string.program_from_catalogue)
        rule.await(isHeading() and hasText(string(R.string.program_from_catalogue)))
        rule.await(hasText(DEMO_PROGRAM) and hasClickAction())
        // The tab behind the sheet lists the program too while the user has none of their own.
        val rows = rule.onAllNodes(hasText(DEMO_PROGRAM) and hasClickAction())
        rows[rows.fetchSemanticsNodes().lastIndex].performClick()
        rule.await(isHeading() and hasText(DEMO_PROGRAM))
        rule.await(hasText(string(R.string.program_use)))
    }

    private val hasMoveActions =
        SemanticsMatcher("can be moved by a screen reader") { node ->
            val moves = listOf(string(R.string.action_move_up), string(R.string.action_move_down))
            node.config
                .getOrNull(SemanticsActions.CustomActions)
                .orEmpty()
                .any { it.label in moves }
        }

    /** Nothing on the screen changes the plan, for touch or for a screen reader. */
    private fun assertNothingToChange() {
        none(hasMoveActions)
        none(hasSetTextAction())
        none(hasContentDescription(string(R.string.action_more_options)))
        none(hasContentDescription(string(R.string.program_reorder, ""), substring = true))
        none(hasContentDescription(string(R.string.item_actions, ""), substring = true))
        listOf(
            R.string.program_add_day,
            R.string.program_add_session,
            R.string.program_add_phase,
            R.string.program_add_exercise,
            R.string.program_add_from_file,
            R.string.program_swap_exercise,
            R.string.program_add_set,
            R.string.program_add_warmup,
            R.string.program_session_set_time,
        ).forEach { none(hasText(string(it))) }
    }

    private fun back() {
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        rule.waitForIdle()
    }

    @Test
    fun useThisProgramGivesTheUserADraftCopyWithTheSameStructureAndCredit() {
        seedDemo()
        val row = data.programRow(DEMO_PROGRAM_ID)
        val plan = tree(DEMO_PROGRAM_ID)
        openPrograms()
        openPreview()

        click(R.string.program_use)

        rule.await(hasSetTextAction() and hasText(string(R.string.program_name)))
        data.awaitWrites()
        val copy = data.storedPrograms().single()
        assertThat(copy.name).isEqualTo("$DEMO_PROGRAM (2)")
        assertThat(copy.lifecycle).isEqualTo("draft")
        assertThat(copy.creditName).isEqualTo(DEMO_CREDIT)
        assertThat(copy.defaultKey).isNull()
        assertThat(tree(copy.id).shape()).isEqualTo(plan.shape())
        assertThat(data.programRow(DEMO_PROGRAM_ID)).isEqualTo(row)
        assertThat(tree(DEMO_PROGRAM_ID)).isEqualTo(plan)
        // Leaving the copy does not come back to the preview.
        back()
        rule.await(hasText(copy.name))
        none(hasText(string(R.string.program_use)))
    }

    @Test
    fun defaultProgramPreviewUsesTheRealRecoveryChecker() {
        seedDemoWithRecoveryWarnings()
        openPrograms()
        openPreview()

        rule.await(hasContentDescription("Recovery warning: Chest, 48 of 168 hours"))
        rule.onNodeWithText("Chest 48h/168h").assertIsDisplayed()
        rule.onNodeWithText("Move day").assertDoesNotExist()
        assertNothingToChange()
    }

    @Test
    fun copyingAFlaggedDefaultProgramKeepsItsRecoveryWarning() {
        seedDemoWithRecoveryWarnings()
        refuseNewConflicts()
        openPrograms()
        openPreview()
        rule.await(hasContentDescription("Recovery warning: Chest, 48 of 168 hours"))

        click(R.string.program_use)

        rule.await(hasSetTextAction() and hasText(string(R.string.program_name)))
        data.awaitWrites()
        val copy = data.storedPrograms().single()
        assertThat(copy.defaultKey).isNull()
        rule.await(hasContentDescription("Recovery warning: Chest, 48 of 168 hours"))
        rule.onNodeWithText("Chest 48h/168h").assertIsDisplayed()
    }

    @Test
    fun startingAFlaggedDefaultProgramInRefuseModeCreatesAnActiveCopyWithTheSameWarning() {
        seedDemoWithRecoveryWarnings()
        refuseNewConflicts()
        openPrograms()
        openPreview()
        rule.await(hasContentDescription("Recovery warning: Chest, 48 of 168 hours"))

        rule.onNodeWithText(string(R.string.program_start)).performClick()
        rule.confirmStartToday()

        rule.await(hasSetTextAction() and hasText(string(R.string.program_name)))
        data.awaitWrites()
        val copy = data.storedPrograms().single()
        assertThat(copy.lifecycle).isEqualTo("active")
        assertThat(copy.defaultKey).isNull()
        assertThat(tree(copy.id).shape()).isEqualTo(tree(DEMO_PROGRAM_ID).shape())
        rule.await(hasContentDescription("Recovery warning: Chest, 48 of 168 hours"))
        rule.onNodeWithText("Chest 48h/168h").assertIsDisplayed()
        none(hasTestTag(REFUSAL_SHEET_TAG))
    }

    @Test
    fun theDemoProgramOpensWithoutAnyWayToChangeItAndWithItsActionsAtTheBottom() {
        seedDemo()
        openPrograms()

        openPreview()

        listOf("Base", "Peak", "Push", string(R.string.program_day, 1)).forEach {
            rule.showItem(hasText(it, substring = true))
        }
        rule.showItem(hasText(DEMO_CREDIT, substring = true))
        rule.onNodeWithText(string(R.string.program_use)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.program_start)).assertIsDisplayed()
        val heading = rule.onNode(isHeading() and hasText(DEMO_PROGRAM)).fetchSemanticsNode()
        val start = rule.onNodeWithText(string(R.string.program_start)).fetchSemanticsNode()
        assertThat(start.boundsInRoot.top).isGreaterThan(heading.boundsInRoot.top + 500f)
        assertNothingToChange()
    }

    @Test
    fun aSessionAndAnExerciseOfTheDemoProgramCanOnlyBeRead() {
        seedDemo()
        openPrograms()
        openPreview()

        rule.showItem(hasText("Push", substring = true) and hasClickAction())
        rule
            .onNode(
                hasText("Push", substring = true) and hasClickAction(),
            ).performSemanticsAction(SemanticsActions.OnClick)

        rule.await(hasContentDescription("Chest Press", substring = true))
        assertNothingToChange()

        rule
            .onNode(
                hasText("per hand", substring = true) and hasClickAction(),
            ).performSemanticsAction(SemanticsActions.OnClick)

        rule.await(hasText("Slowly"))
        rule.await(hasText(string(R.string.program_working_sets)))
        assertNothingToChange()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun thePanesOfTheDemoProgramCanOnlyBeReadOnATabletToo() {
        seedDemo()
        openPrograms()
        openPreview()

        rule.showItem(hasText("Push", substring = true) and hasClickAction())
        rule
            .onNode(
                hasText("Push", substring = true) and hasClickAction(),
            ).performSemanticsAction(SemanticsActions.OnClick)
        rule.await(hasContentDescription("Chest Press", substring = true))
        rule
            .onNode(
                hasText("per hand", substring = true) and hasClickAction(),
            ).performSemanticsAction(SemanticsActions.OnClick)

        rule.await(hasText("Slowly"))
        assertNothingToChange()
    }

    @Test
    fun startingFromThePreviewCreatesAndOpensAnActiveCopy() {
        seedDemo()
        openPrograms()
        openPreview()

        rule.onNodeWithText(string(R.string.program_start)).performClick()
        rule.confirmStartToday()

        rule.await(hasSetTextAction() and hasText(string(R.string.program_name)))
        data.awaitWrites()
        assertThat(data.storedPrograms().single().lifecycle).isEqualTo("active")
        assertThat(data.storedPrograms().single().name).isEqualTo("$DEMO_PROGRAM (2)")
        assertThat(checkNotNull(data.programRow(DEMO_PROGRAM_ID)).lifecycle).isEqualTo("draft")
    }

    @Test
    fun aNoviceStartsTheDemoProgramInTwoTaps() {
        seedDemo()
        openPrograms()
        rule.await(startDemo)

        rule.onNode(startDemo).performClick()
        rule.confirmStartToday()

        rule.await(hasText(string(R.string.program_group_active)))
        data.awaitWrites()
        val copy = data.storedPrograms().single()
        assertThat(copy.name).isEqualTo("$DEMO_PROGRAM (2)")
        assertThat(copy.lifecycle).isEqualTo("active")
        assertThat(copy.creditName).isEqualTo(DEMO_CREDIT)
        assertThat(tree(copy.id).shape()).isEqualTo(tree(DEMO_PROGRAM_ID).shape())
        rule.onNodeWithText(copy.name).assertIsDisplayed()
        none(startDemo)
    }

    @Test
    fun withNothingInTheCatalogueTheEmptyTabOffersStartBlank() {
        data.seed(defaultBundle())
        openPrograms()

        // The New program button shows before the programs are read.
        rule.await(hasText(string(R.string.program_none)))
        rule.onNodeWithText(string(R.string.program_none)).assertIsDisplayed()
        click(R.string.program_start_blank)

        rule.await(hasSetTextAction() and hasText(string(R.string.program_name)))
    }

    @Test
    fun allFourWaysToANewProgramAreOffered() {
        seedDemo()
        data.insert(programRow("s", "Strength"))
        openPrograms()
        rule.await(hasText("Strength"))

        click(R.string.program_new)

        offered(
            R.string.program_from_catalogue,
            R.string.program_copy_mine,
            R.string.program_import_file,
            R.string.program_start_blank,
        )
    }

    @Test
    fun copyOneOfMineOpensACopyOfTheChosenProgram() {
        data.insert(programRow("s", "Strength"))
        openPrograms()
        rule.await(hasText("Strength"))
        click(R.string.program_new)
        click(R.string.program_copy_mine)
        rule.await(isHeading() and hasText(string(R.string.program_copy_mine)))

        val rows = rule.onAllNodes(hasText("Strength") and hasClickAction())
        rows[rows.fetchSemanticsNodes().lastIndex].performClick()

        rule.await(hasSetTextAction() and hasText(string(R.string.program_name)))
        data.awaitWrites()
        assertThat(data.storedPrograms().map { it.name.startsWith("Strength") }).containsExactly(true, true)
    }

    @Test
    fun importFileShowsThePreviewOfThePickedFile() {
        data.seed()
        openedFile(URI, portableResource("v3/program.denz.json"))
        val picker = Picker()
        openPrograms(picker)
        click(R.string.program_new)

        click(R.string.program_import_file)

        rule.await(isHeading() and hasText(string(R.string.import_title)))
        rule.await(hasText("My split", substring = true))
        assertThat(picker.launches).isEqualTo(1)
    }

    @Test
    fun hiddenDefaultProgramsAreNotOfferedAndTheUsersCopiesStillWork() {
        seedDemo()
        openPrograms()
        rule.await(startDemo)
        rule.onNode(startDemo).performClick()
        rule.confirmStartToday()
        rule.await(hasText(string(R.string.program_group_active)))
        data.defaultContent.setShowDefaultPrograms(false)
        data.awaitWrites()
        val copy = data.storedPrograms().single()

        rule.await(hasText(copy.name))
        click(R.string.program_new)

        offered(R.string.program_copy_mine, R.string.program_import_file, R.string.program_start_blank)
        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .performSemanticsAction(SemanticsActions.Dismiss)
        rule.onNodeWithText(copy.name).performClick()
        rule.await(hasSetTextAction() and hasText(string(R.string.program_name)))
    }

    @Test
    fun hiddenDefaultProgramsAreNotOnTheEmptyTab() {
        seedDemo()
        data.defaultContent.setShowDefaultPrograms(false)
        data.awaitWrites()

        openPrograms()

        // The New program button shows before the programs are read.
        rule.await(hasText(string(R.string.program_none)))
        rule.onNodeWithText(string(R.string.program_none)).assertIsDisplayed()
        none(startDemo)
        click(R.string.program_new)
        offered(R.string.program_import_file, R.string.program_start_blank)
    }

    @Test
    fun withoutADefaultProgramTheCatalogueIsNotOffered() {
        data.seed(defaultBundle())
        openPrograms()

        click(R.string.program_new)

        offered(R.string.program_import_file, R.string.program_start_blank)
    }
}
