package dk.rohden.denz.exercises.ui

import android.os.Looper
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.ExercisePicker
import dk.rohden.denz.navigation.exerciseEditorDestination
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import dk.rohden.denz.testing.exerciseEditorViewModel
import dk.rohden.denz.testing.starterBundle
import dk.rohden.denz.testing.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

private const val DEBOUNCE_MILLIS = 300L
private const val TIMEOUT_MILLIS = 10_000L

/** A screen that only opens the picker, as the screens of later features will. */
@Serializable
internal data object PickerHostRoute

/** The picker needs neither a network nor a signed-in user: it is shown over the stored library alone. */
@RunWith(RobolectricTestRunner::class)
class ExercisePickerTest {
    @get:Rule(order = 1)
    val rule = createComposeRule()

    @get:Rule(order = 0)
    val data = MasterDataFixture()
    private val picked = mutableListOf<ExerciseChoice>()
    private var dismissed = 0

    @Before
    fun seed() = data.seed(starterBundle())

    private fun openPicker() {
        rule.setContent {
            val controller = rememberNavController()
            DenzTheme {
                NavHost(controller, startDestination = PickerHostRoute) {
                    composable<PickerHostRoute> { entry ->
                        var open by rememberSaveable { mutableStateOf(false) }
                        Button(onClick = { open = true }) { Text("Pick") }
                        if (open) {
                            ExercisePicker(
                                navController = controller,
                                opener = entry,
                                viewModelProvider = {
                                    viewModel {
                                        ExercisePickerViewModel(
                                            data.exerciseRepository,
                                            data.queue,
                                            createSavedStateHandle(),
                                            Dispatchers.Default,
                                            data.defaultContent,
                                        )
                                    }
                                },
                                onPick = {
                                    picked += it
                                    open = false
                                },
                                onDismiss = {
                                    dismissed++
                                    open = false
                                },
                            )
                        }
                    }
                    exerciseEditorDestination(controller) { exerciseEditorViewModel(data) }
                }
            }
        }
        rule.onNodeWithText("Pick").performSemanticsAction(SemanticsActions.OnClick)
        await(row("Barbell Back Squat"))
    }

    private fun row(name: String) = hasContentDescription(name)

