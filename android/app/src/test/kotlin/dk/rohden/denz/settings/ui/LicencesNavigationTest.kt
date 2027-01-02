package dk.rohden.denz.settings.ui

import android.content.Context
import android.net.ConnectivityManager
import android.provider.Settings
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.navigation.DenzApp
import dk.rohden.denz.navigation.LicenceRoute
import dk.rohden.denz.navigation.ProfileGraph
import dk.rohden.denz.navigation.SettingsRoute
import dk.rohden.denz.settings.data.LicencesRepository
import dk.rohden.denz.testing.rememberHomeViewModel
import dk.rohden.denz.testing.rememberProfileViewModel
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.string
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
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
class LicencesNavigationTest {
    @get:Rule
    val rule = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val repository =
        LicencesRepository(ApplicationProvider.getApplicationContext(), Dispatchers.Unconfined)
    private lateinit var navController: NavHostController
    private lateinit var backDispatcher: OnBackPressedDispatcher

    @Before
    fun resetFontScale() {
        RuntimeEnvironment.setFontScale(1f)
    }

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun inAirplaneModeTheLicencesListShowsBundledComponentsAndTheirFullLicenceText() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 1)
        shadowOf(context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager)
            .setActiveNetworkInfo(null)
        showSettings()

        openLicences()

        rule.screenTitle(R.string.licences_title).assertIsDisplayed()
        listOf("Material Symbols", "Fraunces font", "Inter font", "AndroidX and Jetpack Compose").forEach { name ->
            rule.onNodeWithTag(LICENCES_CONTENT_TAG).performScrollToNode(hasText(name))
            rule.onNodeWithText(name).assertIsDisplayed()
        }

        rule.onNodeWithTag(LICENCES_CONTENT_TAG).performScrollToNode(hasText("Material Symbols"))
        rule.onNodeWithText("Material Symbols").performClick()

        rule.onNode(hasText("Material Symbols") and isHeading()).assertIsDisplayed()
        rule.onNodeWithText("Version 2.0, January 2004", substring = true).assertIsDisplayed()
        rule
            .onNodeWithTag(
                LICENCE_CONTENT_TAG,
            ).performScrollToNode(hasText("END OF TERMS AND CONDITIONS", substring = true))
        rule.onNodeWithText("END OF TERMS AND CONDITIONS", substring = true).assertIsDisplayed()
    }

    @Test
    fun backFromTheLicencesListShowsSettingsAtTheAboutSection() {
        RuntimeEnvironment.setQualifiers("w411dp-h480dp")
        RuntimeEnvironment.setFontScale(2f)
        showSettings()
        rule.onNodeWithText("About").assertIsNotDisplayed()
        openLicences()
        rule.screenTitle(R.string.licences_title).assertIsDisplayed()

        rule.runOnIdle { backDispatcher.onBackPressed() }

        assertSettingsShownAtAbout()
    }

    @Test
    fun theUpActionOnTheLicencesListShowsSettingsAtTheAboutSection() {
        RuntimeEnvironment.setQualifiers("w411dp-h480dp")
        RuntimeEnvironment.setFontScale(2f)
        showSettings()
        rule.onNodeWithText("About").assertIsNotDisplayed()
        openLicences()
        rule.screenTitle(R.string.licences_title).assertIsDisplayed()

        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()

        assertSettingsShownAtAbout()
    }

    @Test
    fun backFromALicenceReturnsToTheLicencesList() {
        showSettings()
        openLicences()
        rule.onNodeWithText("Inter font").performClick()
        rule.runOnIdle { assertThat(navController.currentDestination!!.hasRoute<LicenceRoute>()).isTrue() }

        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()

        rule.screenTitle(R.string.licences_title).assertIsDisplayed()
    }

    private fun openLicences() {
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasText("Open-source licences"))
        rule.onNodeWithText("Open-source licences").performClick()
    }

    private fun assertSettingsShownAtAbout() {
        rule.screenTitle(R.string.settings_title).assertIsDisplayed()
        rule.runOnIdle { assertThat(navController.currentDestination!!.hasRoute<SettingsRoute>()).isTrue() }
        rule.onNodeWithText("About").assertIsDisplayed()
        rule.onNodeWithText("General").assertIsNotDisplayed()
    }

    private fun showSettings() {
        rule.setContent {
            navController = rememberNavController()
            backDispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            val settingsViewModel = remember { settingsViewModel() }
            DenzTheme {
                ProvideRegionalSettings {
                    DenzApp(
                        navController = navController,
                        homeViewModelProvider = { rememberHomeViewModel() },
                        profileViewModelProvider = { rememberProfileViewModel() },
                        settingsViewModelProvider = { settingsViewModel },
                        licencesViewModelProvider = { viewModel { LicencesViewModel(repository) } },
                        licenceViewModelProvider = { identifier ->
                            viewModel { LicenceViewModel(repository, identifier) }
                        },
                    )
                }
            }
        }
        rule.runOnIdle { navController.navigate(ProfileGraph) }
        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()
    }

    private fun settingsViewModel() =
        SettingsViewModel(
            preferences =
                object : SettingsPreferences {
                    override fun observe() = MutableStateFlow(UserPreferences(WeightUnit.KG, DistanceUnit.KM))

                    override suspend fun setWeightUnit(weightUnit: WeightUnit) = Unit

                    override suspend fun setDistanceUnit(distanceUnit: DistanceUnit) = Unit

                    override suspend fun setPbMinRepsDefault(reps: Int) = Unit

                    override suspend fun setRecoveryMode(mode: dk.rohden.denz.domain.recovery.RecoveryMode) = Unit

                    override suspend fun setCrossProgramRecovery(enabled: Boolean) = Unit
                },
            themePreferences =
                object : SettingsThemePreferences {
                    override fun observeTheme() = flowOf(ThemePreference.SYSTEM)

                    override suspend fun setTheme(theme: ThemePreference) = Unit

                    override suspend fun applyTheme(theme: ThemePreference) = Unit
                },
            applicationScope = scope,
            observationScope = scope,
        )
}
