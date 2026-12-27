package dk.rohden.denz.programs.ui

import androidx.activity.BackEventCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.navigation.WithWindowSize
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.testing.AppHandles
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.starterBundle
import dk.rohden.denz.testing.string
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val EXERCISE = "Barbell Chest Press"

/** The panes of a program's editor at the widths of a phone, a small and a large tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w1280dp-h800dp")
class ProgramPanesTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private val structure = hasTestTag(STRUCTURE_PANE_TAG)
    private val session = hasTestTag(SESSION_PANE_TAG)
    private val block = hasTestTag(BLOCK_PANE_TAG)
    private val noSession get() = hasText(string(R.string.program_pane_no_session))
    private val noBlock get() = hasText(string(R.string.program_pane_no_block))

    @Before
    fun program() {
        data.seed(starterBundle())
        data.useWeightUnit(WeightUnit.KG)
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("ph", "strength"))
        data.insertDays(dayRow("d", "strength", "ph"))
        data.insertSessions(
            sessionRow("push", "strength", "d", name = "Push"),
            sessionRow("pull", "strength", "d", 1, "Pull"),
        )
        data.insertBlocks(blockRow("press", "strength", "push", exerciseId("chest_press")))
        data.insertSets(*Array(3) { setRow("press-$it", "strength", "press", it) })
    }

    private fun open(): AppHandles {
        val handles = rule.showApp(masterData = data)
        openStrength()
        return handles
    }

    private fun openStrength() {
        rule.navigationItem(R.string.plan_title).performSemanticsAction(SemanticsActions.OnClick)
        rule.showPlanTab(R.string.plan_tab_programs).performSemanticsAction(SemanticsActions.OnClick)
        rule.await(hasText("Strength"))
        click(hasText("Strength"))
        rule.await(hasText(string(R.string.program_day, 1)))
    }

    private fun click(matcher: SemanticsMatcher) {
        rule.onNode(matcher).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun openSession(name: String = "Push") {
        click(hasText(name) and hasAnyAncestor(structure))
        rule.await(isHeading() and hasText(name) and hasAnyAncestor(session))
        if (name == "Push") rule.await(hasContentDescription(EXERCISE) and hasAnyAncestor(session))
    }

    private fun openBlock() {
        click(hasContentDescription(EXERCISE) and hasClickAction() and hasAnyAncestor(session))
        rule.await(hasText(string(R.string.program_working_sets)))
    }

    private fun back(handles: AppHandles) {
        rule.runOnUiThread { handles.backDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private fun assertGone(matcher: SemanticsMatcher) = rule.onNode(matcher).assertDoesNotExist()

    private fun shown(matcher: SemanticsMatcher) = rule.onNode(matcher).assertIsDisplayed()

    private fun bounds(matcher: SemanticsMatcher) = rule.onNode(matcher).fetchSemanticsNode().boundsInRoot

    private fun assertSideBySide(vararg panes: SemanticsMatcher) {
        panes.forEach { shown(it) }
        panes.map(::bounds).zipWithNext().forEach { (left, right) ->
            assertThat(left.right).isLessThanOrEqualTo(right.left)
        }
    }

    private fun onePaneAtATime() {
        val handles = open()
        shown(structure)
        assertGone(session)
        assertGone(noSession)

        openSession()
        shown(session)
        assertGone(structure)

        openBlock()
        shown(block)
        assertGone(session)
        assertGone(structure)

        back(handles)
        shown(session)
        assertGone(block)
        back(handles)
        shown(structure)
        assertGone(session)
        back(handles)
        rule.await(hasText(string(R.string.program_new)))
    }

    private fun twoPanes() {
        val handles = open()
        assertSideBySide(structure, noSession)
        assertGone(noBlock)

        openSession()
        assertSideBySide(structure, session)

        openBlock()
        assertSideBySide(structure, block)
        assertGone(session)
        // The program's own arrow is beside this one, which leads somewhere else.
        shown(hasContentDescription(string(R.string.program_pane_back_to_session)) and hasAnyAncestor(block))

        back(handles)
        assertSideBySide(structure, session)
        assertGone(block)
        back(handles)
        assertSideBySide(structure, noSession)
        back(handles)
        rule.await(hasText(string(R.string.program_new)))
    }

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp")
    fun aPhoneShowsOnePaneAtATime() = onePaneAtATime()

    @Test
    @Config(qualifiers = "en-rUS-w599dp-h891dp")
    fun justBelow600DpShowsOnePane() = onePaneAtATime()

    @Test
    @Config(qualifiers = "en-rUS-w600dp-h891dp")
    fun from600DpTheProgramAndTheSessionAreSideBySide() = twoPanes()

    @Test
    @Config(qualifiers = "en-rUS-w840dp-h900dp")
    fun at840DpTheBlockOpensOverTheSession() = twoPanes()

    @Test
    @Config(qualifiers = "en-rUS-w1199dp-h800dp")
    fun justBelow1200DpShowsTwoPanes() = twoPanes()

    @Test
    fun onALargeTabletTheProgramSessionAndBlockAreSideBySide() {
        val handles = open()
        assertSideBySide(structure, noSession, noBlock)

        openSession()
        assertSideBySide(structure, session, noBlock)
        openBlock()

        assertSideBySide(structure, session, block)
        // A screen reader goes through one pane before the next.
        listOf(structure, session, block).forEach {
            rule.onNode(it).assert(SemanticsMatcher.expectValue(SemanticsProperties.IsTraversalGroup, true))
        }
        back(handles)
        assertSideBySide(structure, session, noBlock)
        back(handles)
        assertSideBySide(structure, noSession, noBlock)
        back(handles)
        rule.await(hasText(string(R.string.program_new)))
    }

    @Test
    fun anotherSessionReplacesTheSelectedOneAndItsBlock() {
        val handles = open()
        openSession()
        openBlock()

        openSession("Pull")

        assertSideBySide(structure, session, noBlock)
        back(handles)
        assertSideBySide(structure, noSession, noBlock)
    }

    @Test
    fun rotatingKeepsTheSelectionWithTheBlockOverTheSession() {
        var width by mutableIntStateOf(1280)
        val restoration = StateRestorationTester(rule)
        lateinit var handles: AppHandles
        handles =
            rule.showApp(
                setContent = { app -> restoration.setContent { WithWindowSize(width, 800) { app() } } },
                masterData = data,
            )
        openStrength()
        openSession()
        openBlock()
        assertSideBySide(structure, session, block)

        rule.runOnIdle { width = 800 }
        restoration.emulateSavedInstanceStateRestore()
        rule.await(hasText(string(R.string.program_working_sets)))

        assertSideBySide(structure, block)
        assertGone(session)
        back(handles)
        assertSideBySide(structure, session)
        shown(isHeading() and hasText("Push"))
    }

    private fun predictiveBack(
        handles: AppHandles,
        commit: Boolean,
    ) {
        rule.runOnUiThread {
            handles.backDispatcher.dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT))
        }
        rule.waitForIdle()
        rule.runOnUiThread {
            handles.backDispatcher.dispatchOnBackProgressed(
                BackEventCompat(100f, 100f, 0.5f, BackEventCompat.EDGE_LEFT),
            )
        }
        rule.waitForIdle()
        // The session is previewed behind the block.
        rule.onNode(session).assertExists()
        rule.onNode(block).assertExists()
        rule.runOnUiThread {
            if (commit) handles.backDispatcher.onBackPressed() else handles.backDispatcher.dispatchOnBackCancelled()
        }
        rule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp")
    fun theBackGesturePreviewsTheSessionBehindTheBlockOnAPhone() {
        val handles = open()
        openSession()
        openBlock()

        predictiveBack(handles, commit = false)
        shown(block)
        assertGone(session)

        predictiveBack(handles, commit = true)
        shown(session)
        assertGone(block)
    }

    @Test
    fun deletingTheSelectedSessionEmptiesItsPanes() {
        open()
        openSession()
        openBlock()

        click(
            hasContentDescription(
                string(
                    R.string.item_actions,
                    string(R.string.program_session_of_day, "Push", string(R.string.program_day, 1)),
                ),
            ),
        )
        rule.await(hasText(string(R.string.action_delete)))
        click(hasText(string(R.string.action_delete)))

        rule.await(noSession)
        assertSideBySide(structure, noSession, noBlock)
        rule.onNode(hasText(string(R.string.action_undo))).assertIsDisplayed()
    }

    @Test
    fun removingTheSelectedBlockEmptiesItsPaneAndOffersUndoOnce() {
        open()
        openSession()
        openBlock()

        click(hasContentDescription(string(R.string.item_actions, EXERCISE)))
        rule.await(hasText(string(R.string.action_remove)))
        click(hasText(string(R.string.action_remove)))

        rule.await(noBlock)
        assertSideBySide(structure, session, noBlock)
        rule.await(hasText(string(R.string.action_undo)))
        rule.onNode(hasText(string(R.string.action_undo))).assertIsDisplayed()
    }

    @Test
    fun whatIsBeingTypedIsStoredWhenThePaneChanges() {
        open()
        openSession()
        openBlock()
        rule
            .onNode(hasSetTextAction() and hasText(string(R.string.program_notes)))
            .performScrollTo()
            .performTextReplacement("Slow")

        click(hasText("Pull") and hasAnyAncestor(structure))

        data.awaitWrites()
        val day =
            data
                .storedPlan()
                .phases
                .single()
                .days
                .single()
        assertThat(
            day.sessions
                .first()
                .blocks
                .single()
                .notes,
        ).isEqualTo("Slow")
    }
}
