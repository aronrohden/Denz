package dk.rohden.denz.exercises.ui

import android.os.Looper
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.MuscleGroupEditorRoute
import dk.rohden.denz.navigation.muscleGroupEditorDestination
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.planTab
import dk.rohden.denz.testing.AppHandles
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.muscleGroupEditorViewModel
import dk.rohden.denz.testing.muscleGroupsViewModel
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import kotlinx.serialization.Serializable
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.time.Duration

private const val DEBOUNCE_MILLIS = 300L
private const val TIMEOUT_MILLIS = 10_000L

@Serializable
data object MuscleGroupLinkingRoute

@RunWith(RobolectricTestRunner::class)
class MuscleGroupScreensTest {
    @get:Rule
    val rule = createComposeRule()

    private val data = MasterDataFixture()

    @Before
    fun seed() = data.seed()

    @After
    fun close() = data.close()

    private fun openList(): AppHandles {
        val app = rule.showApp(masterData = data)
        rule.navigationItem(R.string.plan_title).performClick()
        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        rule.onNodeWithText(string(R.string.plan_manage_muscle_groups)).performClick()
        awaitRow("Abductors")
        return app
    }

    private fun showLink(groupId: String): () -> NavHostController {
        lateinit var controller: NavHostController
        rule.setContent {
            controller = rememberNavController()
            DenzTheme {
                NavHost(controller, startDestination = MuscleGroupLinkingRoute) {
                    composable<MuscleGroupLinkingRoute> {
                        Button(onClick = { controller.navigate(MuscleGroupEditorRoute(groupId)) }) { Text("Link") }
                    }
                    muscleGroupEditorDestination(
                        controller,
                        { muscleGroupsViewModel(data) },
                        { muscleGroupEditorViewModel(data) },
                    )
                }
            }
        }
        rule.onNodeWithText("Link").performClick()
        return { controller }
    }

    private fun back(app: AppHandles) = rule.runOnIdle { app.backDispatcher.onBackPressed() }

    private fun row(
        name: String,
        hours: Int = 48,
    ) = hasContentDescription("$name, recovery $hours hours")

