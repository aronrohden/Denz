package dk.rohden.denz.settings.ui

import android.app.UiModeManager
import android.content.res.Configuration
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.cash.turbine.expectNoEvents
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.device.ThemeApplier
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.device.ThemeWriteQueue
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private val failedRollbackEvents =
    listOf(
        "apply:DARK",
        "save:DARK",
        "apply:LIGHT",
        "save-failed:LIGHT",
        "apply:DARK",
    )
private val systemRejectedEvents = failedRollbackEvents + "apply:DARK"
private val resumedLightEvents = systemRejectedEvents + listOf("apply:DARK", "apply:LIGHT", "save:LIGHT")

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SettingsViewModelTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun themeSelectionIsShownImmediatelyAppliedBeforeSavingAndKeptOutOfUserPreferences() =
        runTest {
            val userPreferences = FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
            val themePreferences = FakeThemePreferences(ThemePreference.SYSTEM)
            val viewModel =
                SettingsViewModel(
                    userPreferences,
                    themePreferences,
                    backgroundScope,
                    observationScope = backgroundScope,
                )

            viewModel.uiState.test {
                assertThat(awaitItem())
                    .isEqualTo(SettingsUiState(WeightUnit.KG, DistanceUnit.KM, ThemePreference.SYSTEM))
                runCurrent()

                viewModel.selectTheme(ThemePreference.DARK)

                assertThat(awaitItem())
                    .isEqualTo(SettingsUiState(WeightUnit.KG, DistanceUnit.KM, ThemePreference.DARK))
                assertThat(themePreferences.events).isEqualTo(emptyList())
                runCurrent()

                assertThat(themePreferences.events).isEqualTo(listOf("apply:DARK", "save:DARK"))
                assertThat(userPreferences.weightWrites).isEqualTo(emptyList())
                assertThat(userPreferences.distanceWrites).isEqualTo(emptyList())
            }
        }

    @Test
    fun failedThemeApplicationRestoresLastCompletedThemeAndAllowsLaterSelection() =
        runTest {
            val failures = mutableListOf<Throwable>()
            val scope =
                CoroutineScope(
                    backgroundScope.coroutineContext +
                        CoroutineExceptionHandler { _, failure -> failures += failure },
                )
            val themePreferences = FakeThemePreferences(ThemePreference.SYSTEM)
            val viewModel =
                SettingsViewModel(
                    FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM)),
                    themePreferences,
                    scope,
                    observationScope = scope,
                )
            runCurrent()

            viewModel.selectTheme(ThemePreference.DARK)
            runCurrent()
            themePreferences.failNextApplication = true
            viewModel.selectTheme(ThemePreference.LIGHT)
            runCurrent()

            assertThat(viewModel.uiState.value.theme).isEqualTo(ThemePreference.DARK)
            assertThat(themePreferences.effectivePlatformTheme).isEqualTo(ThemePreference.DARK)

            viewModel.selectTheme(ThemePreference.SYSTEM)
            runCurrent()

            assertThat(themePreferences.events).isEqualTo(
                listOf(
                    "apply:DARK",
                    "save:DARK",
                    "apply:LIGHT",
                    "apply:DARK",
                    "apply:SYSTEM",
                    "save:SYSTEM",
                ),
            )
            assertThat(viewModel.uiState.value.theme).isEqualTo(ThemePreference.SYSTEM)
            assertThat(failures.map { it.message }).isEqualTo(emptyList())
        }

    @Test
    fun failedThemePersistenceRestoresLastCompletedThemeAndAllowsLaterSelection() =
        runTest {
            val failures = mutableListOf<Throwable>()
            val scope =
                CoroutineScope(
                    backgroundScope.coroutineContext +
                        CoroutineExceptionHandler { _, failure -> failures += failure },
                )
            val themePreferences = FakeThemePreferences(ThemePreference.SYSTEM)
            val viewModel =
                SettingsViewModel(
                    FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM)),
                    themePreferences,
                    scope,
                    observationScope = scope,
                )
            runCurrent()

            viewModel.selectTheme(ThemePreference.DARK)
            runCurrent()
            themePreferences.failNextPersistence = true
            viewModel.selectTheme(ThemePreference.LIGHT)
            runCurrent()

            assertThat(viewModel.uiState.value.theme).isEqualTo(ThemePreference.DARK)
            assertThat(themePreferences.effectivePlatformTheme).isEqualTo(ThemePreference.DARK)

            viewModel.selectTheme(ThemePreference.SYSTEM)
            runCurrent()

            assertThat(themePreferences.events).isEqualTo(
                listOf(
                    "apply:DARK",
                    "save:DARK",
                    "apply:LIGHT",
                    "save-failed:LIGHT",
                    "apply:DARK",
                    "apply:SYSTEM",
                    "save:SYSTEM",
                ),
            )
            assertThat(viewModel.uiState.value.theme).isEqualTo(ThemePreference.SYSTEM)
            assertThat(failures.map { it.message }).isEqualTo(emptyList())
        }

    @Test
    fun failedRollbackDoesNotAllowTheQueueToApplyAnotherTheme() =
        runTest {
            val failures = mutableListOf<Throwable>()
            val scope =
                CoroutineScope(
                    backgroundScope.coroutineContext +
                        CoroutineExceptionHandler { _, failure -> failures += failure },
                )
            val themePreferences = FakeThemePreferences(ThemePreference.SYSTEM)
            val viewModel =
                SettingsViewModel(
                    FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM)),
                    themePreferences,
                    scope,
                    observationScope = scope,
                )
            runCurrent()

            viewModel.selectTheme(ThemePreference.DARK)
            runCurrent()
            themePreferences.failNextPersistence = true
            themePreferences.failNextApplicationTheme = ThemePreference.DARK

            viewModel.selectTheme(ThemePreference.LIGHT)
            runCurrent()
            assertThemeState(
                viewModel,
                themePreferences,
                ThemePreference.DARK,
                ThemePreference.LIGHT,
                failedRollbackEvents,
            )

            themePreferences.failNextApplicationTheme = ThemePreference.DARK
            viewModel.selectTheme(ThemePreference.SYSTEM)
            runCurrent()
            assertThemeState(
                viewModel,
                themePreferences,
                ThemePreference.DARK,
                ThemePreference.LIGHT,
                systemRejectedEvents,
            )

            viewModel.selectTheme(ThemePreference.LIGHT)
            runCurrent()
            assertThemeState(
                viewModel,
                themePreferences,
                ThemePreference.LIGHT,
                ThemePreference.LIGHT,
                resumedLightEvents,
            )
            assertThat(failures.map { it.message }).isEqualTo(emptyList())
        }

    private fun assertThemeState(
        viewModel: SettingsViewModel,
        preferences: FakeThemePreferences,
        selectedTheme: ThemePreference,
        effectiveTheme: ThemePreference,
        expectedEvents: List<String>,
    ) {
        assertThat(viewModel.uiState.value.theme).isEqualTo(selectedTheme)
        assertThat(preferences.persistedTheme).isEqualTo(selectedTheme)
        assertThat(preferences.effectivePlatformTheme).isEqualTo(effectiveTheme)
        assertThat(preferences.events).isEqualTo(expectedEvents)
    }

    @Test
    fun acceptedThemeSelectionsCompleteInFifoOrderAcrossDelayedPersistenceAndApplication() =
        runTest {
            val persistenceGate = CompletableDeferred<Unit>()
            val applicationGate = CompletableDeferred<Unit>()
            val themePreferences =
                FakeThemePreferences(ThemePreference.SYSTEM).apply {
                    delayedPersistenceTheme = ThemePreference.DARK
                    delayedPersistenceGate = persistenceGate
                    delayedApplicationTheme = ThemePreference.DARK
                    delayedApplicationCompletionGate = applicationGate
                }
            val viewModel =
                SettingsViewModel(
                    FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM)),
                    themePreferences,
                    backgroundScope,
                    observationScope = backgroundScope,
                )
            runCurrent()

            viewModel.selectTheme(ThemePreference.DARK)
            viewModel.selectTheme(ThemePreference.LIGHT)
            runCurrent()

            assertThat(themePreferences.events).isEqualTo(listOf("apply:start:DARK"))

            applicationGate.complete(Unit)
            runCurrent()
            assertThat(themePreferences.events)
                .isEqualTo(listOf("apply:start:DARK", "apply:DARK", "save:start:DARK"))

            persistenceGate.complete(Unit)
            runCurrent()
            assertThat(themePreferences.events).isEqualTo(
                listOf(
                    "apply:start:DARK",
                    "apply:DARK",
                    "save:start:DARK",
                    "save:DARK",
                    "apply:LIGHT",
                    "save:LIGHT",
                ),
            )
        }

    @Test
    fun appScopedThemeQueueSerializesSelectionsAcrossSettingsViewModels() =
        runTest {
            val themeWriteQueue = ThemeWriteQueue(backgroundScope)
            val applicationGate = CompletableDeferred<Unit>()
            val firstPreferences =
                FakeThemePreferences(ThemePreference.SYSTEM).apply {
                    delayedApplicationTheme = ThemePreference.DARK
                    delayedApplicationCompletionGate = applicationGate
                }
            val secondPreferences = FakeThemePreferences(ThemePreference.SYSTEM)
            val firstViewModel =
                SettingsViewModel(
                    FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM)),
                    firstPreferences,
                    backgroundScope,
                    themeWriteQueue = themeWriteQueue,
                    observationScope = backgroundScope,
                )
            val secondViewModel =
                SettingsViewModel(
                    FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM)),
                    secondPreferences,
                    backgroundScope,
                    themeWriteQueue = themeWriteQueue,
                    observationScope = backgroundScope,
                )
            runCurrent()

            firstViewModel.selectTheme(ThemePreference.DARK)
            runCurrent()
            assertThat(firstPreferences.events).isEqualTo(listOf("apply:start:DARK"))

            secondViewModel.selectTheme(ThemePreference.LIGHT)
            runCurrent()
            assertThat(secondPreferences.events).isEqualTo(emptyList())

            applicationGate.complete(Unit)
            runCurrent()

            assertThat(firstPreferences.events)
                .isEqualTo(listOf("apply:start:DARK", "apply:DARK", "save:DARK"))
            assertThat(secondPreferences.events).isEqualTo(listOf("apply:LIGHT", "save:LIGHT"))
            assertThat(firstViewModel.uiState.value.theme).isEqualTo(ThemePreference.DARK)
            assertThat(secondViewModel.uiState.value.theme).isEqualTo(ThemePreference.LIGHT)
        }

    @Test
    fun failedPendingThemeRestoresAnotherViewModelsLatestCompletedTheme() =
        runTest {
            val themeWriteQueue = ThemeWriteQueue(backgroundScope)
            val applicationGate = CompletableDeferred<Unit>()
            val themePreferences =
                FakeThemePreferences(ThemePreference.SYSTEM).apply {
                    delayedApplicationTheme = ThemePreference.LIGHT
                    delayedApplicationCompletionGate = applicationGate
                }
            val firstViewModel =
                SettingsViewModel(
                    FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM)),
                    themePreferences,
                    backgroundScope,
                    themeWriteQueue = themeWriteQueue,
                    observationScope = backgroundScope,
                )
            val secondViewModel =
                SettingsViewModel(
                    FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM)),
                    themePreferences,
                    backgroundScope,
                    themeWriteQueue = themeWriteQueue,
                    observationScope = backgroundScope,
                )
            runCurrent()

            firstViewModel.selectTheme(ThemePreference.DARK)
            secondViewModel.selectTheme(ThemePreference.LIGHT)
            runCurrent()

            assertThat(themePreferences.events)
                .isEqualTo(listOf("apply:DARK", "save:DARK", "apply:start:LIGHT"))

            themePreferences.failNextApplication = true
            applicationGate.complete(Unit)
            runCurrent()

            assertThat(secondViewModel.uiState.value.theme).isEqualTo(ThemePreference.DARK)
            assertThat(themePreferences.effectivePlatformTheme).isEqualTo(ThemePreference.DARK)
            assertThat(themePreferences.events).isEqualTo(
                listOf(
                    "apply:DARK",
                    "save:DARK",
                    "apply:start:LIGHT",
                    "apply:LIGHT",
                    "apply:DARK",
                ),
            )
        }

    @Test
    fun failedThemeSelectionUsesCompletedThemeBeforeAnotherViewModelsDelayedObservation() =
        runTest {
            val themeWriteQueue = ThemeWriteQueue(backgroundScope)
            val persistenceGate = CompletableDeferred<Unit>()
            val themePreferences =
                DelayedObservationThemePreferences(ThemePreference.SYSTEM).apply {
                    delayedPersistenceGate = persistenceGate
                }
            val firstViewModel =
                SettingsViewModel(
                    FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM)),
                    themePreferences,
                    backgroundScope,
                    themeWriteQueue = themeWriteQueue,
                    observationScope = backgroundScope,
                )
            val secondViewModel =
                SettingsViewModel(
                    FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM)),
                    themePreferences,
                    backgroundScope,
                    themeWriteQueue = themeWriteQueue,
                    observationScope = backgroundScope,
                )
            runCurrent()

            firstViewModel.selectTheme(ThemePreference.DARK)
            runCurrent()
            secondViewModel.selectTheme(ThemePreference.LIGHT)
            themePreferences.failNextApplication = true
            persistenceGate.complete(Unit)
            runCurrent()

            assertThat(themePreferences.observedThemeForSecondViewModel).isEqualTo(ThemePreference.SYSTEM)
            assertThat(secondViewModel.uiState.value.theme).isEqualTo(ThemePreference.DARK)
            assertThat(themePreferences.effectivePlatformTheme).isEqualTo(ThemePreference.DARK)
            assertThat(themePreferences.persistedTheme).isEqualTo(ThemePreference.DARK)

            themePreferences.deliverDelayedObservation()
            runCurrent()

            assertThat(secondViewModel.uiState.value.theme).isEqualTo(ThemePreference.DARK)
        }

    @Test
    fun startupBaselineRestoresStoredThemeWhenUnobservedViewModelSelectionFails() =
        runTest {
            val dataStore =
                PreferenceDataStoreFactory.create(scope = backgroundScope) {
                    temporaryFolder.newFile("startup-theme.preferences_pb")
                }
            val devicePreferences = DevicePreferencesRepository(dataStore)
            devicePreferences.setTheme(ThemePreference.DARK)

            var applicationUiMode = Configuration.UI_MODE_NIGHT_NO
            val themeWriteQueue = ThemeWriteQueue(backgroundScope)
            val themeApplier =
                ThemeApplier(
                    devicePreferences,
                    backgroundScope,
                    setApplicationNightMode = { mode ->
                        if (mode == UiModeManager.MODE_NIGHT_NO) {
                            throw IllegalStateException("Platform theme application failed")
                        }
                        applicationUiMode =
                            if (mode == UiModeManager.MODE_NIGHT_YES) {
                                Configuration.UI_MODE_NIGHT_YES
                            } else {
                                Configuration.UI_MODE_NIGHT_NO
                            }
                    },
                    applicationUiMode = { applicationUiMode },
                    systemUiMode = { Configuration.UI_MODE_NIGHT_NO },
                    themeWriteQueue = themeWriteQueue,
                )
            themeApplier.start()
            runCurrent()

            val themePreferences =
                object : SettingsThemePreferences {
                    override fun observeTheme() = emptyFlow<ThemePreference>()

                    override suspend fun setTheme(theme: ThemePreference) = devicePreferences.setTheme(theme)

                    override suspend fun applyTheme(theme: ThemePreference) =
                        themeApplier.applyAndAwaitConfiguration(theme)
                }
            val viewModel =
                SettingsViewModel(
                    FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM)),
                    themePreferences,
                    backgroundScope,
                    themeWriteQueue = themeWriteQueue,
                    observationScope = backgroundScope,
                )
            runCurrent()

            assertThat(viewModel.uiState.value.theme).isEqualTo(ThemePreference.SYSTEM)
            assertThat(themeApplier.appliedTheme.value).isEqualTo(ThemePreference.DARK)

            viewModel.selectTheme(ThemePreference.LIGHT)
            runCurrent()

            assertThat(viewModel.uiState.value.theme).isEqualTo(ThemePreference.DARK)
            assertThat(themeApplier.appliedTheme.value).isEqualTo(ThemePreference.DARK)
            assertThat(applicationUiMode).isEqualTo(Configuration.UI_MODE_NIGHT_YES)
            assertThat(devicePreferences.observe().first().theme).isEqualTo(ThemePreference.DARK)
        }

    @Test
    fun appScopedThemeQueueContinuesAfterASelectionFailsInAnotherViewModel() =
        runTest {
            val events = mutableListOf<String>()
            val themeWriteQueue = ThemeWriteQueue(backgroundScope)
            val firstPreferences =
                FakeThemePreferences(
                    ThemePreference.SYSTEM,
                    recordedEvents = events,
                    eventPrefix = "first:",
                ).apply {
                    failNextApplication = true
                }
            val secondPreferences =
                FakeThemePreferences(
                    ThemePreference.SYSTEM,
                    recordedEvents = events,
                    eventPrefix = "second:",
                )
            val firstViewModel =
                SettingsViewModel(
                    FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM)),
                    firstPreferences,
                    backgroundScope,
                    themeWriteQueue = themeWriteQueue,
                    observationScope = backgroundScope,
                )
            val secondViewModel =
                SettingsViewModel(
                    FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM)),
                    secondPreferences,
                    backgroundScope,
                    themeWriteQueue = themeWriteQueue,
                    observationScope = backgroundScope,
                )
            runCurrent()

            firstViewModel.selectTheme(ThemePreference.DARK)
            secondViewModel.selectTheme(ThemePreference.LIGHT)
            runCurrent()

            assertThat(events).isEqualTo(
                listOf(
                    "first:apply:DARK",
                    "first:apply:SYSTEM",
                    "second:apply:LIGHT",
                    "second:save:LIGHT",
                ),
            )
            assertThat(firstViewModel.uiState.value.theme).isEqualTo(ThemePreference.SYSTEM)
            assertThat(secondViewModel.uiState.value.theme).isEqualTo(ThemePreference.LIGHT)
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SettingsUnitPreferencesViewModelTest {
    @Test
    fun unitSelectionsAppearBeforeTheRepositoryConfirmsThem() =
        runTest {
            val preferences = FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
            val viewModel =
                SettingsViewModel(
                    preferences,
                    FakeThemePreferences(ThemePreference.SYSTEM),
                    backgroundScope,
                    observationScope = backgroundScope,
                )

            viewModel.uiState.test {
                assertThat(awaitItem()).isEqualTo(SettingsUiState(WeightUnit.KG, DistanceUnit.KM))
                runCurrent()

                viewModel.selectWeightUnit(WeightUnit.LB)

                assertThat(awaitItem()).isEqualTo(SettingsUiState(WeightUnit.LB, DistanceUnit.KM))
                assertThat(preferences.weightWrites).isEqualTo(emptyList())
                runCurrent()
                assertThat(preferences.values.value).isEqualTo(UserPreferences(WeightUnit.LB, DistanceUnit.KM))
                assertThat(preferences.weightWrites).containsExactly(WeightUnit.LB)
            }
        }

    @Test
    fun choosingMilesLeavesKilogramsSelected() =
        runTest {
            val preferences = FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
            val viewModel =
                SettingsViewModel(
                    preferences,
                    FakeThemePreferences(ThemePreference.SYSTEM),
                    backgroundScope,
                    observationScope = backgroundScope,
                )

            viewModel.uiState.test {
                assertThat(awaitItem()).isEqualTo(SettingsUiState(WeightUnit.KG, DistanceUnit.KM))
                runCurrent()

                viewModel.selectDistanceUnit(DistanceUnit.MI)

                assertThat(awaitItem()).isEqualTo(SettingsUiState(WeightUnit.KG, DistanceUnit.MI))
                runCurrent()
                assertThat(preferences.values.value).isEqualTo(UserPreferences(WeightUnit.KG, DistanceUnit.MI))
            }
        }

    @Test
    fun rapidRepeatedSelectionsPersistTheLastUnitWithoutChangingTheOtherField() =
        runTest {
            val preferences = FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
            val viewModel =
                SettingsViewModel(
                    preferences,
                    FakeThemePreferences(ThemePreference.SYSTEM),
                    backgroundScope,
                    observationScope = backgroundScope,
                )

            viewModel.uiState.test {
                assertThat(awaitItem()).isEqualTo(SettingsUiState(WeightUnit.KG, DistanceUnit.KM))
                runCurrent()

                viewModel.selectWeightUnit(WeightUnit.KG)
                viewModel.selectDistanceUnit(DistanceUnit.MI)
                assertThat(awaitItem()).isEqualTo(SettingsUiState(WeightUnit.KG, DistanceUnit.MI))
                viewModel.selectWeightUnit(WeightUnit.LB)
                assertThat(awaitItem()).isEqualTo(SettingsUiState(WeightUnit.LB, DistanceUnit.MI))
                viewModel.selectWeightUnit(WeightUnit.KG)
                assertThat(awaitItem()).isEqualTo(SettingsUiState(WeightUnit.KG, DistanceUnit.MI))
                viewModel.selectWeightUnit(WeightUnit.LB)
                assertThat(awaitItem()).isEqualTo(SettingsUiState(WeightUnit.LB, DistanceUnit.MI))
                runCurrent()

                assertThat(preferences.weightWrites).containsExactly(
                    WeightUnit.KG,
                    WeightUnit.LB,
                    WeightUnit.KG,
                    WeightUnit.LB,
                )
                assertThat(preferences.values.value).isEqualTo(UserPreferences(WeightUnit.LB, DistanceUnit.MI))
                expectNoEvents()
            }
        }

    @Test
    fun unitChangesRemainAvailableOfflineAndSignedOut() =
        runTest {
            val preferences = FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
            val viewModel =
                SettingsViewModel(
                    preferences,
                    FakeThemePreferences(ThemePreference.SYSTEM),
                    backgroundScope,
                    observationScope = backgroundScope,
                )
            runCurrent()

            viewModel.selectWeightUnit(WeightUnit.LB)
            runCurrent()

            assertThat(viewModel.uiState.value.weightUnit).isEqualTo(WeightUnit.LB)
            assertThat(preferences.values.value?.weightUnit).isEqualTo(WeightUnit.LB)
        }

    @Test
    fun failedWriteRestoresObservedValueAndDoesNotStopLaterWrites() =
        runTest {
            val preferences = FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
            preferences.failNextWeightWrite = true
            val viewModel =
                SettingsViewModel(
                    preferences,
                    FakeThemePreferences(ThemePreference.SYSTEM),
                    backgroundScope,
                    observationScope = backgroundScope,
                )

            viewModel.uiState.test {
                assertThat(awaitItem()).isEqualTo(SettingsUiState(WeightUnit.KG, DistanceUnit.KM))
                runCurrent()

                viewModel.selectWeightUnit(WeightUnit.LB)
                assertThat(awaitItem()).isEqualTo(SettingsUiState(WeightUnit.LB, DistanceUnit.KM))
                runCurrent()

                assertThat(awaitItem()).isEqualTo(SettingsUiState(WeightUnit.KG, DistanceUnit.KM))
                assertThat(preferences.values.value).isEqualTo(UserPreferences(WeightUnit.KG, DistanceUnit.KM))

                viewModel.selectDistanceUnit(DistanceUnit.MI)
                assertThat(awaitItem()).isEqualTo(SettingsUiState(WeightUnit.KG, DistanceUnit.MI))
                runCurrent()

                assertThat(preferences.values.value).isEqualTo(UserPreferences(WeightUnit.KG, DistanceUnit.MI))
            }
        }

    @Test
    fun cancelledWriteRestartsQueuedWritesAndAllowsLaterSelections() =
        runTest {
            val preferences = FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
            val cancelledWrite = CompletableDeferred<Unit>()
            preferences.weightWriteGate = cancelledWrite
            val viewModel =
                SettingsViewModel(
                    preferences,
                    FakeThemePreferences(ThemePreference.SYSTEM),
                    backgroundScope,
                    observationScope = backgroundScope,
                )
            runCurrent()

            viewModel.selectWeightUnit(WeightUnit.LB)
            runCurrent()
            viewModel.selectDistanceUnit(DistanceUnit.MI)

            cancelledWrite.cancel()
            runCurrent()

            assertThat(viewModel.uiState.value).isEqualTo(SettingsUiState(WeightUnit.KG, DistanceUnit.MI))
            assertThat(preferences.values.value).isEqualTo(UserPreferences(WeightUnit.KG, DistanceUnit.MI))
            assertThat(preferences.distanceWrites).containsExactly(DistanceUnit.MI)

            viewModel.selectWeightUnit(WeightUnit.LB)
            runCurrent()

            assertThat(viewModel.uiState.value).isEqualTo(SettingsUiState(WeightUnit.LB, DistanceUnit.MI))
            assertThat(preferences.values.value).isEqualTo(UserPreferences(WeightUnit.LB, DistanceUnit.MI))
            assertThat(preferences.weightWrites).containsExactly(WeightUnit.LB)
        }

    @Test
    fun aPbMinimumRepsChoiceShowsAtOnceAndIsStored() =
        runTest {
            val preferences = FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
            val viewModel =
                SettingsViewModel(
                    preferences,
                    FakeThemePreferences(ThemePreference.SYSTEM),
                    backgroundScope,
                    observationScope = backgroundScope,
                )
            runCurrent()
            assertThat(viewModel.uiState.value.pbMinRepsDefault).isEqualTo(1)

            viewModel.selectPbMinRepsDefault(5)

            assertThat(viewModel.uiState.value.pbMinRepsDefault).isEqualTo(5)
            runCurrent()
            assertThat(preferences.pbMinRepsWrites).containsExactly(5)
            assertThat(viewModel.uiState.value.pbMinRepsDefault).isEqualTo(5)
        }

    @Test
    fun recoverySettingsChangeOptimisticallyOfflineAndSignedOut() =
        runTest {
            val preferences = FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
            val viewModel =
                SettingsViewModel(
                    preferences,
                    FakeThemePreferences(ThemePreference.SYSTEM),
                    backgroundScope,
                    observationScope = backgroundScope,
                )

            viewModel.uiState.test {
                assertThat(awaitItem().recoveryMode).isEqualTo(RecoveryMode.WARN)
                runCurrent()

                viewModel.selectRecoveryMode(RecoveryMode.REFUSE)

                assertThat(awaitItem().recoveryMode).isEqualTo(RecoveryMode.REFUSE)
                assertThat(preferences.recoveryModeWrites).isEqualTo(emptyList())
                runCurrent()
                assertThat(preferences.recoveryModeWrites).containsExactly(RecoveryMode.REFUSE)
                assertThat(preferences.values.value?.recoveryMode).isEqualTo(RecoveryMode.REFUSE)

                viewModel.selectCrossProgramRecovery(true)

                assertThat(awaitItem().crossProgramRecovery).isTrue()
                assertThat(preferences.crossProgramRecoveryWrites).isEqualTo(emptyList())
                runCurrent()
                assertThat(preferences.crossProgramRecoveryWrites).containsExactly(true)
                assertThat(preferences.values.value?.crossProgramRecovery).isEqualTo(true)
            }
        }
}

