package dk.rohden.denz.exercises.ui

import androidx.lifecycle.SavedStateHandle
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.AlternateNamesError
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NamingHint
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import dk.rohden.denz.testing.MasterDataFixture.Companion.variationId
import dk.rohden.denz.testing.ViewModelHarness
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExerciseEditorViewModelTest {
    private val data = MasterDataFixture().apply { seed() }
    private val harness = ViewModelHarness(data)
    private var editors = 0

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun editor(savedState: SavedStateHandle = SavedStateHandle()): ExerciseEditorViewModel {
        val viewModel =
            harness.register(
                "editor-${editors++}",
                ExerciseEditorViewModel(
                    data.exerciseRepository,
                    data.variationRepository,
                    data.repository,
                    data.equipmentRepository,
                    data.optionRepository,
                    savedState,
                    data.ids,
                    Dispatchers.Default,
                    data.sharing,
                ),
            )
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private fun editorOf(slug: String) = editor(SavedStateHandle(mapOf("exerciseId" to exerciseId(slug))))

    private fun own() = data.storedExercises().filter { it.defaultKey == null }

    private fun row(slug: String) = checkNotNull(data.exerciseRow(exerciseId(slug)))

    private fun ExerciseEditorViewModel.await(condition: (ExerciseEditorUiState) -> Boolean) =
        harness.awaitTrue { condition(uiState.value) }

    private fun restored(savedState: SavedStateHandle) =
        SavedStateHandle(savedState.keys().associateWith { savedState.get<Any?>(it) })

    @Test
    fun aNewExerciseIsStoredAShortWhileAfterItsMovementIsValid() {
        val viewModel = editor()

        viewModel.changeMovement("Landmine Press")
        data.awaitWrites()
        assertThat(own()).isEmpty()
        assertThat(viewModel.uiState.value.name.full).isEqualTo("Landmine Press")
        harness.settle()

        val stored = own().single()
        assertThat(stored.movement).isEqualTo("Landmine Press")
        assertThat(stored.trackingType).isEqualTo("reps_weight")
        assertThat(stored.cooldownSeconds).isEqualTo(90.0)

        viewModel.changeMovement("Landmine Row")
        harness.settle()
        assertThat(own().map { it.movement }).containsExactly("Landmine Row")
    }

    @Test
    fun leavingStoresWhatWasTypedAndLeavingWithoutAMovementStoresNothing() {
        editor().variations.choose(variationId("incline"))
        editor().changeMovement("Landmine Press")

        harness.store.clear()
        data.awaitWrites()

        assertThat(own().map { it.movement }).containsExactly("Landmine Press")
    }

    @Test
    fun aRestoredProcessStoresTheDraftOnceWithWhatWasEntered() {
        val savedState = SavedStateHandle()
        val viewModel = editor(savedState)
        viewModel.variations.choose(variationId("incline"))
        viewModel.muscles.choose(defaultId("chest"), 0)
        viewModel.changeAlternateNames("Angled Press")
        viewModel.changeMovement("Landmine Press")

        editor(restored(savedState))
        data.awaitWrites()

        val stored = own().single()
        assertThat(stored.movement).isEqualTo("Landmine Press")
        assertThat(stored.variation1Id).isEqualTo(variationId("incline"))
        assertThat(stored.primaryMuscleId).isEqualTo(defaultId("chest"))
        assertThat(stored.alsoKnownAs).isEqualTo("Angled Press")

        // The first process is still there in the test; leaving it must not add another.
        harness.store.clear()
        data.awaitWrites()
        assertThat(own().size).isEqualTo(1)
    }

    @Test
    fun aThresholdSetBeforeTheExerciseIsStoredIsStoredWithIt() {
        val viewModel = editor()
        viewModel.options.add(equipmentId("barbell"))
        viewModel.options.showDetails(
            viewModel.uiState.value.options
                .single()
                .id,
        )
        viewModel.options.thresholds.setMinReps(8)

        viewModel.changeMovement("Landmine Press")
        harness.settle()

        val option = data.storedOptions().single { it.defaultKey == null }
        assertThat(option.pbMinReps).isEqualTo(8)
    }

    @Test
    fun aProcessRestoredAfterTheMovementWasStoredKeepsTheOneExercise() {
        val savedState = SavedStateHandle()
        editor(savedState).changeMovement("Landmine Press")
        harness.settle()

        val viewModel = editor(restored(savedState))
        viewModel.changeMovement("Landmine Row")
        harness.settle()

        assertThat(own().map { it.movement }).containsExactly("Landmine Row")
    }

    @Test
    fun anInitialMovementIsStoredAtOnce() {
        val viewModel = editor(SavedStateHandle(mapOf("initialMovement" to "Landmine Press")))
        data.awaitWrites()

        assertThat(viewModel.uiState.value.movement).isEqualTo("Landmine Press")
        assertThat(own().map { it.movement }).containsExactly("Landmine Press")
    }

    @Test
    fun anInvalidMovementShowsItsErrorAndIsNotStored() {
        val viewModel = editor()

        mapOf(
            "   " to NameError.EMPTY,
            "a".repeat(61) to NameError.TOO_LONG,
            "Two\nlines" to NameError.INVALID_CHARACTERS,
        ).forEach { (input, error) ->
            viewModel.changeMovement(input)
            harness.settle()

            assertThat(viewModel.uiState.value.movementError, name = input).isEqualTo(error)
            assertThat(own(), name = input).isEmpty()
        }
    }

    @Test
    fun aLikelyNamingMistakeIsStoredWithAHint() {
        val viewModel = editor()

        viewModel.changeMovement("Bench Press")
        harness.settle()

        assertThat(viewModel.uiState.value.hints)
            .containsExactly(NamingHint.KnownAs("Chest Press", "Bench Press"))
        assertThat(own().map { it.movement }).containsExactly("Bench Press")
    }

    @Test
    fun aPickedVariationNamesTheExerciseAndKeepsItsIdentity() {
        val viewModel = editorOf("chest_press")

        viewModel.variations.choose(variationId("decline"))

        assertThat(viewModel.uiState.value.name.full).isEqualTo("Decline Chest Press")
        data.awaitWrites()
        assertThat(row("chest_press").variation1Id).isEqualTo(variationId("decline"))
    }

    @Test
    fun thereAreAtMostTwoDifferentVariationsAndRemovingTheFirstShiftsTheSecondUp() {
        val viewModel = editor()
        viewModel.changeMovement("Row")
        harness.settle()
        val id = own().single().id

        viewModel.variations.choose(variationId("seated"))
        viewModel.variations.choose(variationId("seated"))
        viewModel.variations.choose(variationId("single_arm"))
        viewModel.variations.choose(variationId("paused"))
        data.awaitWrites()
        assertThat(viewModel.uiState.value.name.full).isEqualTo("Seated Single-Arm Row")
        assertThat(checkNotNull(data.exerciseRow(id)).variation2Id).isEqualTo(variationId("single_arm"))

        viewModel.variations.remove(variationId("seated"))
        data.awaitWrites()

        assertThat(viewModel.uiState.value.name.full).isEqualTo("Single-Arm Row")
        assertThat(checkNotNull(data.exerciseRow(id)).variation1Id).isEqualTo(variationId("single_arm"))
        assertThat(checkNotNull(data.exerciseRow(id)).variation2Id).isNull()
    }

    @Test
    fun anAddedVariationIsStoredPickedAndOfferedElsewhere() {
        val viewModel = editorOf("deadlift")

        viewModel.variations.addNew("Deficit")
        data.awaitWrites()

        viewModel.await { it.name.full == "Deficit Deadlift" }
        val added = checkNotNull(data.variationNamed("Deficit"))
        assertThat(row("deadlift").variation1Id).isEqualTo(added.id)
        assertThat(
            editorOf("back_squat")
                .uiState.value.variationChoices
                .map { it.label }
                .filter { it == "Deficit" },
        ).containsExactly("Deficit")
    }

    @Test
    fun archivedAndDeletedVariationsAreNotOfferedButAnArchivedOneStaysInTheName() {
        data.update(checkNotNull(data.variationNamed("Incline")).copy(archived = true))
        data.update(checkNotNull(data.variationNamed("Paused")).copy(deletedAt = MasterDataFixture.NOW))

        val state = editorOf("incline_chest_press").uiState.value

        assertThat(state.variationChoices.map { it.label }).doesNotContain("Incline")
        assertThat(state.variationChoices.map { it.label }).doesNotContain("Paused")
        assertThat(state.name.full).isEqualTo("Incline Chest Press")
    }

    @Test
    fun alternateNamesAreStoredAsTypedOnceEach() {
        val viewModel = editorOf("deadlift")

        viewModel.changeAlternateNames("Bench Press, , Flat Press, bench press")
        harness.settle()

        assertThat(row("deadlift").alsoKnownAs).isEqualTo("Bench Press, Flat Press")

        viewModel.changeAlternateNames("")
        harness.settle()
        assertThat(row("deadlift").alsoKnownAs).isNull()
    }

    @Test
    fun invalidAlternateNamesShowTheirErrorAndAreNotStored() {
        val viewModel = editorOf("chest_press")

        mapOf(
            "a, b, c, d, e, f" to AlternateNamesError.TOO_MANY,
            "a".repeat(61) to AlternateNamesError.NAME_TOO_LONG,
            listOf('a', 'b', 'c', 'd').joinToString(",") { it.toString().repeat(55) } to
                AlternateNamesError.TOTAL_TOO_LONG,
        ).forEach { (input, error) ->
            viewModel.changeAlternateNames(input)
            harness.settle()

            assertThat(viewModel.uiState.value.alternateNamesError, name = input).isEqualTo(error)
            assertThat(row("chest_press").alsoKnownAs, name = input).isEqualTo("Bench Press")
        }
    }

    @Test
    fun muscleRolesAreFilledInOrderAndRemovingOneShiftsTheLaterOnesUp() {
        val viewModel = editor()
        viewModel.changeMovement("Fly")
        harness.settle()
        val id = own().single().id

        // Secondary needs a primary.
        viewModel.muscles.choose(defaultId("triceps"), 1)
        assertThat(viewModel.uiState.value.muscles).isEmpty()

        viewModel.muscles.choose(defaultId("chest"), 0)
        viewModel.muscles.choose(defaultId("triceps"), 1)
        viewModel.muscles.choose(defaultId("front_delts"), 2)
        // Neither a fourth tag nor the same group twice.
        viewModel.muscles.choose(defaultId("biceps"), 3)
        viewModel.muscles.choose(defaultId("chest"), 2)
        data.awaitWrites()
        assertThat(
            viewModel.uiState.value.muscles
                .map { it.label },
        ).containsExactly("Chest", "Triceps", "Front delts")

        viewModel.muscles.remove(defaultId("chest"))
        data.awaitWrites()

        val stored = checkNotNull(data.exerciseRow(id))
        assertThat(stored.primaryMuscleId).isEqualTo(defaultId("triceps"))
        assertThat(stored.secondaryMuscleId).isEqualTo(defaultId("front_delts"))
        assertThat(stored.tertiaryMuscleId).isNull()
    }

    @Test
    fun aGroupAddedFromThePickerHasFortyEightHoursAndIsTagged() {
        val viewModel = editorOf("push_up")

        viewModel.muscles.addNew("Serratus", 0)
        data.awaitWrites()

        viewModel.await { it.muscles.firstOrNull()?.label == "Serratus" }
        val group = checkNotNull(data.storedNamed("Serratus"))
        assertThat(group.recoverySeconds).isEqualTo(48 * 3600.0)
        assertThat(row("push_up").primaryMuscleId).isEqualTo(group.id)
    }

    @Test
    fun anArchivedGroupStaysOnItsExerciseButIsNotOffered() {
        data.archive("Chest")

        val state = editorOf("chest_press").uiState.value

        assertThat(state.muscles.map { it.label }).containsExactly("Chest", "Triceps", "Front delts")
        assertThat(state.muscleChoices.map { it.label }).doesNotContain("Chest")
    }

    @Test
    fun anExerciseThatDoesNotExistIsReportedMissing() {
        assertThat(editor(SavedStateHandle(mapOf("exerciseId" to "gone"))).uiState.value.missing).isEqualTo(true)
    }

    private fun ownOptions() = data.storedOptions().filter { it.defaultKey == null }.sortedBy { it.position }

    @Test
    fun whatIsPickedForANewExerciseSurvivesProcessDeathAndIsStoredWithIt() {
        val savedState = SavedStateHandle()
        val viewModel = editor(savedState)
        viewModel.options.add(equipmentId("barbell"))
        viewModel.options.add(equipmentId("dumbbell"))
        viewModel.settings.setTrackingType(TrackingType.Known.WEIGHT_DISTANCE)
        viewModel.settings.setIcon(ExerciseIcon.KETTLEBELL)
        viewModel.settings.setCooldown(120)
        data.awaitWrites()
        assertThat(ownOptions()).isEmpty()

        val again = editor(restored(savedState))
        again.changeMovement("Landmine Carry")
        harness.settle()

        val stored = own().single()
        assertThat(stored.trackingType).isEqualTo("weight_distance")
        assertThat(stored.icon).isEqualTo("kettlebell")
        assertThat(stored.cooldownSeconds).isEqualTo(120.0)
        assertThat(ownOptions().map { it.convention }).containsExactly("total_incl_bar", "per_hand")
    }

    @Test
    fun anOptionRemovedBeforeTheExerciseIsStoredComesBackInItsPlaceWithUndo() {
        val viewModel = editor()
        viewModel.options.add(equipmentId("barbell"))
        viewModel.options.add(equipmentId("dumbbell"))
        val barbell =
            viewModel.uiState.value.options
                .first()
                .id

        viewModel.options.removals.remove(barbell)
        viewModel.changeMovement("Landmine Press")
        harness.settle()
        viewModel.options.removals.undo(checkNotNull(viewModel.uiState.value.undoPrompt).id)
        data.awaitWrites()

        assertThat(ownOptions().map { it.equipmentId })
            .containsExactly(equipmentId("barbell"), equipmentId("dumbbell"))
    }

    @Test
    fun aTypeAddedLaterGetsTheChangedDefaultAndOneLeftOutOfNamesIsStillOffered() {
        data.equipmentRepository.setDefaultConvention(equipmentId("kettlebell"), WeightConvention.Known.PER_HAND)
        data.equipmentRepository.setShowInName(equipmentId("treadmill"), false)
        data.awaitWrites()
        val viewModel = editor()

        viewModel.options.add(equipmentId("kettlebell"))

        assertThat(
            viewModel.uiState.value.options
                .single()
                .convention,
        ).isEqualTo(WeightConvention.Known.PER_HAND)
        assertThat(
            viewModel.uiState.value.equipmentChoices
                .map { it.id },
        ).contains(equipmentId("treadmill"))
    }

    @Test
    fun picksAreKeptWhenARestoredEditorClosesBeforeTheLibraryIsRead() {
        val savedState =
            SavedStateHandle(
                mapOf(
                    "newId" to "restored",
                    "movement" to "Landmine Press",
                    "movementUnstored" to true,
                    "variationIds" to arrayListOf(variationId("incline")),
                    "muscleIds" to arrayListOf(defaultId("chest")),
                    "options" to arrayListOf(DraftOption("own", equipmentId("barbell"), "total_incl_bar", 0)),
                ),
            )
        val viewModel =
            harness.register(
                "closed",
                ExerciseEditorViewModel(
                    data.exerciseRepository,
                    data.variationRepository,
                    data.repository,
                    data.equipmentRepository,
                    data.optionRepository,
                    savedState,
                    data.ids,
                    Dispatchers.Default,
                    data.sharing,
                ),
            )
        assertThat(viewModel.uiState.value.loaded).isFalse()

        harness.store.clear()
        data.awaitWrites()

        val stored = checkNotNull(data.exerciseRow("restored"))
        assertThat(stored.variation1Id).isEqualTo(variationId("incline"))
        assertThat(stored.primaryMuscleId).isEqualTo(defaultId("chest"))
        assertThat(data.storedOptions().filter { it.exerciseId == "restored" }.map { it.id }).containsExactly("own")
    }

    @Test
    fun anOverLongEquipmentNameIsCutInThePickerAndTheOptionSheetButNotStoredCut() {
        val long = "x".repeat(50)
        val shown = "x".repeat(40) + "…"
        data.update(checkNotNull(data.equipmentRow(equipmentId("barbell"))).copy(name = long))
        val viewModel = editorOf("chest_press")

        assertThat(
            viewModel.uiState.value.equipmentChoices
                .map { it.label },
        ).contains(shown)
        assertThat(
            viewModel.uiState.value.equipmentChoices
                .map { it.label },
        ).doesNotContain(long)
        viewModel.options.showDetails(optionId("chest_press", "barbell", "total_incl_bar"))
        assertThat(checkNotNull(viewModel.uiState.value.optionSheet).equipment).isEqualTo(shown)
        assertThat(checkNotNull(data.equipmentRow(equipmentId("barbell"))).name).isEqualTo(long)
    }
}
