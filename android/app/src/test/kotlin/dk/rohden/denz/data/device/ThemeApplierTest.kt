package dk.rohden.denz.data.device

import android.app.UiModeManager
import android.content.res.Configuration
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ThemeApplierTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun systemThemeMapsToAutomaticPlatformMode() {
        assertThat(ThemeApplier.platformNightMode(ThemePreference.SYSTEM))
            .isEqualTo(UiModeManager.MODE_NIGHT_AUTO)
    }

    @Test
    fun applyingLightThemeUsesThePlatformLightOverride() {
        var appliedMode: Int? = null
        val preferencesScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val repository = repository(preferencesScope)
        val themeApplier =
            ThemeApplier(
                repository,
                applicationScope,
                setApplicationNightMode = { appliedMode = it },
            )

        try {
            themeApplier.apply(ThemePreference.LIGHT)

            assertThat(appliedMode).isEqualTo(UiModeManager.MODE_NIGHT_NO)
        } finally {
            preferencesScope.cancel()
            applicationScope.cancel()
        }
    }

    @Test
    fun darkThemeMapsToThePlatformDarkOverride() {
        assertThat(ThemeApplier.platformNightMode(ThemePreference.DARK))
            .isEqualTo(UiModeManager.MODE_NIGHT_YES)
    }

    @Test
    fun readinessWaitsForTheApplicationConfigurationToMatchTheSelection() {
        val preferencesScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val themeApplier =
            ThemeApplier(
                repository(preferencesScope),
                applicationScope,
                setApplicationNightMode = {},
            )

        try {
            assertThat(
                themeApplier.isReadyForConfiguration(
                    Configuration.UI_MODE_NIGHT_NO,
                    Configuration.UI_MODE_NIGHT_NO,
                ),
            ).isFalse()

            themeApplier.apply(ThemePreference.DARK)

            assertThat(
                themeApplier.isReadyForConfiguration(
                    Configuration.UI_MODE_NIGHT_NO,
                    Configuration.UI_MODE_NIGHT_NO,
                ),
            ).isFalse()
            assertThat(
                themeApplier.isReadyForConfiguration(
                    Configuration.UI_MODE_NIGHT_YES,
                    Configuration.UI_MODE_NIGHT_NO,
                ),
            ).isTrue()

            themeApplier.apply(ThemePreference.SYSTEM)

            assertThat(
                themeApplier.isReadyForConfiguration(
                    Configuration.UI_MODE_NIGHT_YES,
                    Configuration.UI_MODE_NIGHT_NO,
                ),
            ).isFalse()
            assertThat(
                themeApplier.isReadyForConfiguration(
                    Configuration.UI_MODE_NIGHT_NO,
                    Configuration.UI_MODE_NIGHT_NO,
                ),
            ).isTrue()
        } finally {
            preferencesScope.cancel()
            applicationScope.cancel()
        }
    }

    @Test
    fun applyingThemeWaitsUntilTheApplicationConfigurationMatches() =
        runTest {
            var applicationUiMode = Configuration.UI_MODE_NIGHT_NO
            var platformMode: Int? = null
            val themeApplier =
                ThemeApplier(
                    repository(backgroundScope),
                    backgroundScope,
                    setApplicationNightMode = { platformMode = it },
                    applicationUiMode = { applicationUiMode },
                )

            val applying = launch { themeApplier.applyAndAwaitConfiguration(ThemePreference.DARK) }
            advanceTimeBy(100)
            assertThat(platformMode).isEqualTo(UiModeManager.MODE_NIGHT_YES)
            assertThat(applying.isCompleted).isFalse()

            applicationUiMode = Configuration.UI_MODE_NIGHT_YES
            advanceTimeBy(100)
            assertThat(applying.isCompleted).isTrue()
        }

    @Test
    fun configurationThatNeverMatchesFailsWithoutCancellingTheCaller() =
        runTest {
            val themeApplier =
                ThemeApplier(
                    repository(backgroundScope),
                    backgroundScope,
                    setApplicationNightMode = {},
                )
            val applying =
                async { runCatching { themeApplier.applyAndAwaitConfiguration(ThemePreference.DARK) } }

            advanceTimeBy(2_000)
            runCurrent()

            assertThat(applying.isCompleted).isTrue()
            assertThat(applying.await().exceptionOrNull()).isNotNull().isInstanceOf<IllegalStateException>()
        }

    @Test
    fun callerTimeoutStillPropagatesAsCancellationWhileWaitingForConfiguration() =
        runTest {
            var platformMode: Int? = null
            val themeApplier =
                ThemeApplier(
                    repository(backgroundScope),
                    backgroundScope,
                    setApplicationNightMode = { platformMode = it },
                )

            val result =
                runCatching {
                    withTimeout(100) { themeApplier.applyAndAwaitConfiguration(ThemePreference.DARK) }
                }

            assertThat(platformMode).isEqualTo(UiModeManager.MODE_NIGHT_YES)
            assertThat(result.exceptionOrNull()).isNotNull().isInstanceOf<TimeoutCancellationException>()
        }

    @Test
    fun startupReappliesTheStoredModeWhenThePlatformAlreadyUsesIt() =
        runBlocking {
            val preferencesScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val repository = repository(preferencesScope)
            repository.setTheme(ThemePreference.DARK)

            val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            val appliedModes = mutableListOf<Int>()
            val themeApplier =
                ThemeApplier(
                    repository,
                    applicationScope,
                    setApplicationNightMode = { appliedModes += it },
                )
            try {
                themeApplier.start()

                assertThat(themeApplier.appliedTheme.filterNotNull().first()).isEqualTo(ThemePreference.DARK)
                assertThat(appliedModes).isEqualTo(listOf(UiModeManager.MODE_NIGHT_YES))
            } finally {
                preferencesScope.cancel()
                applicationScope.cancel()
            }
        }

    @Test
    fun startupReconciliationDoesNotApplyLaterPreferenceChanges() =
        runBlocking {
            val preferencesScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val repository = repository(preferencesScope)
            val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            val appliedModes = mutableListOf<Int>()
            val themeApplier =
                ThemeApplier(
                    repository,
                    applicationScope,
                    setApplicationNightMode = { appliedModes += it },
                )
            try {
                themeApplier.start()
                assertThat(themeApplier.appliedTheme.filterNotNull().first()).isEqualTo(ThemePreference.SYSTEM)

                repository.setTheme(ThemePreference.DARK)
                repository.observe().first { it.theme == ThemePreference.DARK }
                delay(50)

                assertThat(appliedModes).isEqualTo(listOf(UiModeManager.MODE_NIGHT_AUTO))
                assertThat(themeApplier.appliedTheme.value).isEqualTo(ThemePreference.SYSTEM)
            } finally {
                preferencesScope.cancel()
                applicationScope.cancel()
            }
        }

    private fun repository(scope: CoroutineScope): DevicePreferencesRepository =
        temporaryFolder.newFile("device.preferences_pb").let { file ->
            DevicePreferencesRepository(
                PreferenceDataStoreFactory.create(scope = scope) { file },
            )
        }
}