    private fun awaitRow(
        name: String,
        hours: Int = 48,
    ) {
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty() &&
                runCatching { rule.onNode(hasScrollToIndexAction()).performScrollToNode(row(name, hours)) }.isSuccess
        }
    }

    private fun openRow(
        name: String,
        hours: Int = 48,
    ) {
        awaitRow(name, hours)
        rule.onNode(row(name, hours)).performClick()
        awaitEditor()
    }

    private fun awaitEditor() =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(stepperValue).fetchSemanticsNodes().isNotEmpty() }

    private val stepperValue
        get() = hasContentDescription(string(R.string.muscle_group_recovery))

    private fun value() = rule.onNode(stepperValue)

    private fun SemanticsNodeInteraction.assertSpokenHours(hours: Int) =
        assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                if (hours == 1) "1 hour" else "$hours hours",
            ),
        )

    private fun increase() =
        rule.onNodeWithContentDescription(string(R.string.stepper_increase, string(R.string.muscle_group_recovery)))

    private fun decrease() =
        rule.onNodeWithContentDescription(string(R.string.stepper_decrease, string(R.string.muscle_group_recovery)))

    private fun enterHours(hours: String) {
        value().performClick()
        rule.onNode(hasSetTextAction() and hasText(string(R.string.stepper_enter_hours))).performTextReplacement(hours)
        rule.onNodeWithText(string(R.string.stepper_confirm)).performClick()
    }

    private fun nameField() = rule.onNode(hasSetTextAction() and hasText(string(R.string.muscle_group_name)))

    // The name is stored a short while after typing stops.
    private fun typeName(name: String) {
        nameField().performTextReplacement(name)
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DEBOUNCE_MILLIS))
        data.awaitWrites()
    }

    private fun addGroup() {
        rule.onNodeWithText(string(R.string.muscle_group_add)).performClick()
        awaitEditor()
    }

    private fun storedHours(slug: String) = checkNotNull(data.row(defaultId(slug))).recoverySeconds / 3600

    private fun awaitStoredHours(
        slug: String,
        hours: Int,
    ) = rule.waitUntil(TIMEOUT_MILLIS) { storedHours(slug) == hours.toDouble() }

    private fun ownNames() = data.stored().filter { it.defaultKey == null }.map { it.name }

    @Test
    fun theOverflowOpensTheGroupsByNameWithTheirRecoveryAndAPinnedAddAction() {
        openList()

        rule.screenTitle(R.string.muscle_groups_title).assertIsDisplayed()
        val tops =
            listOf("Abductors", "Abs", "Adductors", "Biceps").map {
                rule
                    .onNode(row(it))
                    .assertIsDisplayed()
                    .getBoundsInRoot()
                    .top.value
            }
        assertThat(tops).isEqualTo(tops.sorted())
        val add = rule.onNodeWithText(string(R.string.muscle_group_add)).assertIsDisplayed()
        val addBounds = add.getBoundsInRoot()
        assertThat(addBounds.top.value).isGreaterThan(
            rule
                .onRoot()
                .getBoundsInRoot()
                .bottom.value * 0.6f,
        )

        awaitRow("Upper back")
        add.assertIsDisplayed()
    }

    @Test
    fun firstLaunchOfflineAndSignedOutListsTheFineGrainedGroups() {
        openList()

        listOf("Biceps", "Front delts", "Rear delts", "Side delts", "Triceps").forEach {
            awaitRow(it)
            rule.onNode(row(it)).assertIsDisplayed()
        }
    }

    @Test
    fun aRowIsAButtonThatAnnouncesTheNameAndRecoveryPeriod() {
        openList()

        rule
            .onNode(hasContentDescription("Biceps, recovery 48 hours"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
    }

    @Test
    fun aDefaultGroupOpensWithFortyEightHours() {
        openList()

        openRow("Chest")

        rule.screenTitle(R.string.muscle_group_title).assertIsDisplayed()
        nameField().assert(hasText("Chest"))
        value().assertSpokenHours(48)
    }

    @Test
    fun backFromTheListReturnsToTheExercisesTab() {
        val app = openList()

        back(app)

        rule.screenTitle(R.string.plan_title).assertIsDisplayed()
        rule
            .planTab(
                R.string.plan_tab_exercises,
            ).assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
    }

    @Test
    fun anAddedGroupIsStoredWithoutSavingAndAppearsInTheList() {
        val app = openList()
        addGroup()
        rule.screenTitle(R.string.muscle_group_new_title).assertIsDisplayed()

        typeName("Serratus")

        val group = checkNotNull(data.storedNamed("Serratus"))
        assertThat(group.recoverySeconds).isEqualTo(172_800.0)
        back(app)
        awaitRow("Serratus")
        rule.onNode(row("Serratus")).assertIsDisplayed()
    }

    @Test
    fun leavingANewGroupWithoutANameStoresNothing() {
        val app = openList()
        addGroup()

        back(app)

        rule.screenTitle(R.string.muscle_groups_title).assertIsDisplayed()
        data.awaitWrites()
        assertThat(ownNames()).isEmpty()
        assertThat(data.stored().size).isEqualTo(20)
    }

    @Test
    fun aUsedNameShowsAnInlineErrorAndIsNotStored() {
        openList()
        addGroup()

        typeName("biceps ")

        rule.onNodeWithText(string(R.string.muscle_group_error_duplicate)).assertIsDisplayed()
        assertThat(ownNames()).isEmpty()
        assertThat(checkNotNull(data.storedNamed("Biceps")).localRevision).isEqualTo(1L)
    }

    @Test
    fun onlySpacesOrFortyOneCharactersShowAnInlineErrorAndAreNotStored() {
        openList()
        addGroup()

        typeName("   ")
        rule.onNodeWithText(string(R.string.muscle_group_error_empty)).assertIsDisplayed()
        assertThat(ownNames()).isEmpty()

        typeName("a".repeat(41))
        rule
            .onNodeWithText(
                RuntimeEnvironment.getApplication().resources.getQuantityString(
                    R.plurals.muscle_group_error_too_long,
                    40,
                    40,
                ),
            ).assertIsDisplayed()
        assertThat(ownNames()).isEmpty()
    }

    @Test
    fun aPastedLineBreakShowsAnInlineErrorAndIsNotStored() {
        openList()
        addGroup()

        nameField().performTextInput("Serratus\nanterior")
        typeName("Serratus\nanterior")

        rule.onNodeWithText(string(R.string.muscle_group_error_invalid_characters)).assertIsDisplayed()
        assertThat(ownNames()).isEmpty()
    }

    @Test
    fun theNameOfAnArchivedGroupShowsThatItIsArchived() {
        data.archive("Neck")
        openList()
        addGroup()

        typeName("Neck")

        rule.onNodeWithText(string(R.string.muscle_group_error_duplicate_archived)).assertIsDisplayed()
        assertThat(ownNames()).isEmpty()
    }

    @Test
    fun aPickedRecoveryPeriodIsStoredAtOnceAndShownInDaysInTheList() {
        val app = openList()
        openRow("Chest")

        enterHours("72")

        value().assertSpokenHours(72)
        awaitStoredHours("chest", 72)
        back(app)
        awaitRow("Chest", 72)
        rule.onNode(row("Chest", 72)).assert(hasText("3 d"))
    }

    @Test
    fun aTapStepsByOneHour() {
        openList()
        openRow("Chest")

        increase().performClick()
        value().assertSpokenHours(49)
        awaitStoredHours("chest", 49)
        decrease().performClick()
        decrease().performClick()

        value().assertSpokenHours(47)
        awaitStoredHours("chest", 47)
    }

    @Test
    fun holdingAButtonKeepsStepping() {
        openList()
        openRow("Chest")

        rule.mainClock.autoAdvance = false
        increase().performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(1_200)
        increase().performTouchInput { up() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        val hours =
            value()
                .fetchSemanticsNode()
                .config[SemanticsProperties.ProgressBarRangeInfo]
                .current
        assertThat(hours).isGreaterThan(50f)
    }

    @Test
    fun thePickerStopsAtZeroAndAtOneHundredAndSixtyEightHours() {
        openList()
        openRow("Chest")

        enterHours("500")
        value().assertSpokenHours(168)
        increase().assertIsNotEnabled()
        decrease().assertIsEnabled()
        value().performSemanticsAction(SemanticsActions.SetProgress) { it(200f) }
        value().assertSpokenHours(168)

        value().performSemanticsAction(SemanticsActions.SetProgress) { it(-5f) }
        value().assertSpokenHours(0)
        decrease().assertIsNotEnabled()
        increase().assertIsEnabled()
        awaitStoredHours("chest", 0)
    }

    @Test
    fun atTwiceTheFontSizeAScreenReaderCanReadAndStepTheValue() {
        RuntimeEnvironment.setFontScale(2f)
        openList()
        openRow("Chest")

        value().performScrollTo().assertIsDisplayed().assertSpokenHours(48)
        val actions = value().fetchSemanticsNode().config[SemanticsActions.CustomActions]
        rule.runOnIdle { actions.single { it.label.startsWith("Increase") }.action() }
        value().assertSpokenHours(49)
        val next = value().fetchSemanticsNode().config[SemanticsActions.CustomActions]
        rule.runOnIdle { next.single { it.label.startsWith("Decrease") }.action() }

        value().assertSpokenHours(48)
        increase().performScrollTo().assertIsDisplayed()
        decrease().performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aLinkOpensTheEditorOfThatGroupAndBackReturnsToTheLinkingScreen() {
        val controller = showLink(defaultId("chest"))
        awaitEditor()

        rule.screenTitle(R.string.muscle_group_title).assertIsDisplayed()
        nameField().assert(hasText("Chest"))

        rule.runOnIdle { controller().popBackStack() }
        rule.onNodeWithText("Link").assertIsDisplayed()
    }

    @Test
    fun aLinkToADeletedGroupShowsTheListWithoutADialog() {
        data.delete("Chest")

        val controller = showLink(defaultId("chest"))
        awaitRow("Abs")

        rule.screenTitle(R.string.muscle_groups_title).assertIsDisplayed()
        rule.onNode(isDialog()).assertDoesNotExist()
        rule.runOnIdle { controller().popBackStack() }
        rule.onNodeWithText("Link").assertIsDisplayed()
    }
}
