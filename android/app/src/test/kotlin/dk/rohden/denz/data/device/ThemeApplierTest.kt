package dk.rohden.denz.data.device

import android.app.UiModeManager
import android.content.res.Configuration
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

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
        runBlocking {
            val preferencesScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val applicationScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val applicationUiMode = AtomicInteger(Configuration.UI_MODE_NIGHT_NO)
            val platformModeApplied = CountDownLatch(1)
            val completed = CompletableDeferred<Unit>()
            var platformMode: Int? = null
            val themeApplier =
                ThemeApplier(
                    repository(preferencesScope),
                    applicationScope,
                    setApplicationNightMode = {
                        platformMode = it
                        platformModeApplied.countDown()
                    },
                    applicationUiMode = applicationUiMode::get,
                    systemUiMode = { Configuration.UI_MODE_NIGHT_NO },
                )
            try {
                applicationScope.launch {
                    themeApplier.applyAndAwaitConfiguration(ThemePreference.DARK)
                    completed.complete(Unit)
                }

                assertThat(platformModeApplied.await(5, TimeUnit.SECONDS)).isTrue()
                assertThat(platformMode).isEqualTo(UiModeManager.MODE_NIGHT_YES)
                assertThat(completed.isCompleted).isFalse()

                applicationUiMode.set(Configuration.UI_MODE_NIGHT_YES)

                withTimeout(5_000) { completed.await() }
                assertThat(completed.isCompleted).isTrue()
            } finally {
                preferencesScope.cancel()
                applicationScope.cancel()
            }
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
