package dk.rohden.denz.gyms.ui

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.planTab
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.navigation.turnOnTalkBack
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.bundleFile
import dk.rohden.denz.testing.gymEquipmentRow
import dk.rohden.denz.testing.gymRow
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val TIMEOUT_MILLIS = 10_000L
private const val HOME_TYPES = 8

/** The Gyms tab of Plan, over real storage. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class GymsScreensTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private val spinner = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    private fun homeSummary() =
        ApplicationProvider
            .getApplicationContext<Context>()
            .resources
            .getQuantityString(R.plurals.gym_equipment_types, HOME_TYPES, HOME_TYPES)

    // "Home gym" is the user's chosen default with eight types; "Central" has everything.
    private fun addHomeAndCentral() {
        data.seed()
        data.database.openHelper.writableDatabase
            .execSQL("UPDATE gym SET name = 'Central'")
        data.insert(gymRow("home", "Home gym", everythingAvailable = false))
        bundleFile.equipment
            .map { checkNotNull(it.defaultKey).removePrefix("equipment.") }
            .filterNot { it == "bodyweight" }
            .take(HOME_TYPES)
            .forEach { data.insert(gymEquipmentRow("home", equipmentId(it))) }
        data.useWeightUnit(WeightUnit.KG)
        runBlocking(Dispatchers.IO) {
            val dao = data.database.userPreferencesDao()
            dao.update(checkNotNull(dao.findLive()).copy(defaultGymId = "home"))
        }
    }

    private fun openGyms() {
        rule.showApp(masterData = data)
        rule.navigationItem(R.string.plan_title).performClick()
        rule.showPlanTab(R.string.plan_tab_gyms).performClick()
    }

    private fun await(text: String) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun top(text: String) =
        rule
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .boundsInRoot.top

    @Test
    fun theListShowsTheDefaultFirstWithItsPillAndASummaryPerGym() {
        addHomeAndCentral()
        openGyms()
        await("Central")

        rule.onNodeWithText("Home gym").assertIsDisplayed()
        rule.onNodeWithText(homeSummary()).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.gym_everything_available)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.gym_new)).assertIsDisplayed()
        rule.onNodeWithContentDescription(string(R.string.gym_default)).assertIsDisplayed()
        assertThat(top("Home gym")).isLessThan(top(string(R.string.gym_default)))
        assertThat(top(string(R.string.gym_default))).isLessThan(top("Central"))
    }

    @Test
    fun tappingTheDefaultPillSaysWhenTheGymIsUsed() {
        addHomeAndCentral()
        openGyms()
        await("Central")

        rule.onNodeWithContentDescription(string(R.string.gym_default)).performClick()

        rule.onNodeWithText(string(R.string.gym_default_reason)).assertIsDisplayed()
    }

    @Test
    fun longPressingTheDefaultPillShowsOnlyItsName() {
        addHomeAndCentral()
        openGyms()
        await("Central")
        val name = string(R.string.gym_default)
        rule.onAllNodesWithText(name, useUnmergedTree = true).assertCountEquals(1)

        rule.onNodeWithContentDescription(name).performTouchInput { longClick() }

        rule.onAllNodesWithText(name, useUnmergedTree = true).assertCountEquals(2)
        rule.onNodeWithText(string(R.string.gym_default_reason)).assertDoesNotExist()
    }

    @Test
    fun theTabIsStillSelectedAndScrolledAfterAnotherTab() {
        // Keeps the bars in place, so that a row's position says only how far the list is scrolled.
        turnOnTalkBack()
        data.seed()
        (10..50).forEach { data.insert(gymRow("g$it", "Gym $it")) }
        openGyms()
        await("Gym 10")
        rule.onNodeWithTag(GYMS_LIST_TAG).performScrollToNode(hasText("Gym 40"))
        val before = top("Gym 40")

        rule.planTab(R.string.plan_tab_exercises).performClick()
        rule.planTab(R.string.plan_tab_gyms).performClick()

        await("Gym 40")
        assertThat(top("Gym 40")).isEqualTo(before)
    }

    @Test
    fun withTwentyGymsTheListIsShownWithoutALoadingSpinner() {
        data.seed()
        (10..28).forEach { data.insert(gymRow("g$it", "Gym $it")) }
        openGyms()
        await("Gym 10")

        rule.onAllNodes(spinner).assertCountEquals(0)
        rule.onNodeWithTag(GYMS_LIST_TAG).performScrollToNode(hasText("Gym 28"))
        rule.onNodeWithText("Gym 28").assertIsDisplayed()
    }

    @Test
    fun whileTheGymsAreBeingReadThereIsNoLoadingSpinner() {
        rule.setContent { GymsTab(GymsUiState(), PaddingValues(), onOpen = {}) }

        rule.onAllNodes(spinner).assertCountEquals(0)
    }

    @Test
    fun withNoGymsTheTabInvitesToCreateOne() {
        openGyms()

        await(string(R.string.gym_none))
        rule.onNodeWithText(string(R.string.gym_none)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.gym_new)).assertIsDisplayed()
    }

    @Test
    fun atTwiceTheFontSizeEveryRowCanBeReached() {
        RuntimeEnvironment.setFontScale(2f)
        addHomeAndCentral()
        openGyms()
        await("Home gym")

        listOf("Home gym", homeSummary(), "Central", string(R.string.gym_everything_available)).forEach {
            rule.onNodeWithTag(GYMS_LIST_TAG).performScrollToNode(hasText(it))
            rule.onNodeWithText(it).assertIsDisplayed()
        }
        rule.onNodeWithText(string(R.string.gym_new)).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun onATabletTheRowsKeepTheContentWidth() {
        addHomeAndCentral()
        openGyms()
        await("Home gym")

        val row = rule.onNodeWithText("Central").fetchSemanticsNode().boundsInRoot

        assertThat(with(rule.density) { row.width.toDp() }).isLessThanOrEqualTo(840.dp)
    }

    @Test
    fun aScreenReaderReadsARowAsOneButtonAndReachesTheDefaultExplanation() {
        turnOnTalkBack()
        addHomeAndCentral()
        openGyms()
        await("Central")
        val button = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

        rule
            .onNode(button and hasText("Central") and hasText(string(R.string.gym_everything_available)))
            .assertIsDisplayed()
        rule.onNode(button and hasText("Home gym") and hasText(homeSummary())).assertIsDisplayed()
        rule
            .onNode(button and hasContentDescription(string(R.string.gym_default)))
            .performSemanticsAction(SemanticsActions.OnClick)

        rule.onNodeWithText(string(R.string.gym_default_reason)).assertIsDisplayed()
    }
}
