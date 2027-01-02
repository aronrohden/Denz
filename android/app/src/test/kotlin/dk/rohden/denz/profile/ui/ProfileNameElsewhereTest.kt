package dk.rohden.denz.profile.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.espresso.Espresso
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.home.ui.HomeViewModel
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
                ProvideRegionalSettings {
                    DenzApp(
                        homeViewModelProvider = { homeViewModel },
                        profileViewModelProvider = { profileViewModel },
                    )
                }
            }
        }
        rule.navigationItem(R.string.profile_title).performClick()
        rule.waitUntil(WAIT_MILLIS) { rule.shows("Add your name") }
        rule.onNodeWithText("Add your name").assertIsDisplayed()
        rule.navigationItem(R.string.home_title).performClick()
        rule.waitUntil(WAIT_MILLIS) { homeViewModel.uiState.value.welcome.cardVisible }
        rule.waitUntil(WAIT_MILLIS) { rule.shows("Set") }

        storage.withRoomWritesHeld {
            rule.onNodeWithText("Set").performClick()
            rule.onNode(hasSetTextAction()).performTextReplacement("Aron")
            Espresso.pressBack()
            rule.waitForIdle()
            rule.navigationItem(R.string.profile_title).performClick()

            rule.waitUntil(WAIT_MILLIS) { rule.shows("Aron") }
            rule.onNodeWithText("Aron").assertIsDisplayed()
            rule.onNodeWithText("Add your name").assertDoesNotExist()
            rule.onNodeWithText("Reload").assertDoesNotExist()
            rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()
            val editor = rule.onNode(hasSetTextAction()).fetchSemanticsNode()
            assertThat(editor.config[SemanticsProperties.EditableText].text).isEqualTo("Aron")
        }
        storage.drainEdits()
        assertThat(storage.storedRoomEdits().first.displayName).isEqualTo("Aron")
    }

    @Test
    fun newerProfileAndSettingsEditsWinOverQueuedOlderHomeEditsWithoutDroppingWrites() {
        val homeStore = ViewModelStore()
        val homeFactory =
            viewModelFactory {
                initializer { storage.viewModel(UnitDefaults(WeightUnit.KG, DistanceUnit.KM), observationScope = null) }
            }
        val home = ViewModelProvider.create(homeStore, homeFactory)[HomeViewModel::class]
        val profile = storage.profileViewModel()
        val settings = storage.settingsViewModel()

        storage.withRoomWritesHeld {
            home.saveDisplayName("First")
            home.saveDisplayName("Older")
            home.selectWeightUnit(WeightUnit.LB)
            home.selectDistanceUnit(DistanceUnit.MI)
            assertThat(home.uiState.value.welcome.weightUnit).isEqualTo(WeightUnit.LB)
            assertThat(home.uiState.value.welcome.distanceUnit).isEqualTo(DistanceUnit.MI)
            homeStore.clear()

            profile.saveDisplayName("Newest")
            settings.selectWeightUnit(WeightUnit.KG)
            settings.selectDistanceUnit(DistanceUnit.KM)

            assertThat(profile.uiState.value.displayName).isEqualTo("Newest")
            assertThat(settings.uiState.value.weightUnit).isEqualTo(WeightUnit.KG)
            assertThat(settings.uiState.value.distanceUnit).isEqualTo(DistanceUnit.KM)
        }
        storage.drainEdits()

        val (storedProfile, storedUnits) = storage.storedRoomEdits()
        assertThat(storedProfile.displayName).isEqualTo("Newest")
        assertThat(storedUnits.weightUnit).isEqualTo(WeightUnit.KG.code)
        assertThat(storedUnits.distanceUnit).isEqualTo(DistanceUnit.KM.code)
        assertThat(storedProfile.localRevision).isEqualTo(4L)
        assertThat(storedUnits.localRevision).isEqualTo(5L)
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.shows(text: String): Boolean =
        onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private companion object {
        const val WAIT_MILLIS = 10_000L
    }
}
