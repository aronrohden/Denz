package dk.rohden.denz.home.ui

import android.content.Context
import android.net.ConnectivityManager
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isLessThan
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.HomeStorage
import dk.rohden.denz.testing.StoredWelcomeState
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HomeWelcomeTest {
    @get:Rule
    val rule = createComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val storage by lazy { HomeStorage(folder.newFolder("data")) }
    private var viewModel by mutableStateOf<HomeViewModel?>(null)

    @After
    fun closeStorage() {
        storage.close()
    }

    @Test
    fun aNewUserSeesTheCardWithSetAndLaterAboveThePlaceholderWhileTheRestOfHomeStaysUsable() {
        showHome()

        rule.onNodeWithText(CARD_TITLE).assertIsDisplayed()
        rule.onNodeWithText("Set").assertIsDisplayed().assertHasClickAction()
        rule.onNodeWithText("Later").assertIsDisplayed().assertHasClickAction()
        val cardTop =
            rule
                .onNodeWithText(CARD_TITLE)
                .fetchSemanticsNode()
                .boundsInRoot.top
        val placeholderTop =
            rule
                .onNodeWithText(PLACEHOLDER)
                .fetchSemanticsNode()
                .boundsInRoot.top
        assertThat(cardTop).isLessThan(placeholderTop)
        rule.onNodeWithText("Sample row 1").assertIsDisplayed()
        rule.onNodeWithContentDescription("Remove sample row 1").performClick()
        rule.onNodeWithText("Sample row 1").assertDoesNotExist()
        rule.onNodeWithText("Undo").assertIsDisplayed()
    }

    @Test
    fun theCardHasATalkBackHeadingAndLabelledSetAndLaterActions() {
        showHome()

        rule.onNode(isHeading() and hasText(CARD_TITLE)).assertIsDisplayed()
        rule.onNode(hasContentDescription("Set name and units") and hasClickAction()).assertIsDisplayed()
        rule.onNode(hasContentDescription("Later, hide the welcome card") and hasClickAction()).assertIsDisplayed()
    }

    @Test
    fun laterRemovesTheCardAndStoresTheHandledStateWithoutChangingNameOrUnitsAlsoAfterARestart() {
        showHome()
        rule.onNodeWithText("Later").performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { storage.stored() == UNCHANGED_AND_HANDLED }
        rule.onNodeWithText(CARD_TITLE).assertDoesNotExist()
        rule.onNodeWithText("Sample row 1").assertIsDisplayed()

        assertRestartKeepsCardHidden(UNCHANGED_AND_HANDLED)
    }

    @Test
    fun setOpensTheSheetShowingTheCurrentNameAndUnits() {
        showHome()

        rule.onNodeWithText("Set").performClick()

        rule.onNodeWithText(SHEET_TITLE).assertIsDisplayed()
        assertThat(fieldText()).isEqualTo("")
        rule.onNodeWithContentDescription("Weight unit, kg").assertIsSelected()
        rule.onNodeWithContentDescription("Distance unit, km").assertIsSelected()
        rule.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun choosingUnitsInTheSheetShowsThemSelected() {
        showHome()
        rule.onNodeWithText("Set").performClick()
        rule.onNodeWithContentDescription("Weight unit, lb").performClick()
        rule.onNodeWithContentDescription("Distance unit, mi").performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { storage.stored().weightUnit == WeightUnit.LB }

        rule.onNodeWithContentDescription("Weight unit, lb").assertIsSelected()
        rule.onNodeWithContentDescription("Distance unit, mi").assertIsSelected()
    }

    @Test
    fun changesInTheSheetAreStoredAsTheyAreMadeBeforeTheSheetIsClosed() {
        showHome()
        rule.onNodeWithText("Set").performClick()

        editNameAndUnits()

        rule.waitUntil(TIMEOUT_MILLIS) { storage.stored() == EDITED_NOT_YET_HANDLED }
        rule.onNodeWithText(SHEET_TITLE).assertIsDisplayed()
        rule.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun doneClosesTheEditedSheetKeepsTheEditsAndHidesTheCardAlsoAfterARestart() {
        showHome()
        rule.onNodeWithText("Set").performClick()
        editNameAndUnits()

        rule.field().performImeAction()
        rule.waitForIdle()

        assertSheetAndCardGone()
        rule.waitUntil(TIMEOUT_MILLIS) { storage.stored() == EDITED_AND_HANDLED }
        assertRestartKeepsCardHidden(EDITED_AND_HANDLED)
    }

    @Test
    fun backClosesTheEditedSheetKeepsTheEditsAndHidesTheCardAlsoAfterARestart() {
        showHome()
        rule.onNodeWithText("Set").performClick()
        editNameAndUnits()

        Espresso.pressBack()
        rule.waitForIdle()

        assertSheetAndCardGone()
        rule.waitUntil(TIMEOUT_MILLIS) { storage.stored() == EDITED_AND_HANDLED }
        assertRestartKeepsCardHidden(EDITED_AND_HANDLED)
    }

    @Test
    fun anOutsideTapClosesTheEditedSheetKeepsTheEditsAndHidesTheCardAlsoAfterARestart() {
        showHome()
        rule.onNodeWithText("Set").performClick()
        editNameAndUnits()

        tapOutside()

        assertSheetAndCardGone()
        rule.waitUntil(TIMEOUT_MILLIS) { storage.stored() == EDITED_AND_HANDLED }
        assertRestartKeepsCardHidden(EDITED_AND_HANDLED)
    }

    @Test
    fun backClosesTheUnchangedSheetLeavingValuesAloneAndHidesTheCardAlsoAfterARestart() {
        showHome()
        rule.onNodeWithText("Set").performClick()
        rule.onNodeWithText(SHEET_TITLE).assertIsDisplayed()

        Espresso.pressBack()
        rule.waitForIdle()

        assertSheetAndCardGone()
        rule.waitUntil(TIMEOUT_MILLIS) { storage.stored() == UNCHANGED_AND_HANDLED }
        assertRestartKeepsCardHidden(UNCHANGED_AND_HANDLED)
    }

    @Test
    fun doneClosesTheUnchangedSheetLeavingValuesAloneAndHidesTheCardAlsoAfterARestart() {
        showHome()
        rule.onNodeWithText("Set").performClick()

        rule.field().performImeAction()
        rule.waitForIdle()

        assertSheetAndCardGone()
        rule.waitUntil(TIMEOUT_MILLIS) { storage.stored() == UNCHANGED_AND_HANDLED }
        assertRestartKeepsCardHidden(UNCHANGED_AND_HANDLED)
    }

    @Test
    fun anOutsideTapClosesTheUnchangedSheetLeavingValuesAloneAndHidesTheCardAlsoAfterARestart() {
        showHome()
        rule.onNodeWithText("Set").performClick()

        tapOutside()

        assertSheetAndCardGone()
        rule.waitUntil(TIMEOUT_MILLIS) { storage.stored() == UNCHANGED_AND_HANDLED }
        assertRestartKeepsCardHidden(UNCHANGED_AND_HANDLED)
    }

    @Test
    fun aNameSetFromProfileBeforeHomeIsShownKeepsTheCardAwayWithoutHandlingIt() {
        storage.setNameElsewhere("Aron")

        showHome()
        rule.waitUntil(TIMEOUT_MILLIS) {
            viewModel!!
                .uiState.value.welcome.displayName == "Aron"
        }

        rule.onNodeWithText(CARD_TITLE).assertDoesNotExist()
        rule.onNodeWithText("Sample row 1").assertIsDisplayed()
        assertThat(storage.stored().welcomeCardHandled).isFalse()
    }

    @Test
    fun theOpenSheetSurvivesARotationAndStillHandlesTheCardWhenClosed() {
        val restoration = StateRestorationTester(rule)
        viewModel = storage.viewModel(UnitDefaults(WeightUnit.LB, DistanceUnit.MI))
        restoration.setContent { DenzTheme { HomeRoute(viewModel!!) } }
        rule.waitUntil(TIMEOUT_MILLIS) {
            viewModel!!
                .uiState.value.welcome.cardVisible
        }
        rule.waitForIdle()
        rule.onNodeWithText("Set").performClick()

        restoration.emulateSavedInstanceStateRestore()

        rule.onNodeWithText(SHEET_TITLE).assertIsDisplayed()
        Espresso.pressBack()
        rule.waitUntil(TIMEOUT_MILLIS) { storage.stored() == UNCHANGED_AND_HANDLED }
    }

    @Test
    fun setAndLaterWorkInAirplaneModeExactlyAsWithNetwork() {
        goOffline()
        showHome()
        rule.onNodeWithText("Set").performClick()
        editNameAndUnits()
        rule.field().performImeAction()
        rule.waitForIdle()

        rule.waitUntil(TIMEOUT_MILLIS) { storage.stored() == EDITED_AND_HANDLED }
        assertSheetAndCardGone()
    }

    @Test
    fun laterWorksInAirplaneModeExactlyAsWithNetwork() {
        goOffline()
        showHome()

        rule.onNodeWithText("Later").performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { storage.stored() == UNCHANGED_AND_HANDLED }
        rule.onNodeWithText(CARD_TITLE).assertDoesNotExist()
    }

    private fun showHome() {
        viewModel = storage.viewModel(UnitDefaults(WeightUnit.LB, DistanceUnit.MI))
        rule.setContent { DenzTheme { viewModel?.let { key(it) { HomeRoute(it) } } } }
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.isShown(PLACEHOLDER)
        }
        rule.waitUntil(TIMEOUT_MILLIS) {
            viewModel!!
                .uiState.value.welcome.weightUnit == storage.stored().weightUnit
        }
        rule.waitForIdle()
    }

    private fun editNameAndUnits() {
        rule.onNodeWithContentDescription("Weight unit, lb").performClick()
        rule.onNodeWithContentDescription("Distance unit, mi").performClick()
        rule.field().performTextReplacement("Aron")
    }

    private fun tapOutside() {
        rule.onNode(hasClickAction() and hasContentDescription("Close sheet")).performClick()
        rule.waitForIdle()
    }

    private fun assertSheetAndCardGone() {
        rule.onNodeWithText(SHEET_TITLE).assertDoesNotExist()
        rule.onNodeWithText(CARD_TITLE).assertDoesNotExist()
    }

    private fun assertRestartKeepsCardHidden(expected: StoredWelcomeState) {
        storage.restart()
        val sentinel =
            if (expected.weightUnit == WeightUnit.KG) {
                UnitDefaults(WeightUnit.LB, DistanceUnit.MI)
            } else {
                UnitDefaults(WeightUnit.KG, DistanceUnit.KM)
            }
        val restarted = storage.viewModel(sentinel)
        viewModel = restarted

        rule.waitUntil(TIMEOUT_MILLIS) {
            restarted.uiState.value.welcome.weightUnit == expected.weightUnit &&
                restarted.uiState.value.welcome.distanceUnit == expected.distanceUnit
        }
        rule.waitForIdle()

        assertThat(storage.stored()).isEqualTo(expected)
        assertThat(restarted.uiState.value.welcome.displayName).isEqualTo(expected.displayName)
        assertThat(restarted.uiState.value.welcome.cardVisible).isFalse()
        rule.onNodeWithText(CARD_TITLE).assertDoesNotExist()
        rule.onNodeWithText("Sample row 1").assertIsDisplayed()
    }

    private fun goOffline() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 1)
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
    }

    private fun fieldText(): String =
        rule
            .field()
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.EditableText)!!
            .text

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.field() = onNode(hasSetTextAction())

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTextCount(text: String): Int =
        onAllNodes(hasText(text)).fetchSemanticsNodes().size

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.isShown(text: String): Boolean =
        onAllNodesWithTextCount(text) > 0

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L
        const val CARD_TITLE = "Set your name and units"
        const val SHEET_TITLE = "Your name and units"
        const val PLACEHOLDER = "Placeholder: Home arrives with the home-current change"
        val UNCHANGED_AND_HANDLED = StoredWelcomeState(null, WeightUnit.KG, DistanceUnit.KM, true)
        val EDITED_NOT_YET_HANDLED = StoredWelcomeState("Aron", WeightUnit.LB, DistanceUnit.MI, false)
        val EDITED_AND_HANDLED = StoredWelcomeState("Aron", WeightUnit.LB, DistanceUnit.MI, true)
    }
}