private class FakeSettingsPreferences(
    initial: UserPreferences,
) : SettingsPreferences {
    val values = MutableStateFlow<UserPreferences?>(initial)
    val weightWrites = mutableListOf<WeightUnit>()
    val distanceWrites = mutableListOf<DistanceUnit>()
    val pbMinRepsWrites = mutableListOf<Int>()
    val recoveryModeWrites = mutableListOf<RecoveryMode>()
    val crossProgramRecoveryWrites = mutableListOf<Boolean>()
    var failNextWeightWrite = false
    var weightWriteGate: CompletableDeferred<Unit>? = null

    override fun observe() = values

    override suspend fun setWeightUnit(weightUnit: WeightUnit) {
        if (failNextWeightWrite) {
            failNextWeightWrite = false
            throw IllegalStateException("Repository write failed")
        }
        weightWriteGate?.let { gate ->
            weightWriteGate = null
            gate.await()
        }
        weightWrites += weightUnit
        values.value = values.value!!.copy(weightUnit = weightUnit)
    }

    override suspend fun setDistanceUnit(distanceUnit: DistanceUnit) {
        distanceWrites += distanceUnit
        values.value = values.value!!.copy(distanceUnit = distanceUnit)
    }

    override suspend fun setPbMinRepsDefault(reps: Int) {
        pbMinRepsWrites += reps
        values.value = values.value!!.copy(pbMinRepsDefault = reps)
    }

    override suspend fun setRecoveryMode(mode: RecoveryMode) {
        recoveryModeWrites += mode
        values.value = values.value!!.copy(recoveryMode = mode)
    }

    override suspend fun setCrossProgramRecovery(enabled: Boolean) {
        crossProgramRecoveryWrites += enabled
        values.value = values.value!!.copy(crossProgramRecovery = enabled)
    }
}

