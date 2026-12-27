package dk.rohden.denz.exercises.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.containsAtLeast
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.containsNone
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.masterdata.NewEquipment
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.variationId
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.starterBundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ExercisesViewModelTest {
    private val data = MasterDataFixture().apply { seed(starterBundle()) }
    private val harness = ViewModelHarness(data)
    private val collectors = CoroutineScope(Dispatchers.Unconfined)
    private val viewModels = mutableListOf<ExercisesViewModel>()

    @After
    fun close() {
        collectors.cancel()
        // The list is prepared off the main dispatcher, which must have finished before that is replaced.
        val jobs = viewModels.map { it.viewModelScope.coroutineContext.job }
        harness.store.clear()
        harness.awaitTrue { jobs.all { it.isCompleted } }
        harness.close()
        data.close()
    }

    private fun viewModel(savedState: SavedStateHandle = SavedStateHandle()): ExercisesViewModel {
        val viewModel =
            harness.register(
                "list ${viewModels.size}",
                ExercisesViewModel(
                    data.exerciseRepository,
                    data.exerciseRepository,
                    savedState,
                    data.sharing,
                    data.defaultContent,
                ),
            )
        viewModels += viewModel
        collectors.launch { viewModel.uiState.collect {} }
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private fun ExercisesViewModel.names() = uiState.value.rows.map { it.name.full }

    private fun ExercisesViewModel.search(query: String): List<String> {
        onQueryChange(query)
        harness.awaitTrue { uiState.value.query == query }
        return names()
    }

    private fun ExercisesViewModel.filter(filters: ExerciseFilters): List<String> {
        onFiltersChange(filters)
        harness.awaitTrue { uiState.value.filters == filters }
        return names()
    }

    private fun addArchivedExercise() {
        data.update(checkNotNull(data.exerciseRow(exerciseId("crunch"))).copy(archived = true))
    }

    @Test
    fun theStarterSetIsListedOnceByMovementThenVariation() {
        val viewModel = viewModel()

        assertThat(viewModel.names()).containsExactly(
            "Back Squat",
            "Biceps Curl",
            "Calf Raise",
            "Chest Press",
            "Incline Chest Press",
            "Crunch",
            "Deadlift",
            "Farmer's Carry",
            "Goblet Squat",
            "Lat Pulldown",
            "Overhead Press",
            "Plank",
            "Pull-Up",
            "Push-Up",
            "Rowing",
            "Running",
            "Triceps Pushdown",
            "Walking",
        )
    }

    @Test
    fun variationsOfAMovementStayTogetherWithoutAVariationFirst() {
        data.update(
            checkNotNull(data.exerciseRow(exerciseId("deadlift")))
                .copy(movement = "Chest Press", variation1Id = variationId("decline")),
        )

        val names = viewModel().names()

        val first = names.indexOf("Chest Press")
        assertThat(names.subList(first, first + 4))
            .containsExactly("Chest Press", "Decline Chest Press", "Incline Chest Press", "Crunch")
    }

    @Test
    fun aRowHasItsIconMusclesInRoleOrderAndEquipmentOnce() {
        val viewModel = viewModel()

        val pullUp =
            viewModel.uiState.value.rows
                .single { it.id == exerciseId("pull_up") }
        assertThat(pullUp.muscles).containsExactly("Lats", "Biceps", "Upper back")
        assertThat(pullUp.equipment).containsExactly("Bodyweight", "Machine", "Resistance Band")
        assertThat(pullUp.incomplete).isFalse()
        assertThat(pullUp.unsupported).isFalse()
    }

    @Test
    fun aRenamedPartShowsInTheList() {
        val viewModel = viewModel()

        data.equipmentRepository.saveName(equipmentId("dumbbell"), "DB", NewEquipment())
        data.awaitWrites()

        harness.awaitTrue {
            "DB" in
                viewModel.uiState.value.rows
                    .single { it.id == exerciseId("incline_chest_press") }
                    .equipment
        }
    }

    @Test
    fun typingListsEveryExerciseWithTheWordInAnyPartIgnoringCase() {
        val viewModel = viewModel()

        assertThat(viewModel.search("CHEST")).containsExactly("Chest Press", "Incline Chest Press")
    }

    @Test
    fun wordsFromDifferentPartsMatchInAnyOrder() {
        val viewModel = viewModel()

        val names = viewModel.search("dumb incline")

        assertThat(names).containsExactly("Incline Chest Press")
    }

    @Test
    fun anAlternateNameIsShownWhenAWordIsOnlyFoundThere() {
        val viewModel = viewModel()

        assertThat(viewModel.search("bench")).containsExactly("Chest Press", "Incline Chest Press")
        assertThat(
            viewModel.uiState.value.rows
                .map { it.alsoKnownAs },
        ).containsExactly("Bench Press", "Bench Press")
        assertThat(viewModel.search("incline bench")).containsExactly("Incline Chest Press")
        assertThat(
            viewModel.uiState.value.rows
                .single()
                .alsoKnownAs,
        ).isEqualTo("Bench Press")
        viewModel.search("chest")
        assertThat(
            viewModel.uiState.value.rows
                .first()
                .alsoKnownAs,
        ).isNull()
    }

    @Test
    fun hyphensAndAccentsDoNotMatter() {
        data.update(checkNotNull(data.exerciseRow(exerciseId("plank"))).copy(movement = "Développé couché"))
        val viewModel = viewModel()

        listOf("pullup", "pull up", "pull-up").forEach {
            assertThat(viewModel.search(it), name = it).containsExactly("Pull-Up")
        }
        assertThat(viewModel.search("developpe")).containsExactly("Développé couché")
    }

    @Test
    fun theSearchTextIsCappedAndClearingItShowsEverything() {
        val viewModel = viewModel()

        viewModel.onQueryChange("z".repeat(150))
        harness.awaitTrue { viewModel.uiState.value.query == "z".repeat(100) }
        assertThat(viewModel.uiState.value.noMatches).isTrue()

        viewModel.search("")
        assertThat(viewModel.uiState.value.rows.size).isEqualTo(18)
        assertThat(viewModel.uiState.value.noMatches).isFalse()
    }

    @Test
    fun theMuscleFilterMatchesAnyRole() {
        val viewModel = viewModel()

        val names = viewModel.filter(ExerciseFilters(muscleIds = setOf(defaultId("triceps"))))

        // Secondary of Chest Press, tertiary of Incline Chest Press, primary of Triceps Pushdown.
        assertThat(names).containsAtLeast("Chest Press", "Incline Chest Press", "Triceps Pushdown")
        assertThat(names).containsNone("Biceps Curl", "Back Squat")
    }

    @Test
    fun severalChoicesOfAKindWidenTheList() {
        val viewModel = viewModel()

        val names = viewModel.filter(ExerciseFilters(muscleIds = setOf(defaultId("neck"), defaultId("calves"))))

        assertThat(names).containsExactly("Calf Raise", "Running", "Walking")
    }

    @Test
    fun filtersAndSearchNarrowTogether() {
        // Each is left out by one of the three: no dumbbell, no "press", no chest (Overhead Press).
        data.addChestExercise("barbell-press", "Floor Press")
        data.addChestExercise("dumbbell-fly", "Fly", equipment = "dumbbell")
        val viewModel = viewModel()

        viewModel.search("press")
        val names =
            viewModel.filter(
                ExerciseFilters(muscleIds = setOf(defaultId("chest")), equipmentIds = setOf(equipmentId("dumbbell"))),
            )

        assertThat(names).containsExactly("Chest Press", "Incline Chest Press")
        assertThat(names).containsNone("Floor Press", "Fly", "Overhead Press")
    }

    @Test
    fun theVariationFilterKeepsOnlyExercisesWithAChosenVariation() {
        val viewModel = viewModel()

        val names = viewModel.filter(ExerciseFilters(variationIds = setOf(variationId("incline"))))

        assertThat(names).containsExactly("Incline Chest Press")
    }

    @Test
    fun archivedExercisesAreListedOnlyWithShowArchived() {
        addArchivedExercise()
        val viewModel = viewModel()
        assertThat(viewModel.names()).doesNotContain("Crunch")

        val names = viewModel.filter(ExerciseFilters(showArchived = true))

        assertThat(names).containsAtLeast("Crunch", "Plank")
        assertThat(
            viewModel.uiState.value.rows
                .single { it.name.full == "Crunch" }
                .archived,
        ).isTrue()
    }

    @Test
    fun filterChoicesAreTheLiveItemsByName() {
        data.archive("Neck")
        val viewModel = viewModel()

        val state = viewModel.uiState.value
        val muscles = state.muscleChoices.map { it.label }
        assertThat(muscles).isEqualTo(muscles.sorted())
        assertThat(muscles).doesNotContain("Neck")
        assertThat(state.variationChoices.size).isEqualTo(12)
        assertThat(state.equipmentChoices.map { it.label }).containsExactlyInAnyOrder(
            "Barbell",
            "Bodyweight",
            "Cable",
            "Dumbbell",
            "EZ Bar",
            "Kettlebell",
            "Machine",
            "Resistance Band",
            "Rowing Machine",
            "Smith Machine",
            "Trap Bar",
            "Treadmill",
        )
    }

    @Test
    fun aChoiceThatIsNoLongerOfferedDoesNotHideTheList() {
        val viewModel = viewModel()

        viewModel.onFiltersChange(ExerciseFilters(muscleIds = setOf("gone")))
        harness.awaitTrue { viewModel.uiState.value.rows.size == 18 && !viewModel.uiState.value.filters.active }

        assertThat(viewModel.uiState.value.noMatches).isFalse()
    }

    @Test
    fun searchTextAndFiltersSurviveProcessDeath() {
        val savedState = SavedStateHandle()
        val first = viewModel(savedState)
        first.search("press")
        val filters = ExerciseFilters(equipmentIds = setOf(equipmentId("dumbbell")), showArchived = true)
        first.filter(filters)
        val restored = SavedStateHandle(savedState.keys().associateWith { savedState.get<Any?>(it) })

        val second = viewModel(restored)

        assertThat(second.uiState.value.query).isEqualTo("press")
        assertThat(second.uiState.value.filters).isEqualTo(filters)
        assertThat(second.names()).containsExactly("Chest Press", "Incline Chest Press", "Overhead Press")
    }

    @Test
    fun anEmptyLibraryIsNotAFailedSearch() {
        data.storedExercises().forEach { data.deleteExercise(it.id) }

        val viewModel = viewModel()

        assertThat(viewModel.uiState.value.rows).isEmpty()
        assertThat(viewModel.uiState.value.noMatches).isFalse()
    }
}
