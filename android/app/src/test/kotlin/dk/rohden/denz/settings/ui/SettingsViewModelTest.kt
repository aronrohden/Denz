package dk.rohden.denz.settings.ui

import app.cash.turbine.expectNoEvents
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @Test
    fun unitSelectionsAppearBeforeTheRepositoryConfirmsThem() =
        runTest {
            val preferences = FakeSettingsPreferences(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
            val viewModel = SettingsViewModel(preferences, backgroundScope, observationScope = backgroundScope)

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
            val viewModel = SettingsViewModel(preferences, backgroundScope, observationScope = backgroundScope)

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
            val viewModel = SettingsViewModel(preferences, backgroundScope, observationScope = backgroundScope)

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
            val viewModel = SettingsViewModel(preferences, backgroundScope, observationScope = backgroundScope)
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
            val viewModel = SettingsViewModel(preferences, backgroundScope, observationScope = backgroundScope)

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
            val viewModel = SettingsViewModel(preferences, backgroundScope, observationScope = backgroundScope)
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

    private class FakeSettingsPreferences(
        initial: UserPreferences,
    ) : SettingsPreferences {
        val values = MutableStateFlow<UserPreferences?>(initial)
        val weightWrites = mutableListOf<WeightUnit>()
        val distanceWrites = mutableListOf<DistanceUnit>()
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
    }
}
