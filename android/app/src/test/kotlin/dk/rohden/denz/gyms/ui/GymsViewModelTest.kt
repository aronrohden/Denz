package dk.rohden.denz.gyms.ui

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isFalse
import dk.rohden.denz.data.gym.GymOverview
import dk.rohden.denz.data.gym.GymOverviewSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class GymsViewModelTest {
    private val gyms = MutableStateFlow(emptyList<GymOverview>())
    private val locale = Locale.getDefault()

    @Before
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        Locale.setDefault(locale)
    }

    private fun viewModel() = GymsViewModel(GymOverviewSource { gyms })

    private fun gym(
        name: String,
        isDefault: Boolean = false,
        everythingAvailable: Boolean = true,
        availableTypes: Int = 0,
    ) = GymOverview(name, name, isDefault, everythingAvailable, availableTypes)

    private suspend fun ReceiveTurbine<GymsUiState>.awaitLoaded(): GymsUiState {
        var state = awaitItem()
        while (!state.loaded) state = awaitItem()
        return state
    }

    @Test
    fun theDefaultGymIsFirstAndTheOthersFollowInTheLanguagesOrder() =
        runTest {
            gyms.value = listOf(gym("zeta"), gym("Éclair"), gym("apple"), gym("Home", isDefault = true))

            viewModel().uiState.test {
                assertThat(awaitLoaded().rows.map { it.name }).containsExactly("Home", "apple", "Éclair", "zeta")
            }
        }

    @Test
    fun onlyAGymWithoutEverythingAvailableSaysHowManyTypesItHas() =
        runTest {
            gyms.value =
                listOf(
                    gym("Home", isDefault = true, everythingAvailable = false, availableTypes = 8),
                    gym("Central", availableTypes = 3),
                )

            viewModel().uiState.test {
                assertThat(awaitLoaded().rows.map { it.equipmentTypes }).containsExactly(8, null)
            }
        }

    @Test
    fun noGymsIsALoadedEmptyListAndAGymThatArrivesIsShown() =
        runTest {
            val viewModel = viewModel()
            assertThat(viewModel.uiState.value.loaded).isFalse()

            viewModel.uiState.test {
                assertThat(awaitLoaded().rows).isEmpty()

                gyms.value = listOf(gym("My gym", isDefault = true))

                assertThat(awaitItem().rows.map { it.name }).containsExactly("My gym")
            }
        }
}
