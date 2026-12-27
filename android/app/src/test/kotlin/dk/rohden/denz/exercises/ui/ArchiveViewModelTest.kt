package dk.rohden.denz.exercises.ui

import androidx.lifecycle.SavedStateHandle
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.domain.exercise.WeightConvention.Known
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.variationId
import dk.rohden.denz.testing.ViewModelHarness
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val OWN = "landmine"

@RunWith(RobolectricTestRunner::class)
class ArchiveViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private var viewModels = 0

    @Before
    fun seed() {
        data.seed()
        data.exerciseRepository.saveMovement(
            OWN,
            "Landmine Press",
            NewExercise(
                muscleIds = listOf(defaultId("neck")),
                options = listOf(NewOption("bar", equipmentId("barbell"), Known.TOTAL_INCL_BAR, 0)),
            ),
        )
        data.awaitWrites()
    }

    @After
    fun close() {
        scope.cancel()
        harness.close()
        data.close()
    }

    private val scope = CoroutineScope(Dispatchers.Unconfined)

    // The lists only produce their state while it is collected.
    private fun <T> collect(state: StateFlow<T>) {
        scope.launch { state.collect() }
    }

    private fun groups(savedState: SavedStateHandle = SavedStateHandle()): MuscleGroupsViewModel {
        val viewModel =
            harness.register("list ${viewModels++}", MuscleGroupsViewModel(data.repository, savedState))
        collect(viewModel.uiState)
        harness.awaitTrue {
            viewModel.uiState.value.groups
                .isNotEmpty()
        }
        return viewModel
    }

    private fun editor(id: String): ExerciseEditorViewModel {
        val viewModel =
            harness.register(
                "editor ${viewModels++}",
                ExerciseEditorViewModel(
                    data.exerciseRepository,
                    data.variationRepository,
                    data.repository,
                    data.equipmentRepository,
                    data.optionRepository,
                    SavedStateHandle(mapOf("exerciseId" to id)),
                    data.ids,
                    Dispatchers.Default,
                    data.sharing,
                ),
            )
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private fun exercises(): ExercisesViewModel {
        val viewModel =
            harness.register(
                "exercises ${viewModels++}",
                ExercisesViewModel(
                    data.exerciseRepository,
                    data.exerciseRepository,
                    SavedStateHandle(),
                    data.sharing,
                    data.defaultContent,
                ),
            )
        collect(viewModel.uiState)
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    @Test
    fun anArchivedGroupIsOfferedAgainAfterItIsRestored() {
        val list = groups()
        val neck = defaultId("neck")

        list.actions.callbacks.onArchive(neck, "Neck")
        data.awaitWrites()

        val editing = editor(OWN)
        assertThat(
            editing.uiState.value.muscleChoices
                .map { it.label },
        ).doesNotContain("Neck")
        assertThat(
            editing.uiState.value.muscles
                .map { it.label },
        ).containsExactly("Neck")

        list.actions.callbacks.onRestore(neck)
        data.awaitWrites()
        harness.awaitTrue {
            editing.uiState.value.muscleChoices
                .any { it.label == "Neck" }
        }

        assertThat(checkNotNull(data.row(neck)).archived).isFalse()
    }

    @Test
    fun anArchivedTypeAndVariationAreNotOfferedUntilRestoredButStayOnTheirExercises() {
        val barbell = equipmentId("barbell")
        val incline = variationId("incline")
        data.equipmentRepository.items.setArchived(barbell, true)
        data.variationRepository.items.setArchived(incline, true)
        data.awaitWrites()
        val editing = editor(exerciseId("incline_chest_press"))

        assertThat(
            editing.uiState.value.equipmentChoices
                .map { it.label },
        ).doesNotContain("Barbell")
        assertThat(
            editing.uiState.value.variationChoices
                .map { it.label },
        ).doesNotContain("Incline")
        assertThat(
            editing.uiState.value.options
                .map { it.equipment },
        ).contains("Barbell")
        assertThat(editing.uiState.value.name.full).isEqualTo("Incline Chest Press")

        data.equipmentRepository.items.setArchived(barbell, false)
        data.variationRepository.items.setArchived(incline, false)
        data.awaitWrites()
        harness.awaitTrue {
            editing.uiState.value.equipmentChoices
                .any { it.label == "Barbell" } &&
                editing.uiState.value.variationChoices
                    .any { it.label == "Incline" }
        }
    }

    @Test
    fun aRefusedDeleteOffersToArchiveInstead() {
        val list = groups()
        val neck = defaultId("neck")
        val shown = list.uiState.value.groups.size

        list.actions.callbacks.onDelete(neck, "Neck")
        harness.awaitTrue {
            list.uiState.value.list.prompts.refused != null
        }

        assertThat(checkNotNull(data.row(neck)).deletedAt).isNull()
        val refused =
            checkNotNull(
                list.uiState.value.list.prompts.refused,
            )
        assertThat(refused.message).isEqualTo(R.string.item_delete_refused)
        assertThat(refused.action).isEqualTo(R.string.action_archive)
        assertThat(list.uiState.value.groups.size).isEqualTo(shown)

        list.actions.callbacks.onArchiveInstead(refused.id)
        data.awaitWrites()

        assertThat(checkNotNull(data.row(neck)).archived).isTrue()
    }

    @Test
    fun showingArchivedItemsSurvivesProcessDeath() {
        data.repository.items.setArchived(defaultId("neck"), true)
        data.awaitWrites()
        val savedState = SavedStateHandle()
        val list = groups(savedState)
        list.actions.callbacks.onShowArchivedChange(true)
        harness.awaitTrue {
            list.uiState.value.groups
                .any { it.name == "Neck" }
        }

        val restored = groups(savedState)
        harness.awaitTrue { restored.uiState.value.list.showArchived }

        assertThat(
            restored.uiState.value.groups
                .map { it.name },
        ).contains("Neck")
    }

    @Test
    fun aRefusedExerciseDeleteOffersToArchiveInstead() {
        val viewModel = exercises()
        data.references.exercises.value = setOf(OWN)

        viewModel.callbacks.onDelete(OWN, "Landmine Press")
        harness.awaitTrue { viewModel.uiState.value.prompts.refused != null }

        assertThat(checkNotNull(data.exerciseRow(OWN)).deletedAt).isNull()

        viewModel.callbacks.onArchiveInstead(checkNotNull(viewModel.uiState.value.prompts.refused).id)
        data.awaitWrites()

        assertThat(checkNotNull(data.exerciseRow(OWN)).archived).isTrue()
        harness.awaitTrue { viewModel.uiState.value.prompts.undo != null }
    }

    @Test
    fun theOpenMenuFollowsWhetherTheExerciseIsReferredTo() {
        val viewModel = exercises()

        viewModel.openActions(OWN)
        harness.awaitTrue { viewModel.uiState.value.actionsFor != null }
        assertThat(viewModel.uiState.value.actionsFor).isEqualTo(ActionsTarget(OWN, canDelete = true))

        data.references.exercises.value = setOf(OWN)
        harness.awaitTrue {
            viewModel.uiState.value.actionsFor
                ?.canDelete == false
        }

        viewModel.closeActions()
        harness.awaitTrue { viewModel.uiState.value.actionsFor == null }
    }

    @Test
    fun removingAnOptionThatALogRefersToKeepsItAndOffersToArchiveIt() {
        val viewModel = editor(OWN)
        data.references.options.value = setOf("bar")

        viewModel.removeOption("bar")
        harness.awaitTrue { viewModel.uiState.value.refusedPrompt != null }

        assertThat(
            viewModel.uiState.value.options
                .map { it.id },
        ).containsExactly("bar")
        assertThat(
            viewModel.uiState.value.options
                .single()
                .locked,
        ).isTrue()
        assertThat(viewModel.uiState.value.undoPrompt).isNull()
        assertThat(checkNotNull(data.optionRow("bar")).deletedAt).isNull()

        viewModel.options.removals.archiveInstead(checkNotNull(viewModel.uiState.value.refusedPrompt).id)
        data.awaitWrites()

        assertThat(checkNotNull(data.optionRow("bar")).archived).isTrue()
    }

    @Test
    fun addingAnArchivedPairAgainBringsTheSameOptionBack() {
        val viewModel = editor(OWN)

        viewModel.options.removals.archive("bar")
        data.awaitWrites()
        harness.awaitTrue {
            viewModel.uiState.value.options
                .isEmpty()
        }
        assertThat(viewModel.uiState.value.undoPrompt).isNotNull()

        viewModel.options.add(equipmentId("barbell"))
        data.awaitWrites()

        assertThat(
            viewModel.uiState.value.options
                .map { it.id },
        ).containsExactly("bar")
        assertThat(checkNotNull(data.optionRow("bar")).archived).isFalse()
        assertThat(data.storedOptions().filter { it.exerciseId == OWN }.map { it.id }).containsExactly("bar")
    }

    @Test
    fun anOptionIsNotChangedIntoThePairOfAnArchivedOne() {
        data.optionRepository.add(OWN, NewOption("single", equipmentId("barbell"), Known.SINGLE, 1))
        data.optionRepository.archive("single")
        data.awaitWrites()
        val viewModel = editor(OWN)

        viewModel.options.showDetails("bar")
        viewModel.options.chooseConvention(Known.SINGLE)
        data.awaitWrites()

        assertThat(
            checkNotNull(viewModel.uiState.value.optionSheet).archivedDuplicate,
        ).isTrue()
        assertThat(checkNotNull(data.optionRow("bar")).convention).isEqualTo(Known.TOTAL_INCL_BAR.code)
    }
}
