package dk.rohden.denz.settings.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import assertk.assertThat
import assertk.assertions.isTrue
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.navigation.DenzApp
import dk.rohden.denz.navigation.ProfileGraph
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
        rule.onNodeWithText("About").performScrollTo().assertIsDisplayed()
        val about = rule.onNodeWithText("About").fetchSemanticsNode().boundsInRoot

        assertThat(general.top < about.top).isTrue()
        rule.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun profileSettingsGearOpensTheSectionedSettingsScreen() {
        lateinit var navController: androidx.navigation.NavHostController
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val viewModel = SettingsViewModel(TestSettingsPreferences(), scope, observationScope = scope)
        try {
            rule.setContent {
                navController = rememberNavController()
                DenzApp(navController = navController, settingsViewModelProvider = { viewModel })
            }
            rule.runOnIdle { navController.navigate(ProfileGraph) }

            rule.onNodeWithContentDescription("Settings").performClick()

            rule.onNodeWithText("General").assertIsDisplayed()
            rule.onNodeWithText("About").assertIsDisplayed()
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
    fun settingsContentIsCappedAndCenteredOnTablet() {
        RuntimeEnvironment.setQualifiers("w1280dp-h800dp")
        RuntimeEnvironment.setFontScale(1f)
        showSettings()

        val content = rule.onNodeWithTag("settings_content").fetchSemanticsNode().boundsInRoot
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot

        assertThat(content.width <= 600.dp.value * rule.density.density).isTrue()
        assertThat(content.left > 0f).isTrue()
        assertThat(kotlin.math.abs((root.width - content.width) / 2f - content.left) < 1f).isTrue()
    }

    @Test
    fun settingsAtTwoHundredPercentFontScaleKeepUnitChoicesReachable() {
        RuntimeEnvironment.setFontScale(2f)
        showSettings()

        rule.onNodeWithText("Weight unit").performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("Weight unit, kg").assertIsDisplayed().performClick()
        rule.onNodeWithText("Choose Weight unit").assertIsDisplayed()
        rule.onAllNodesWithContentDescription("Weight unit, kg").assertCountEquals(2)
        rule.onNodeWithContentDescription("Weight unit, lb").assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("Weight unit, lb").assertIsDisplayed()

        rule.onNodeWithText("Distance unit").performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("Distance unit, km").assertIsDisplayed().performClick()
        rule.onNodeWithText("Choose Distance unit").assertIsDisplayed()
        rule.onAllNodesWithContentDescription("Distance unit, km").assertCountEquals(2)
        rule.onNodeWithContentDescription("Distance unit, mi").assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("Distance unit, mi").assertIsDisplayed()
    }

    @Test
    fun narrowWidthUsesRadioSheetAndSelectsAUnit() {
        RuntimeEnvironment.setQualifiers("w320dp-h891dp")
        RuntimeEnvironment.setFontScale(1f)
        showSettings()

        val rootWidth =
            rule
                .onRoot()
                .fetchSemanticsNode()
                .boundsInRoot.width
        assertThat(rootWidth < 360.dp.value * rule.density.density).isTrue()

        rule.onNodeWithContentDescription("Weight unit, kg").assertIsDisplayed().performClick()
        rule.onNodeWithText("Choose Weight unit").assertIsDisplayed()
        rule.onNodeWithContentDescription("Weight unit, lb").assertIsDisplayed().performClick()

        rule.onNodeWithContentDescription("Weight unit, lb").assertIsDisplayed()
        rule.onNodeWithContentDescription("Distance unit, km").assertIsDisplayed()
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
    }
}
