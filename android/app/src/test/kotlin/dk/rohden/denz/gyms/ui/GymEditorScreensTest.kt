package dk.rohden.denz.gyms.ui

import android.content.Context
import android.os.Looper
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.testing.AppHandles
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.gymEquipmentRow
import dk.rohden.denz.testing.gymPlateRow
import dk.rohden.denz.testing.gymRow
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

private const val DEBOUNCE_MILLIS = 300L
private const val TIMEOUT_MILLIS = 10_000L

/** Creating, choosing and deleting gyms through the Gyms tab and the editor, signed out and without a network. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class GymEditorScreensTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private lateinit var app: AppHandles

    @Before
    fun seed() = data.seed()

    private fun openGyms() {
        app = rule.showApp(masterData = data)
        rule.navigationItem(R.string.plan_title).performClick()
        rule.showPlanTab(R.string.plan_tab_gyms).performClick()
        await("My gym")
    }

    private fun await(text: String) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun awaitGone(text: String) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }

    private fun back() = rule.runOnIdle { app.backDispatcher.onBackPressed() }

    // A gym named Home would otherwise also be the navigation item.
    private fun rowMatcher(name: String) =
        hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    private fun row(name: String) = rule.onNode(rowMatcher(name))

    private fun awaitRow(name: String) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(rowMatcher(name)).fetchSemanticsNodes().isNotEmpty() }

    // Typed values are stored a short while after typing stops.
    private fun settle() {
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DEBOUNCE_MILLIS))
        data.awaitWrites()
    }

    private fun actions(name: String) = rule.onNodeWithContentDescription(string(R.string.item_actions, name))

    private fun openNewGym() {
        rule.onNodeWithText(string(R.string.gym_new)).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun type(name: String) = rule.onNode(hasSetTextAction()).performTextReplacement(name)

    private fun names() = data.storedGyms().map { it.name }.sorted()

    private fun top(text: String) =
        rule
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun defaultSwitch() = rule.onNode(isToggleable() and hasText(string(R.string.gym_default_switch)))

    private fun defaultPills() = rule.onAllNodesWithContentDescription(string(R.string.gym_default))

    @Test
    fun aGymCreatedFromNewGymIsStoredAndListedWithoutTheDefaultPill() {
        openGyms()

        openNewGym()
        type("Home")
        settle()

        assertThat(data.storedGyms().single { it.name == "Home" }.everythingAvailable).isTrue()
        back()
        awaitRow("Home")
        defaultPills().assertCountEquals(1)
        assertThat(top(string(R.string.gym_default))).isLessThan(row("Home").fetchSemanticsNode().boundsInRoot.top)
    }

    @Test
    fun leavingTheEditorWithoutANameStoresNoGym() {
        openGyms()
        openNewGym()

        back()

        await("My gym")
        data.awaitWrites()
        assertThat(names()).containsExactly("My gym")
    }

    @Test
    fun aNameAnotherGymHasShowsAnErrorAndIsNotStored() {
        data.insert(gymRow("home", "Home"))
        openGyms()
        openNewGym()

        type("HOME")

        await(string(R.string.item_error_duplicate))
        rule.onNodeWithText(string(R.string.item_error_duplicate)).assertIsDisplayed()
        back()
        await("My gym")
        data.awaitWrites()
        assertThat(names()).containsExactly("Home", "My gym")
    }

    @Test
    fun anEmptyTooLongOrMultiLineNameShowsAnErrorAndIsNotStored() {
        openGyms()
        openNewGym()
        val tooLong =
            ApplicationProvider
                .getApplicationContext<Context>()
                .resources
                .getQuantityString(R.plurals.item_error_too_long, 40, 40)

        listOf(
            "   " to string(R.string.item_error_empty),
            "a".repeat(41) to tooLong,
            "Ho\nme" to string(R.string.item_error_invalid_characters),
        ).forEach { (name, error) ->
            type(name)

            await(error)
            rule.onNodeWithText(error).assertIsDisplayed()
        }
        back()
        await("My gym")
        data.awaitWrites()
        assertThat(names()).containsExactly("My gym")
    }

    @Test
    fun setAsDefaultMovesThePillAndTheGymToTheTop() {
        data.insert(gymRow("home", "Zulu"))
        openGyms()
        await("Zulu")

        actions("Zulu").performClick()
        rule.onNodeWithText(string(R.string.gym_set_default)).performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { top("Zulu") < top("My gym") }
        defaultPills().assertCountEquals(1)
        assertThat(top(string(R.string.gym_default))).isLessThan(top("My gym"))
        data.awaitWrites()
        assertThat(data.preferencesRow()?.defaultGymId).isEqualTo("home")
    }

    @Test
    fun longPressingARowOpensItsActions() {
        data.insert(gymRow("home", "Home"))
        openGyms()
        awaitRow("Home")

        row("Home").performTouchInput { longClick() }

        rule.onNodeWithText(string(R.string.gym_set_default)).assertIsDisplayed()
    }

    @Test
    fun theEditorShowsTheDefaultAsOnAndCannotSwitchItOff() {
        openGyms()

        rule.onNodeWithText("My gym").performClick()
        await(string(R.string.gym_default_switch))

        defaultSwitch().assertIsOn().assertIsNotEnabled()
        rule.onNodeWithText(string(R.string.gym_default_locked)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.action_delete)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.gym_delete_unavailable)).assertIsDisplayed()
    }

    @Test
    fun switchingTheDefaultOnInTheEditorMakesTheGymTheDefault() {
        data.insert(gymRow("home", "Home"))
        openGyms()
        awaitRow("Home")
        row("Home").performClick()
        await(string(R.string.gym_default_switch))

        defaultSwitch().performClick()

        await(string(R.string.gym_default_locked))
        defaultSwitch().assertIsOn().assertIsNotEnabled()
        data.awaitWrites()
        assertThat(data.preferencesRow()?.defaultGymId).isEqualTo("home")
    }

    @Test
    fun aDeletedGymIsBackWithItsInventoryAndPlatesAfterUndo() {
        val barbell = gymEquipmentRow("central", equipmentId("barbell"))
        val plate = gymPlateRow("central", 5_000)
        data.insert(gymRow("central", "Central", everythingAvailable = false))
        data.insert(barbell)
        data.insert(plate)
        openGyms()
        await("Central")

        actions("Central").performClick()
        rule.onNodeWithText(string(R.string.action_delete)).performClick()

        awaitGone("Central")
        data.awaitWrites()
        assertThat(data.gymRow("central")?.deletedAt).isNotNull()
        rule.onNodeWithText(string(R.string.action_undo)).performClick()
        await("Central")
        data.awaitWrites()
        assertThat(data.gymRow("central")?.deletedAt).isNull()
        assertThat(data.gymEquipmentRows(barbell.id).single().deletedAt).isNull()
        assertThat(data.gymPlateRows(plate.id).single().deletedAt).isNull()
    }

    @Test
    fun deletingInTheEditorReturnsToTheListWithAnUndo() {
        data.insert(gymRow("central", "Central"))
        openGyms()
        await("Central")
        rule.onNodeWithText("Central").performClick()
        await(string(R.string.action_delete))

        rule.onNodeWithText(string(R.string.action_delete)).performClick()

        await(string(R.string.item_deleted, "Central"))
        awaitGone("Central")
        rule.screenTitle(R.string.plan_title).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.action_undo)).performClick()
        await("Central")
        data.awaitWrites()
        assertThat(data.gymRow("central")?.deletedAt).isNull()
    }

    @Test
    fun undoAfterTheNameWasTakenSaysSoAndLeavesTheGymDeleted() {
        val barbell = gymEquipmentRow("central", equipmentId("barbell"))
        val plate = gymPlateRow("central", 5_000)
        data.insert(gymRow("central", "Central", everythingAvailable = false))
        data.insert(barbell)
        data.insert(plate)
        openGyms()
        await("Central")
        actions("Central").performClick()
        rule.onNodeWithText(string(R.string.action_delete)).performClick()
        awaitGone("Central")

        undoWithTheNameTaken()

        assertThat(data.gymEquipmentRows(barbell.id).single().deletedAt).isNotNull()
        assertThat(data.gymPlateRows(plate.id).single().deletedAt).isNotNull()
    }

    @Test
    fun undoOfADeletionFromTheEditorIsRefusedWhenTheNameWasTaken() {
        data.insert(gymRow("central", "Central"))
        openGyms()
        await("Central")
        rule.onNodeWithText("Central").performClick()
        await(string(R.string.action_delete))
        rule.onNodeWithText(string(R.string.action_delete)).performClick()
        await(string(R.string.item_deleted, "Central"))
        awaitGone("Central")

        undoWithTheNameTaken()
    }

    private fun undoWithTheNameTaken() {
        data.awaitWrites()
        data.insert(gymRow("other", "CENTRAL"))
        await("CENTRAL")
        val other = data.gymRow("other")

        rule.onNodeWithText(string(R.string.action_undo)).performClick()

        await(string(R.string.item_error_duplicate))
        rule.onNodeWithText(string(R.string.item_error_duplicate)).assertIsDisplayed()
        data.awaitWrites()
        assertThat(data.gymRow("central")?.deletedAt).isNotNull()
        assertThat(data.gymRow("other")).isEqualTo(other)
        assertThat(names()).containsExactly("CENTRAL", "My gym")
    }

    @Test
    fun theDefaultGymOffersNoDeleteAndSaysWhy() {
        openGyms()

        actions("My gym").performClick()

        rule.onNodeWithText(string(R.string.action_delete)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.gym_delete_unavailable)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.gym_set_default)).assertDoesNotExist()
    }
}
