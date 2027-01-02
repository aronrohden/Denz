package dk.rohden.denz.progress.ui

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.progress.TrainedHistory
import dk.rohden.denz.designsystem.SelectOption
import dk.rohden.denz.testing.allExercisesViewModel
import dk.rohden.denz.testing.barbellPress
import dk.rohden.denz.testing.history
import dk.rohden.denz.testing.inclinePress
import dk.rohden.denz.testing.squat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AllExercisesViewModelTest {
    private val data = MutableStateFlow<TrainedHistory?>(history())

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun observed(
        saved: SavedStateHandle = SavedStateHandle(),
        block: suspend ReceiveTurbine<AllExercisesUiState>.(AllExercisesViewModel) -> Unit,
    ) = runTest {
        val viewModel = allExercisesViewModel(data.filterNotNull(), saved)
        viewModel.uiState.test {
            block(viewModel)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun AllExercisesUiState.keys() = rows.map { it.key }

    @Test
    fun searchFindsAlternateNamesAndWordsInAnyOrder() =
        observed { viewModel ->
            assertThat(awaitItem().keys()).containsExactly(barbellPress.key, inclinePress.key, squat.key)

            viewModel.onQueryChange("bench")
            val bench = awaitItem()
            assertThat(bench.keys()).containsExactly(barbellPress.key, inclinePress.key)
            assertThat(bench.rows.map { it.alsoKnownAs }).containsExactly("Bench Press", "Bench Press")

            viewModel.onQueryChange("dumbbell incline")
            assertThat(awaitItem().keys()).containsExactly(inclinePress.key)
        }

    @Test
    fun filtersByMuscleGroupInAnyRoleAndByEquipment() =
        observed { viewModel ->
            val first = awaitItem()
            assertThat(first.muscleChoices.map(SelectOption::label)).containsExactly("Chest", "Quads", "Triceps")
            assertThat(first.equipmentChoices.map(SelectOption::label)).containsExactly("Barbell", "Dumbbell")

            viewModel.onFiltersChange(HistoryFilters(muscleIds = setOf("triceps")))
            assertThat(awaitItem().keys()).containsExactly(barbellPress.key)

            viewModel.onFiltersChange(HistoryFilters(muscleIds = setOf("triceps", "quads")))
            assertThat(awaitItem().keys()).containsExactly(barbellPress.key, squat.key)

            viewModel.onFiltersChange(HistoryFilters(muscleIds = setOf("chest"), equipmentIds = setOf("dumbbell")))
            assertThat(expectMostRecentItem().keys()).containsExactly(inclinePress.key)
        }

    @Test
    fun nothingFoundIsToldApartFromNoHistory() =
        observed { viewModel ->
            awaitItem()
            viewModel.onQueryChange("zzz")
            val none = awaitItem()
            assertThat(none.noMatches).isTrue()
            assertThat(none.noHistory).isFalse()

            viewModel.onQueryChange("")
            assertThat(awaitItem().noMatches).isFalse()

            data.value = history(*emptyArray())
            val empty = awaitItem()
            assertThat(empty.noHistory).isTrue()
            assertThat(empty.noMatches).isFalse()
        }

    @Test
    fun olderWorkoutsOnlyAddRowsBelowAndNothingIsSaidToBeMissingBeforeThat() {
        data.value = history(barbellPress, complete = false)
        observed { viewModel ->
            assertThat(awaitItem().keys()).containsExactly(barbellPress.key)
            viewModel.onQueryChange("squat")
            val searching = awaitItem()
            assertThat(searching.rows).isEmpty()
            assertThat(searching.noMatches).isFalse()
            viewModel.onQueryChange("")
            awaitItem()

            data.value = history()

            assertThat(awaitItem().keys()).containsExactly(barbellPress.key, inclinePress.key, squat.key)
        }
    }

    @Test
    fun theSearchFiltersAndSelectionAreKeptInTheSavedState() {
        val saved = SavedStateHandle()
        observed(saved) { viewModel ->
            awaitItem()
            viewModel.onQueryChange("press")
            awaitItem()
            viewModel.onFiltersChange(HistoryFilters(equipmentIds = setOf("barbell")))
            awaitItem()
            viewModel.select(barbellPress.key)
            awaitItem()
        }
        observed(saved) { viewModel ->
            val restored = awaitItem()
            assertThat(restored.query).isEqualTo("press")
            assertThat(restored.filters).isEqualTo(HistoryFilters(equipmentIds = setOf("barbell")))
            assertThat(restored.selected).isEqualTo(barbellPress.key)

            viewModel.select(null)
            assertThat(awaitItem().selected).isNull()
        }
    }
}
