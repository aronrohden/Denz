package dk.rohden.denz.settings.ui

import android.content.Intent
import android.net.ConnectivityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.BuildConfig
import dk.rohden.denz.R
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.navigation.DenzApp
import dk.rohden.denz.navigation.ProfileGraph
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.rememberHomeViewModel
import dk.rohden.denz.testing.rememberProfileViewModel
import dk.rohden.denz.testing.showApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class SettingsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun resetFontScale() {
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test
    fun generalShowsCurrentUnitValuesBeforeAboutWithoutASaveAction() {
        showSettings()

        val general = rule.onNodeWithText("General").fetchSemanticsNode().boundsInRoot
        rule.onNodeWithText("kg").assertIsDisplayed()
        rule.onNodeWithText("km").assertIsDisplayed()
        rule.onNodeWithContentDescription("Theme, System").assertIsDisplayed().assertIsSelected()
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasText("About"))
        rule.onNodeWithText("About").assertIsDisplayed()
        val about = rule.onNodeWithText("About").fetchSemanticsNode().boundsInRoot

        assertThat(general.top < about.top).isTrue()
        rule.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun aboutSectionTitleHasItsOwnListItemAfterTheThemeRow() {
        showSettings()

        val settingsItemCount =
            rule
                .onNodeWithTag(SETTINGS_CONTENT_TAG)
                .fetchSemanticsNode()
                .config[SemanticsProperties.CollectionInfo]
                .rowCount

        assertThat(settingsItemCount).isEqualTo(32)
    }

    @Test
    @Config(qualifiers = "w411dp-h2400dp")
    fun aPlanningSectionBetweenGeneralAndAboutStartsAtOne() {
        showSettings()

        val general =
            rule
                .onNodeWithText("General")
                .fetchSemanticsNode()
                .positionInRoot.y
        val planning = rule.onNodeWithText("Planning").performScrollTo().assertIsDisplayed()
        val planningTop = planning.fetchSemanticsNode().positionInRoot.y
        val pbMinReps = rule.onNodeWithContentDescription("PB minimum reps (default)").performScrollTo()
        pbMinReps.assert(hasStateDescription("1"))
        rule.onNodeWithText("1 = any set counts").assertExists()
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasText("About"))
        val about =
            rule
                .onNodeWithText("About")
                .fetchSemanticsNode()
                .positionInRoot.y
        assertThat(general < planningTop).isTrue()
        assertThat(
            rule
                .onNodeWithText("Planning")
                .fetchSemanticsNode()
                .positionInRoot.y < about,
        ).isTrue()
    }

    @Test
    fun recoverySettingsShowTheirDefaultsAndSelectionsUpdateAtOnce() {
        showSettings()
        rule
            .onNodeWithTag(SETTINGS_CONTENT_TAG)
            .performScrollToNode(hasTestTag(SETTINGS_CROSS_PROGRAM_RECOVERY_ROW_TAG))

        rule.onNodeWithContentDescription("Recovery check, Warn").assertIsSelected()
        rule.onNodeWithText("Warn, but allow changes").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag(SETTINGS_CROSS_PROGRAM_RECOVERY_ROW_TAG).assertIsOff()
        rule.onNodeWithText("Check recovery between active programs using their calendar dates").assertExists()

        rule.onNodeWithContentDescription("Recovery check, Off").performClick()

        rule.onNodeWithContentDescription("Recovery check, Off").assertIsSelected()
        rule.onNodeWithText("Never warn or block").assertIsDisplayed()

        rule.onNodeWithContentDescription("Recovery check, Refuse").performClick()

        rule.onNodeWithContentDescription("Recovery check, Refuse").assertIsSelected()
        rule.onNodeWithText("Block new conflicts").assertIsDisplayed()
        rule.onNodeWithTag(SETTINGS_CROSS_PROGRAM_RECOVERY_ROW_TAG).performClick().assertIsOn()
    }

    @Test
    fun recoveryModeChoicesExplainEveryOptionAtTwoHundredPercentFontScale() {
        RuntimeEnvironment.setFontScale(2f)
        showSettings()
        rule
            .onNodeWithTag(SETTINGS_CONTENT_TAG)
            .performScrollToNode(hasTestTag(SETTINGS_RECOVERY_MODE_ROW_TAG))

        rule.onNodeWithContentDescription("Recovery check, Warn, Change").performClick()

        rule.onNodeWithText("Choose Recovery check").assertIsDisplayed()
        listOf(
            "Recovery check, Off: Never warn or block",
            "Recovery check, Warn: Warn, but allow changes",
            "Recovery check, Refuse: Block new conflicts",
        ).forEach { rule.onNodeWithContentDescription(it).assertIsDisplayed() }
    }

    @Test
    fun aTypedPbMinimumRepsOutsideOneToFiftyShowsTheRangeAndIsNotTaken() {
        // In a tall window Robolectric never gets idle with a text field in a dialog, a plain one included.
        RuntimeEnvironment.setQualifiers("w320dp-h470dp")
        showSettings()
        val pbMinReps = rule.onNodeWithContentDescription("PB minimum reps (default)")
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasTestTag(SETTINGS_PB_MIN_REPS_ROW_TAG))
        pbMinReps.performClick()

        listOf("0", "51").forEach {
            rule.onNode(hasSetTextAction()).performTextReplacement(it)
            rule.onNodeWithText("Enter a value from 1 to 50").assertIsDisplayed()
            rule.onNodeWithText("OK").assertIsNotEnabled()
        }
        rule.onNodeWithText("Cancel").performClick()
        pbMinReps.assert(hasStateDescription("1"))

        pbMinReps.performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("50")
        rule.onNodeWithText("OK").performClick()
        pbMinReps.assert(hasStateDescription("50"))
        rule.onNodeWithContentDescription("Increase PB minimum reps (default)").assertIsNotEnabled()
    }

    @Test
    fun profileSettingsGearOpensTheSectionedSettingsScreen() {
        lateinit var navController: androidx.navigation.NavHostController
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val viewModel =
            SettingsViewModel(
                TestSettingsPreferences(),
                TestThemeSettingsPreferences(),
                scope,
                observationScope = scope,
            )
        try {
            rule.setContent {
                navController = rememberNavController()
                ProvideRegionalSettings {
                    DenzApp(
                        navController = navController,
                        homeViewModelProvider = { rememberHomeViewModel() },
                        profileViewModelProvider = { rememberProfileViewModel() },
                        settingsViewModelProvider = { viewModel },
                    )
                }
            }
            rule.runOnIdle { navController.navigate(ProfileGraph) }

            rule.onNodeWithContentDescription("Settings").performClick()

            rule.onNodeWithText("General").assertIsDisplayed()
            rule.scrollToRow("About").assertIsDisplayed()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun weightAndDistanceChoicesAreSingleTapAndAccessibleWithTheirCurrentValues() {
        showSettings()

        rule.onNodeWithContentDescription("Weight unit, kg").assertIsSelected().assertHasClickAction()
        rule.onNodeWithContentDescription("Distance unit, km").assertIsSelected().assertHasClickAction()
        rule.onNodeWithText("lb").performClick()

        rule.onNodeWithContentDescription("Weight unit, lb").assertIsSelected()
        rule.onNodeWithContentDescription("Distance unit, km").assertIsSelected()
    }

    @Test
    fun themeChoiceShowsTheSelectedValueAndUpdatesImmediately() {
        showSettings()

        rule.onNodeWithContentDescription("Theme, System").assertIsSelected().assertHasClickAction()
        rule.onNodeWithContentDescription("Theme, Dark").performClick()

        rule.onNodeWithContentDescription("Theme, Dark").assertIsSelected()
        rule.onNodeWithContentDescription("Theme, System").assertIsNotSelected()
    }

    @Test
    fun eachChoiceTitleAppearsAboveItsSelectionComponent() {
        showSettings()

        listOf(
            "Weight unit" to "kg",
            "Distance unit" to "km",
            "Theme" to "System",
        ).forEach { (titleText, selectionText) ->
            val title = rule.onNodeWithText(titleText).fetchSemanticsNode().boundsInRoot
            val selection = rule.onNodeWithText(selectionText).fetchSemanticsNode().boundsInRoot
            assertThat(title.bottom <= selection.top).isTrue()
        }
    }

    @Test
    fun themeChoiceAtTwoHundredPercentFontScaleUsesAReadableChoiceSheet() {
        RuntimeEnvironment.setFontScale(2f)
        showSettings()

        rule.onNodeWithContentDescription("Theme, System, Change").assertIsDisplayed().performClick()
        rule.onNodeWithText("Choose Theme").assertIsDisplayed()
        rule.onNodeWithContentDescription("Theme, Dark").assertIsDisplayed().performClick()

        rule.onNodeWithContentDescription("Theme, Dark, Change").assertIsDisplayed()
    }

    @Test
    fun settingsContentIsCappedAndCenteredOnTablet() {
        RuntimeEnvironment.setQualifiers("w1280dp-h800dp")
        RuntimeEnvironment.setFontScale(1f)
        rule.showApp()
        rule.navigationItem(R.string.profile_title).performClick()
        rule.onNodeWithContentDescription("Settings").performClick()

        val content = rule.onNodeWithTag("settings_content").fetchSemanticsNode().boundsInRoot
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val railBounds =
            listOf(R.string.home_title, R.string.plan_title, R.string.profile_title)
                .map { rule.navigationItem(it).fetchSemanticsNode().boundsInRoot }
        val railRight = railBounds.maxOf { it.right }
        val settingRows =
            listOf(SETTINGS_WEIGHT_ROW_TAG, SETTINGS_DISTANCE_ROW_TAG, SETTINGS_THEME_ROW_TAG)
                .map { rule.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }

        assertThat(railBounds.map { it.left }.distinct().size).isEqualTo(1)
        assertThat(railBounds.map { it.top }.distinct().size).isEqualTo(3)
        rule.onNodeWithText("General").assertIsDisplayed()
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasText("About"))
        rule.onNodeWithText("About").assertIsDisplayed()
        rule.navigationItem(R.string.profile_title).assertIsSelected()
        assertThat(content.width <= 600.dp.value * rule.density.density).isTrue()
        assertThat(content.left >= railRight).isTrue()
        assertThat(content.right <= root.right).isTrue()
        assertThat(kotlin.math.abs((content.left + content.right - railRight - root.right) / 2f) < 1f).isTrue()
        assertThat(settingRows.map { it.top }.distinct().size).isEqualTo(3)
        assertThat(settingRows.all { it.left >= content.left && it.right <= content.right }).isTrue()
    }

    @Test
    fun settingsAtTwoHundredPercentFontScaleKeepUnitChoicesReachable() {
        RuntimeEnvironment.setFontScale(2f)
        showSettings()

        rule.onNodeWithText("Weight unit").performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("Weight unit, kg, Change").assertIsDisplayed().performClick()
        rule.onNodeWithText("Choose Weight unit").assertIsDisplayed()
        rule.onAllNodesWithContentDescription("Weight unit, kg").assertCountEquals(1)
        rule.onNodeWithContentDescription("Weight unit, kg").assertIsSelected()
        rule.onNodeWithContentDescription("Weight unit, lb").assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("Weight unit, lb, Change").assertIsDisplayed()

        rule.onNodeWithText("Distance unit").performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("Distance unit, km, Change").assertIsDisplayed().performClick()
        rule.onNodeWithText("Choose Distance unit").assertIsDisplayed()
        rule.onAllNodesWithContentDescription("Distance unit, km").assertCountEquals(1)
        rule.onNodeWithContentDescription("Distance unit, km").assertIsSelected()
        rule.onNodeWithContentDescription("Distance unit, mi").assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("Distance unit, mi, Change").assertIsDisplayed()
    }

    @Test
    fun choicesAtThreeHundredTwentyDpStackTitlesAboveSegmentedChoices() {
        RuntimeEnvironment.setQualifiers("w320dp-h891dp")
        RuntimeEnvironment.setFontScale(1f)
        showSettings()

        val rootWidth =
            rule
                .onRoot()
                .fetchSemanticsNode()
                .boundsInRoot.width
        assertThat(rootWidth < 360.dp.value * rule.density.density).isTrue()

        val title = rule.onNodeWithText("Weight unit").fetchSemanticsNode().boundsInRoot
        val selection =
            rule
                .onNodeWithContentDescription("Weight unit, kg")
                .assertIsDisplayed()
                .assertIsSelected()
                .fetchSemanticsNode()
                .boundsInRoot
        assertThat(title.bottom <= selection.top).isTrue()

        rule.onNodeWithContentDescription("Weight unit, lb").assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("Weight unit, lb").assertIsSelected()
        rule.onAllNodesWithText("Choose Weight unit").assertCountEquals(0)
        rule.onNodeWithContentDescription("Distance unit, km").assertIsSelected()
    }

    @Test
    fun veryNarrowWidthUsesRadioSheetAndSelectsAUnit() {
        RuntimeEnvironment.setQualifiers("w280dp-h891dp")
        RuntimeEnvironment.setFontScale(1f)
        showSettings()

        val title = rule.onNodeWithText("Weight unit").fetchSemanticsNode().boundsInRoot
        val choice = rule.onNodeWithContentDescription("Weight unit, kg, Change").assertIsDisplayed()
        assertThat(title.bottom <= choice.fetchSemanticsNode().boundsInRoot.top).isTrue()

        choice.performClick()
        rule.onNodeWithText("Choose Weight unit").assertIsDisplayed()
        rule.onNodeWithContentDescription("Weight unit, kg").assertIsSelected()
        rule.onNodeWithContentDescription("Weight unit, lb").assertIsDisplayed().performClick()

        rule.onNodeWithContentDescription("Weight unit, lb, Change").assertIsDisplayed()
        rule.onNodeWithText("Distance unit").performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("Distance unit, km, Change").assertIsDisplayed()
    }

    @Test
    fun aboutShowsTheInstalledVersionNameAndBuildNumber() {
        showSettings()

        rule
            .scrollToRow("Version")
            .assertIsDisplayed()
            .assertTextEquals("Version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    }

    @Test
    fun aboutShowsThePrivacyPolicyEntryAsAnEnabledLink() {
        showSettings()

        rule
            .scrollToRow("Privacy policy")
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertHasClickAction()
            .assertTextEquals("Privacy policy")
        rule.onNodeWithText("Available in a later version").assertDoesNotExist()
    }

    @Test
    fun talkBackAnnouncesThePrivacyPolicyEntryAsALinkThatOpensInTheBrowser() {
        showSettings()

        val privacy = rule.scrollToRow("Privacy policy").fetchSemanticsNode()

        assertThat(privacy.config[SemanticsProperties.ContentDescription]).containsExactly("Link, opens in browser")
        assertThat(privacy.config[SemanticsActions.OnClick].label).isEqualTo("open in browser")
        assertThat(privacy.config.contains(SemanticsProperties.Role)).isFalse()
    }

    @Test
    fun tappingThePrivacyPolicyEntryOpensThePageInTheBrowser() {
        showSettings()

        rule.scrollToRow("Privacy policy").performClick()

        val intent = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertThat(intent.action).isEqualTo(Intent.ACTION_VIEW)
        assertThat(intent.dataString).isEqualTo("${BuildConfig.API_BASE_URL}privacy")
        rule.onNodeWithText("No browser available").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h2400dp")
    fun tappingThePrivacyPolicyEntryOfflineStillOpensTheBrowserAndKeepsTheAppResponsive() {
        val application = RuntimeEnvironment.getApplication()
        shadowOf(application.getSystemService(ConnectivityManager::class.java)).setDefaultNetworkActive(false)
        shadowOf(application.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        showSettings()

        rule.scrollToRow("Privacy policy").performClick()

        assertThat(shadowOf(application).nextStartedActivity.dataString).isEqualTo(BuildConfig.PRIVACY_POLICY_URL)
        rule
            .onNodeWithContentDescription("Theme, Dark")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
    }

    @Test
    fun tappingThePrivacyPolicyEntryWithoutABrowserSaysNoBrowserIsAvailable() {
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true)
        showSettings()

        rule.scrollToRow("Privacy policy").performClick()

        rule.onNodeWithText("No browser available").assertIsDisplayed()
        rule.scrollToRow("Privacy policy").assertIsDisplayed()
    }

    @Test
    fun theOpenSourceLicencesEntryIsAButtonThatOpensTheLicences() {
        var openedLicences = 0
        rule.setContent {
            DenzTheme {
                SettingsScreen(
                    uiState = SettingsUiState(),
                    onNavigateUp = {},
                    onWeightUnitSelect = {},
                    onDistanceUnitSelect = {},
                    onThemeSelect = {},
                    onOpenLicences = { openedLicences += 1 },
                    onPbMinRepsSelect = {},
                    onRecoveryModeSelect = {},
                    onCrossProgramRecoveryChange = {},
                )
            }
        }

        rule
            .scrollToRow("Open-source licences")
            .assertIsEnabled()
            .assertHasClickAction()
            .performClick()

        assertThat(openedLicences).isEqualTo(1)
    }

    // A row further down the list is not there until the list is scrolled to it.
    private fun ComposeContentTestRule.scrollToRow(text: String): SemanticsNodeInteraction {
        onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasText(text))
        return onNodeWithText(text)
    }

    private fun showSettings() {
        rule.setContent {
            var state by remember { mutableStateOf(SettingsUiState(WeightUnit.KG, DistanceUnit.KM)) }
            DenzTheme {
                SettingsScreen(
                    uiState = state,
                    onNavigateUp = {},
                    onWeightUnitSelect = { state = state.copy(weightUnit = it) },
                    onDistanceUnitSelect = { state = state.copy(distanceUnit = it) },
                    onThemeSelect = { state = state.copy(theme = it) },
                    onOpenLicences = {},
                    onPbMinRepsSelect = { state = state.copy(pbMinRepsDefault = it) },
                    onRecoveryModeSelect = { state = state.copy(recoveryMode = it) },
                    onCrossProgramRecoveryChange = { state = state.copy(crossProgramRecovery = it) },
                )
            }
        }
    }

    private class TestSettingsPreferences : SettingsPreferences {
        private val values =
            MutableStateFlow<UserPreferences?>(
                UserPreferences(WeightUnit.KG, DistanceUnit.KM),
            )

        override fun observe() = values

        override suspend fun setWeightUnit(weightUnit: WeightUnit) {
            values.value = values.value!!.copy(weightUnit = weightUnit)
        }

        override suspend fun setDistanceUnit(distanceUnit: DistanceUnit) {
            values.value = values.value!!.copy(distanceUnit = distanceUnit)
        }

        override suspend fun setPbMinRepsDefault(reps: Int) {
            values.value = values.value!!.copy(pbMinRepsDefault = reps)
        }

        override suspend fun setRecoveryMode(mode: RecoveryMode) {
            values.value = values.value!!.copy(recoveryMode = mode)
        }

        override suspend fun setCrossProgramRecovery(enabled: Boolean) {
            values.value = values.value!!.copy(crossProgramRecovery = enabled)
        }
    }

    private class TestThemeSettingsPreferences : SettingsThemePreferences {
        private val theme = MutableStateFlow(ThemePreference.SYSTEM)

        override fun observeTheme() = theme

        override suspend fun setTheme(theme: ThemePreference) {
            this.theme.value = theme
        }

        override suspend fun applyTheme(theme: ThemePreference) = Unit
    }
}
