package dk.rohden.denz.profile.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.navigation.DenzApp
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.HomeStorage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ProfileNameElsewhereTest {
    @get:Rule
    val rule = createComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val storage by lazy { HomeStorage(folder.newFolder("data")) }

    @After
    fun closeStorage() {
        storage.close()
    }

    @Test
    fun aNameSetInTheWelcomeSheetOnHomeShowsWhenProfileIsSelectedAgainWithoutReloading() {
        val homeViewModel = storage.viewModel(UnitDefaults(WeightUnit.LB, DistanceUnit.MI))
        val profileViewModel = storage.profileViewModel()
        rule.setContent {
            DenzTheme {
                DenzApp(
                    homeViewModelProvider = { homeViewModel },
                    profileViewModelProvider = { profileViewModel },
                )
            }
        }
        rule.navigationItem(R.string.profile_title).performClick()
        rule.waitUntil(WAIT_MILLIS) { rule.shows("Add your name") }
        rule.onNodeWithText("Add your name").assertIsDisplayed()
        rule.navigationItem(R.string.home_title).performClick()
        rule.waitUntil(WAIT_MILLIS) { homeViewModel.uiState.value.welcome.cardVisible }
        rule.waitUntil(WAIT_MILLIS) { rule.shows("Set") }

        rule.onNodeWithText("Set").performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("Aron")
        Espresso.pressBack()
        rule.waitForIdle()
        rule.waitUntil(WAIT_MILLIS) { storage.stored().displayName == "Aron" }
        rule.navigationItem(R.string.profile_title).performClick()

        rule.waitUntil(WAIT_MILLIS) { rule.shows("Aron") }
        rule.onNodeWithText("Aron").assertIsDisplayed()
        rule.onNodeWithText("Add your name").assertDoesNotExist()
        rule.onNodeWithText("Reload").assertDoesNotExist()
        assertThat(storage.stored().displayName).isEqualTo("Aron")
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.shows(text: String): Boolean =
        onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private companion object {
        const val WAIT_MILLIS = 10_000L
    }
}