private class DelayedObservationThemePreferences(
    initial: ThemePreference,
) : SettingsThemePreferences {
    private val observers = mutableListOf<MutableStateFlow<ThemePreference>>()
    private val storedTheme = MutableStateFlow(initial)
    val persistedTheme: ThemePreference
        get() = storedTheme.value
    val observedThemeForSecondViewModel: ThemePreference
        get() = observers[1].value
    var effectivePlatformTheme: ThemePreference = initial
        private set
    var delayedPersistenceGate: CompletableDeferred<Unit>? = null
    var failNextApplication = false

    override fun observeTheme() = MutableStateFlow(storedTheme.value).also(observers::add)

    override suspend fun setTheme(theme: ThemePreference) {
        delayedPersistenceGate?.let { gate ->
            delayedPersistenceGate = null
            gate.await()
        }
        storedTheme.value = theme
        observers.first().value = theme
    }

    override suspend fun applyTheme(theme: ThemePreference) {
        if (failNextApplication) {
            failNextApplication = false
            throw IllegalStateException("Theme application failed")
        }
        effectivePlatformTheme = theme
    }

    fun deliverDelayedObservation() {
        observers[1].value = storedTheme.value
    }
}

private class FakeThemePreferences(
    initial: ThemePreference,
    private val recordedEvents: MutableList<String> = mutableListOf(),
    private val eventPrefix: String = "",
) : SettingsThemePreferences {
    private val values = MutableStateFlow(initial)
    val events: List<String> = recordedEvents
    val persistedTheme: ThemePreference
        get() = values.value
    var effectivePlatformTheme: ThemePreference = initial
        private set
    var failNextApplication = false
    var failNextPersistence = false
    var failNextApplicationTheme: ThemePreference? = null
    var delayedPersistenceTheme: ThemePreference? = null
    var delayedPersistenceGate: CompletableDeferred<Unit>? = null
    var delayedApplicationTheme: ThemePreference? = null
    var delayedApplicationCompletionGate: CompletableDeferred<Unit>? = null

    override fun observeTheme() = values

    override suspend fun setTheme(theme: ThemePreference) {
        if (failNextPersistence) {
            failNextPersistence = false
            record("save-failed:$theme")
            throw IllegalStateException("Theme persistence failed")
        }
        if (theme == delayedPersistenceTheme) {
            record("save:start:$theme")
            delayedPersistenceGate!!.await()
        }
        record("save:$theme")
        values.value = theme
    }

    override suspend fun applyTheme(theme: ThemePreference) {
        if (theme == delayedApplicationTheme) {
            record("apply:start:$theme")
            delayedApplicationCompletionGate!!.await()
        }
        record("apply:$theme")
        if (failNextApplication || failNextApplicationTheme == theme) {
            failNextApplication = false
            failNextApplicationTheme = null
            throw IllegalStateException("Platform theme application failed")
        }
        effectivePlatformTheme = theme
    }

    private fun record(event: String) {
        recordedEvents += "$eventPrefix$event"
    }
}
