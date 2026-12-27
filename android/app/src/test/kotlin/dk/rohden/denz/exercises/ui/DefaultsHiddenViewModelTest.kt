package dk.rohden.denz.exercises.ui

import androidx.lifecycle.SavedStateHandle
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.domain.exercise.WeightConvention.Known.TOTAL_INCL_BAR
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.ViewModelHarness
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The list and the picker while the user hides the default exercises. */
@RunWith(RobolectricTestRunner::class)
class DefaultsHiddenViewModelTest {
    private val data = MasterDataFixture().apply { seed() }
    private val collectors = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var harness: ViewModelHarness

    @Before
    fun open() {
        harness = ViewModelHarness(data)
        data.exerciseRepository.saveMovement(
            "landmine",
            "Landmine Press",
            NewExercise(options = listOf(NewOption("option", equipmentId("barbell"), TOTAL_INCL_BAR, 0))),
        )
        data.defaultContent.setShowDefaultExercises(false)
        data.awaitWrites()
    }

    @After
    fun close() {
        collectors.cancel()
        harness.close()
        data.close()
    }

    @Test
    fun theListAndItsSearchLeaveTheDefaultsOutUntilTheyAreShown() {
        val viewModel =
            harness.register(
                "list",
                ExercisesViewModel(
                    data.exerciseRepository,
                    data.exerciseRepository,
                    SavedStateHandle(),
                    data.sharing,
                    data.defaultContent,
                ),
            )
        collectors.launch { viewModel.uiState.collect() }
        harness.awaitTrue { viewModel.uiState.value.loaded }

        assertThat(
            viewModel.uiState.value.rows
                .map { it.id },
        ).containsExactly("landmine")
        assertThat(viewModel.uiState.value.defaultsHidden).isTrue()
        assertThat(
            viewModel.uiState.value.equipmentChoices
                .map { it.label },
        ).containsExactly("Barbell")

        viewModel.onQueryChange("squat")
        harness.awaitTrue { viewModel.uiState.value.noMatches }
        viewModel.onQueryChange("")
        viewModel.showDefaultExercises()

        harness.awaitTrue { viewModel.uiState.value.rows.size > 1 }
        assertThat(viewModel.uiState.value.defaultsHidden).isFalse()
    }

    @Test
    fun thePickerLeavesTheDefaultsOut() {
        val viewModel =
            harness.register(
                "picker",
                ExercisePickerViewModel(
                    data.exerciseRepository,
                    data.queue,
                    SavedStateHandle(),
                    Dispatchers.Default,
                    data.defaultContent,
                ),
            )
        collectors.launch { viewModel.uiState.collect() }
        harness.awaitTrue { viewModel.uiState.value.loaded }

        assertThat(
            viewModel.uiState.value.rows
                .map { it.id },
        ).containsExactly("landmine")
        assertThat(
            viewModel.uiState.value.equipmentChoices
                .map { it.label },
        ).containsExactly("Barbell")
    }
}