    private fun await(matcher: SemanticsMatcher) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun awaitGone(matcher: SemanticsMatcher) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }

    private fun field(label: Int) = hasSetTextAction() and hasText(string(label))

    private fun search(text: String) = rule.onNode(field(R.string.exercise_search_label)).performTextReplacement(text)

    private fun click(matcher: SemanticsMatcher) {
        rule.onNode(matcher).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun createExercise(movement: String) {
        search(movement)
        click(hasText(string(R.string.exercise_new)))
        await(field(R.string.exercise_movement) and hasText(movement))
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DEBOUNCE_MILLIS))
        data.awaitWrites()
    }

    private fun addEquipment(name: String) {
        rule
            .onNodeWithText(string(R.string.equipment_add))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.onNode(field(R.string.exercise_equipment_search)).performTextReplacement(name)
        val matches = rule.onAllNodes(hasText(name) and !hasSetTextAction())
        matches[matches.fetchSemanticsNodes().lastIndex].performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        data.awaitWrites()
    }

    private fun closeEditor() {
        rule
            .onNodeWithContentDescription(string(R.string.action_navigate_up))
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun own() = data.storedExercises().filter { it.defaultKey == null }

    private fun ownOptionId(equipment: String) =
        data.storedOptions().single { it.defaultKey == null && it.equipmentId == equipmentId(equipment) }.id

    @Test
    fun aChosenRowGivesTheExerciseAndItsEquipment() {
        openPicker()

        search("bench")
        await(row("Dumbbell Chest Press"))
        click(row("Dumbbell Chest Press"))

        assertThat(picked).containsExactly(
            ExerciseChoice(exerciseId("chest_press"), optionId("chest_press", "dumbbell", "per_hand")),
        )
        rule.onNodeWithText(string(R.string.exercise_picker_title)).assertDoesNotExist()
    }

    @Test
    fun anotherResultIsReadFromItsStart() {
        openPicker()
        search("pull-up")
        awaitGone(row("Barbell Back Squat"))

        search("")

        await(row("Barbell Back Squat"))
        rule.onNode(row("Barbell Back Squat")).assertIsDisplayed()
    }

    @Test
    fun eachOptionIsItsOwnRowAndSearchCoversOnlyThatEquipment() {
        openPicker()

        search("chest press")
        await(row("Barbell Chest Press"))
        rule.onNode(row("Dumbbell Chest Press")).assertExists()

        search("dumb incline")
        await(row("Incline Dumbbell Chest Press"))
        awaitGone(row("Barbell Chest Press"))
        rule.onNode(row("Incline Barbell Chest Press")).assertDoesNotExist()
    }

    @Test
    fun rowsAreSortedAsTheExercisesTabAndThenByTheOptionOrder() {
        val library = runBlocking(Dispatchers.IO) { data.exerciseRepository.observe().first() }
        val rows = indexLibrary(library, perOption = true).matching("", ExerciseFilters()).rows
        val tab = indexLibrary(library).matching("", ExerciseFilters()).rows

        assertThat(rows.map { it.id }.distinct()).isEqualTo(tab.filterNot { it.incomplete }.map { it.id })
        assertThat(rows.filter { it.id == exerciseId("chest_press") }.map { it.optionId })
            .isEqualTo(
                library.exercises
                    .single { it.id == exerciseId("chest_press") }
                    .options
                    .sortedBy { it.position }
                    .map { it.id },
            )
    }

    @Test
    fun theEquipmentFilterCoversOnlyTheRowsEquipment() {
        openPicker()

        rule.onNodeWithText(string(R.string.exercise_filter_archived)).assertDoesNotExist()
        click(hasText(string(R.string.exercise_filter_equipment)))
        click(hasText("Dumbbell") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
        val dismiss = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
        dismiss[dismiss.fetchSemanticsNodes().lastIndex].performSemanticsAction(SemanticsActions.Dismiss)
        search("chest press")

        await(row("Dumbbell Chest Press"))
        awaitGone(row("Barbell Chest Press"))
    }

    @Test
    fun archivedAndIncompleteExercisesAreNotOffered() {
        data.update(checkNotNull(data.exerciseRow(exerciseId("chest_press"))).copy(archived = true))
        data.exerciseRepository.saveMovement("landmine", "Landmine Press", NewExercise())
        data.awaitWrites()
        openPicker()

        search("chest press")
        await(row("Incline Barbell Chest Press"))
        rule.onNode(row("Barbell Chest Press")).assertDoesNotExist()
        rule.onNode(row("Dumbbell Chest Press")).assertDoesNotExist()
        rule.onNode(row("Landmine Press")).assertDoesNotExist()
        search("landmine")

        await(hasText(string(R.string.exercise_no_matches)))
    }

    @Test
    fun aNewExerciseWithOneOptionIsTheChoiceWhenItsEditorCloses() {
        openPicker()
        createExercise("Landmine Press")
        addEquipment("Barbell")

        closeEditor()
        // Waiting for idle runs the main looper, where the choice arrives from a background thread.
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.waitForIdle()
            picked.isNotEmpty()
        }

        assertThat(picked).containsExactly(ExerciseChoice(own().single().id, ownOptionId("barbell")))
        assertThat(own().single().movement).isEqualTo("Landmine Press")
    }

    @Test
    fun aNewExerciseWithSeveralOptionsIsListedToChooseFrom() {
        openPicker()
        createExercise("Landmine Press")
        addEquipment("Barbell")
        addEquipment("Trap Bar")

        closeEditor()
        await(row("Trap Bar Landmine Press"))
        rule.onNode(row("Barbell Landmine Press")).assertIsDisplayed()
        assertThat(picked).isEmpty()
        click(row("Trap Bar Landmine Press"))

        assertThat(picked).containsExactly(ExerciseChoice(own().single().id, ownOptionId("trap_bar")))
    }

    @Test
    fun aNewExerciseWithoutEquipmentReturnsToThePickerAndStaysInTheLibraryAsIncomplete() {
        openPicker()
        createExercise("Landmine Press")

        closeEditor()
        await(hasText(string(R.string.exercise_picker_title)))
        data.awaitWrites()
        rule.waitForIdle()

        rule.onNodeWithText(string(R.string.exercise_picker_title)).assertIsDisplayed()
        assertThat(picked).isEmpty()
        val library = runBlocking(Dispatchers.IO) { data.exerciseRepository.observe().first() }
        val rows = indexLibrary(library).matching("Landmine", ExerciseFilters()).rows
        assertThat(rows.single().incomplete).isTrue()
    }

    @Test
    fun dismissingThePickerGivesNothingAndStoresNothing() {
        openPicker()

        rule
            .onNode(
                SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss),
            ).performSemanticsAction(SemanticsActions.Dismiss)
        rule.waitUntil(TIMEOUT_MILLIS) { dismissed == 1 }
        data.awaitWrites()

        assertThat(picked).isEmpty()
        assertThat(own()).isEmpty()
    }
}
