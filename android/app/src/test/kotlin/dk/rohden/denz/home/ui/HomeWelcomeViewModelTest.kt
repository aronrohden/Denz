package dk.rohden.denz.home.ui

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.user.DisplayNameRejection
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.FakeHomeStores
import dk.rohden.denz.testing.newHomeViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test

class HomeWelcomeViewModelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun theCardStaysHiddenUntilTheLocalUserHasEmitted() =
        runTest {
            val stores = FakeHomeStores(emitInitially = false)
            val viewModel = newHomeViewModel(stores, scope)

            viewModel.uiState.test {
                assertThat(awaitItem().welcome.cardVisible).isFalse()
                stores.emitPreferences()
                stores.emitDevice()
                expectNoEvents()

                stores.emitUser()

                assertThat(awaitItem().welcome.cardVisible).isTrue()
            }
        }

    @Test
    fun theCardStaysHiddenUntilTheUnitPreferencesHaveEmitted() =
        runTest {
            val stores = FakeHomeStores(emitInitially = false)
            val viewModel = newHomeViewModel(stores, scope)

            viewModel.uiState.test {
                assertThat(awaitItem().welcome.cardVisible).isFalse()
                stores.emitUser()
                stores.emitDevice()
                expectNoEvents()

                stores.emitPreferences()

                assertThat(awaitItem().welcome.cardVisible).isTrue()
            }
        }

    @Test
    fun theCardStaysHiddenUntilTheDevicePreferencesHaveEmitted() =
        runTest {
            val stores = FakeHomeStores(emitInitially = false)
            val viewModel = newHomeViewModel(stores, scope)

            viewModel.uiState.test {
                assertThat(awaitItem().welcome.cardVisible).isFalse()
                stores.emitUser()
                stores.emitPreferences()
                expectNoEvents()

                stores.emitDevice()

                assertThat(awaitItem().welcome.cardVisible).isTrue()
            }
        }

    @Test
    fun aNewUserWithoutANameAndWithAnUnhandledCardSeesTheCard() {
        val viewModel = newHomeViewModel(FakeHomeStores(), scope)

        assertThat(viewModel.uiState.value.welcome.cardVisible).isTrue()
    }

    @Test
    fun aMissingStoredUserCountsAsNoNameSoTheCardIsShown() {
        val stores = FakeHomeStores(emitInitially = false)
        stores.emitUser(null)
        stores.emitPreferences(null)
        stores.emitDevice()

        val viewModel = newHomeViewModel(stores, scope)

        assertThat(viewModel.uiState.value.welcome.cardVisible).isTrue()
    }

    @Test
    fun aNameSetElsewhereKeepsTheCardHiddenEvenThoughItWasNeverHandled() {
        val stores = FakeHomeStores(displayName = "Aron", welcomeHandled = false)

        val viewModel = newHomeViewModel(stores, scope)

        assertThat(viewModel.uiState.value.welcome.cardVisible).isFalse()
        assertThat(stores.storedWelcomeHandled).isFalse()
    }

    @Test
    fun aHandledCardStaysHiddenForAUserWithoutAName() {
        val viewModel = newHomeViewModel(FakeHomeStores(welcomeHandled = true), scope)

        assertThat(viewModel.uiState.value.welcome.cardVisible).isFalse()
    }

    @Test
    fun aNameSetFromProfileWhileHomeIsShownHidesTheCard() =
        runTest {
            val stores = FakeHomeStores()
            val viewModel = newHomeViewModel(stores, scope)

            viewModel.uiState.test {
                assertThat(awaitItem().welcome.cardVisible).isTrue()

                stores.changeNameElsewhere("Aron")

                val state = awaitItem().welcome
                assertThat(state.cardVisible).isFalse()
                assertThat(state.displayName).isEqualTo("Aron")
            }
        }

    @Test
    fun laterHidesTheCardAtOnceAndStoresTheHandledStateWithoutTouchingNameOrUnits() =
        runTest {
            val stores = FakeHomeStores()
            val viewModel = newHomeViewModel(stores, scope)

            viewModel.uiState.test {
                assertThat(awaitItem().welcome.cardVisible).isTrue()

                viewModel.markWelcomeHandled()

                assertThat(awaitItem().welcome.cardVisible).isFalse()
                assertThat(stores.handledWrites).containsExactly(true)
                assertThat(stores.storedWelcomeHandled).isTrue()
                assertThat(stores.storedName).isNull()
                assertThat(stores.nameWrites).isEmpty()
                assertThat(stores.weightWrites).isEmpty()
                assertThat(stores.distanceWrites).isEmpty()
            }
        }

    @Test
    fun theHandledStateIsWrittenOnlyOnceHoweverOftenTheCardIsHandled() {
        val stores = FakeHomeStores()
        val viewModel = newHomeViewModel(stores, scope)

        viewModel.markWelcomeHandled()
        viewModel.markWelcomeHandled()

        assertThat(stores.handledWrites).containsExactly(true)
    }

    @Test
    fun aFailedHandledWriteBringsTheCardBackSoTheStoredStateStaysTheTruth() {
        val stores = FakeHomeStores().apply { failure = IllegalStateException("disk full") }
        val viewModel = newHomeViewModel(stores, scope)

        viewModel.markWelcomeHandled()

        assertThat(stores.storedWelcomeHandled).isFalse()
        assertThat(viewModel.uiState.value.welcome.cardVisible).isTrue()
    }

    @Test
    fun anAcceptedNameIsWrittenTrimmedAndShownAtOnceWhileTheWriteIsPending() {
        val stores = FakeHomeStores().apply { gate = CompletableDeferred() }
        val viewModel = newHomeViewModel(stores, scope)

        val result = viewModel.saveDisplayName("  Aron  ")

        assertThat(result).isEqualTo(DisplayNameResult.Accepted("Aron"))
        assertThat(viewModel.uiState.value.welcome.displayName).isEqualTo("Aron")
        assertThat(viewModel.uiState.value.welcome.cardVisible).isFalse()
        stores.gate!!.complete(Unit)
        assertThat(stores.nameWrites).containsExactly("Aron")
        assertThat(stores.storedName).isEqualTo("Aron")
    }

    @Test
    fun aRejectedNameIsNeitherWrittenNorShown() {
        val stores = FakeHomeStores(displayName = "Aron")
        val viewModel = newHomeViewModel(stores, scope)

        val result = viewModel.saveDisplayName("Aron\nR")

        assertThat(result).isInstanceOf<DisplayNameResult.Rejected>()
        assertThat((result as DisplayNameResult.Rejected).rejection).isEqualTo(DisplayNameRejection.LINE_BREAK)
        assertThat(stores.nameWrites).isEmpty()
        assertThat(viewModel.uiState.value.welcome.displayName).isEqualTo("Aron")
    }

    @Test
    fun unitSelectionsAreShownAtOnceAndWrittenThroughTheUnitStore() {
        val stores = FakeHomeStores().apply { gate = CompletableDeferred() }
        val viewModel = newHomeViewModel(stores, scope)

        viewModel.selectWeightUnit(WeightUnit.LB)

        assertThat(viewModel.uiState.value.welcome.weightUnit).isEqualTo(WeightUnit.LB)
        assertThat(viewModel.uiState.value.welcome.distanceUnit).isEqualTo(DistanceUnit.KM)
        assertThat(stores.storedWeightUnit).isEqualTo(WeightUnit.KG)
        assertThat(stores.storedDistanceUnit).isEqualTo(DistanceUnit.KM)
        stores.gate!!.complete(Unit)
        assertThat(stores.storedWeightUnit).isEqualTo(WeightUnit.LB)

        stores.gate = CompletableDeferred()
        viewModel.selectDistanceUnit(DistanceUnit.MI)

        assertThat(viewModel.uiState.value.welcome.weightUnit).isEqualTo(WeightUnit.LB)
        assertThat(viewModel.uiState.value.welcome.distanceUnit).isEqualTo(DistanceUnit.MI)
        assertThat(stores.storedWeightUnit).isEqualTo(WeightUnit.LB)
        assertThat(stores.storedDistanceUnit).isEqualTo(DistanceUnit.KM)
        stores.gate!!.complete(Unit)
        assertThat(stores.weightWrites).containsExactly(WeightUnit.LB)
        assertThat(stores.distanceWrites).containsExactly(DistanceUnit.MI)
        assertThat(stores.storedWeightUnit).isEqualTo(WeightUnit.LB)
        assertThat(stores.storedDistanceUnit).isEqualTo(DistanceUnit.MI)
    }

    @Test
    fun aFailedUnitWriteRestoresTheStoredUnit() {
        val stores = FakeHomeStores(weightUnit = WeightUnit.KG).apply { failure = IllegalStateException("io") }
        val viewModel = newHomeViewModel(stores, scope)

        viewModel.selectWeightUnit(WeightUnit.LB)

        assertThat(viewModel.uiState.value.welcome.weightUnit).isEqualTo(WeightUnit.KG)
    }

    @Test
    fun theSheetShowsTheStoredNameAndUnitsOfAnExistingUser() {
        val stores = FakeHomeStores(displayName = null, weightUnit = WeightUnit.LB, distanceUnit = DistanceUnit.MI)

        val welcome = newHomeViewModel(stores, scope).uiState.value.welcome

        assertThat(welcome.displayName).isNull()
        assertThat(welcome.weightUnit).isEqualTo(WeightUnit.LB)
        assertThat(welcome.distanceUnit).isEqualTo(DistanceUnit.MI)
    }

    @Test
    fun restoringTheSampleRowsLeavesTheWelcomeStateAlone() {
        val stores = FakeHomeStores()
        val viewModel = newHomeViewModel(stores, scope)
        viewModel.removeRow(
            viewModel.uiState.value.rows[0]
                .id,
        )

        viewModel.restoreRows()

        assertThat(viewModel.uiState.value.rows).isEqualTo(HomeUiState().rows)
        assertThat(viewModel.uiState.value.welcome.cardVisible).isTrue()
    }
}
