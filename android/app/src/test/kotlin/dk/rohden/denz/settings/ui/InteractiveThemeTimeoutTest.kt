package dk.rohden.denz.settings.ui

import android.app.UiModeManager
import android.content.res.Configuration
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.device.ThemeApplier
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.device.ThemeWriteQueue
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class InteractiveThemeTimeoutTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun timedOutSelectionIsNotSavedAndTheQueueGatesSelectionsUntilRollbackMatches() =
        runTest {
            val file = temporaryFolder.newFile("interactive-theme.preferences_pb")
            val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { file }
            val repository = DevicePreferencesRepository(dataStore)
            repository.setTheme(ThemePreference.DARK)

            val platform = PlatformConfiguration()
            val saves = mutableListOf<ThemePreference>()
            val viewModel = viewModel(repository, platform, saves, backgroundScope)
            runCurrent()

            viewModel.selectTheme(ThemePreference.LIGHT)
            advanceTimeBy(5_000)
            assertThat(platform.requests).containsExactly(UiModeManager.MODE_NIGHT_NO, UiModeManager.MODE_NIGHT_YES)
            assertThat(viewModel.uiState.value.theme).isEqualTo(ThemePreference.DARK)
            assertThat(repository.observe().first().theme).isEqualTo(ThemePreference.DARK)

            viewModel.selectTheme(ThemePreference.SYSTEM)
            advanceTimeBy(5_000)
            assertThat(platform.requests).containsExactly(
                UiModeManager.MODE_NIGHT_NO,
                UiModeManager.MODE_NIGHT_YES,
                UiModeManager.MODE_NIGHT_YES,
            )
            assertThat(viewModel.uiState.value.theme).isEqualTo(ThemePreference.DARK)
            assertThat(repository.observe().first().theme).isEqualTo(ThemePreference.DARK)

            platform.darkConfigurationArrives = true
            viewModel.selectTheme(ThemePreference.SYSTEM)
            runCurrent()
            assertThat(platform.requests).containsExactly(
                UiModeManager.MODE_NIGHT_NO,
                UiModeManager.MODE_NIGHT_YES,
                UiModeManager.MODE_NIGHT_YES,
                UiModeManager.MODE_NIGHT_YES,
                UiModeManager.MODE_NIGHT_AUTO,
            )
            assertThat(saves).containsExactly(ThemePreference.SYSTEM)
            assertThat(repository.observe().first().theme).isEqualTo(ThemePreference.SYSTEM)
            assertThat(viewModel.uiState.value.theme).isEqualTo(ThemePreference.SYSTEM)
        }

    private fun viewModel(
        repository: DevicePreferencesRepository,
        platform: PlatformConfiguration,
        saves: MutableList<ThemePreference>,
        scope: CoroutineScope,
    ): SettingsViewModel {
        val applier =
            ThemeApplier(
                repository,
                scope,
                setApplicationNightMode = platform::request,
                applicationUiMode = { platform.applicationMode },
            )
        return SettingsViewModel(
            preferences = UnusedUnitPreferences,
            themePreferences =
                object : SettingsThemePreferences {
                    override fun observeTheme() = repository.observe().map { it.theme }

                    override suspend fun setTheme(theme: ThemePreference) {
                        saves += theme
                        repository.setTheme(theme)
                    }

                    override suspend fun applyTheme(theme: ThemePreference) = applier.applyAndAwaitConfiguration(theme)
                },
            applicationScope = scope,
            themeWriteQueue = ThemeWriteQueue(scope),
            observationScope = scope,
        )
    }

    private class PlatformConfiguration {
        val requests = mutableListOf<Int>()
        var darkConfigurationArrives = false
        var applicationMode = Configuration.UI_MODE_NIGHT_YES
            private set

        fun request(mode: Int) {
            requests += mode
            applicationMode =
                when (mode) {
                    UiModeManager.MODE_NIGHT_NO -> {
                        applicationMode
                    }

                    UiModeManager.MODE_NIGHT_AUTO -> {
                        Configuration.UI_MODE_NIGHT_NO
                    }

                    UiModeManager.MODE_NIGHT_YES -> {
                        if (darkConfigurationArrives) {
                            Configuration.UI_MODE_NIGHT_YES
                        } else {
                            // Simulate the late Light configuration arriving during rollback.
                            Configuration.UI_MODE_NIGHT_NO
                        }
                    }

                    else -> {
                        error("Unexpected platform mode: $mode")
                    }
                }
        }
    }

    private object UnusedUnitPreferences : SettingsPreferences {
        override fun observe() = emptyFlow<UserPreferences?>()

        override suspend fun setWeightUnit(weightUnit: WeightUnit) = error("Unexpected weight-unit write")

        override suspend fun setDistanceUnit(distanceUnit: DistanceUnit) = error("Unexpected distance-unit write")

        override suspend fun setPbMinRepsDefault(reps: Int) = error("Unexpected PB minimum reps write")

        override suspend fun setRecoveryMode(mode: dk.rohden.denz.domain.recovery.RecoveryMode) =
            error("Unexpected recovery mode write")

        override suspend fun setCrossProgramRecovery(enabled: Boolean) = error("Unexpected cross-program write")
    }
}
