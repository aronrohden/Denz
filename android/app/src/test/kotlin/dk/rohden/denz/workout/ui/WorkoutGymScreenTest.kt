package dk.rohden.denz.workout.ui

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.gym.PlateLoad
import dk.rohden.denz.domain.gym.PlateResult
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Steps
import dk.rohden.denz.logdetail.ui.LogDetailScreen
import dk.rohden.denz.logdetail.ui.LogDetailUiState
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val WEIGHT = "Weight (kg)"

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h900dp")
class WorkoutGymScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val called = mutableListOf<String>()

    private val callbacks =
        WorkoutCallbacks(
            onStep = { set, field, up -> called += "step $set $field $up" },
            onSetGym = { called += "gym $it" },
            onUseWeight = { set, kilograms -> called += "use $set $kilograms" },
            onSwitchOption = { entry, option -> called += "switch $entry $option" },
            onReplaceExercise = { called += "replace $it" },
        )

    private val central = WorkoutGymModel("Central", "central", listOf(GymChoice("central", "Central")))

    private fun show(
        gym: WorkoutGymModel = central,
        steps: Steps? = Steps(down = 18.0, up = 22.0),
        plates: PlateResult? = null,
        missing: MissingEquipmentModel? = null,
    ) {
        val set =
            WorkoutSetModel(
                id = "one",
                number = 1,
                status = SetProgress.CURRENT,
                values = SetValues(weightKg = 62.5),
                fields = listOf(SetField.WEIGHT),
                steps = steps?.let { mapOf(SetField.WEIGHT to it) }.orEmpty(),
            )
        val exercise =
            WorkoutExerciseModel(
                id = "press",
                name = ExerciseName("Barbell", "Bench press", "Barbell Bench press"),
                sets = listOf(set),
                plates = plates?.let { PlateModel("one", 62.5, 20.0, it) },
                missingEquipment = missing,
            )
        val state =
            WorkoutUiState(
                loaded = true,
                name = "Push",
                exercises = listOf(exercise),
                currentExerciseId = "press",
                primary = PrimaryAction.SetDone("one"),
                gym = gym,
            )
        rule.setContent {
            DenzTheme { ProvideRegionalSettings { WorkoutScreen(state, callbacks, exerciseTitle = {}) } }
        }
    }

    private fun increase() = rule.onNodeWithContentDescription(string(R.string.stepper_increase, WEIGHT))

    private fun decrease() = rule.onNodeWithContentDescription(string(R.string.stepper_decrease, WEIGHT))

    @Test
    fun theChipNamesTheGymAndItsSheetChangesIt() {
        show(gym = central.copy(choices = listOf(GymChoice("central", "Central"), GymChoice("home", "Home"))))

        rule.onNodeWithText("Training at: Central").performClick()

        rule.onNodeWithText("Central").assertIsSelected()
        rule.onNodeWithText("Home").performClick()
        assertThat(called).containsExactly("gym home")
        rule.onNodeWithText("Home").assertDoesNotExist()
    }

    @Test
    fun withoutAGymTheChipSaysEverythingIsAvailable() {
        show(gym = WorkoutGymModel())

        rule.onNodeWithText("Training at: Everything available").assertIsDisplayed()
    }

    @Test
    fun theStepButtonsAreAtLeast56DpTallAndStepTheValue() {
        show()

        increase().assertHeightIsAtLeast(56.dp).performClick()
        decrease().assertHeightIsAtLeast(56.dp).performClick()

        assertThat(called).containsExactly("step one WEIGHT true", "step one WEIGHT false")
    }

    @Test
    fun atTheTopOfTheRackPlusIsUnavailable() {
        show(steps = Steps(down = 38.0, up = null))

        increase().assertIsNotEnabled()
        decrease().assertIsEnabled()
    }

    @Test
    fun aWeightWithoutStepsIsOnlyTyped() {
        show(steps = null)

        increase().assertDoesNotExist()
        decrease().assertDoesNotExist()
        rule.onNodeWithText(WEIGHT).assertIsDisplayed()
    }

    @Test
    fun theValueIsAdjustableAndItsChangesAreAnnounced() {
        show()
        val value = rule.onNodeWithText(WEIGHT)

        value.assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        val actions = value.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertThat(actions.map { it.label })
            .containsExactly(
                string(R.string.stepper_increase, WEIGHT),
                string(R.string.stepper_decrease, WEIGHT),
            )
        rule.runOnIdle { actions.first().action() }

        assertThat(called).containsExactly("step one WEIGHT true")
    }

    @Test
    fun theExactPlatesAreShownWithTheBar() {
        show(plates = PlateResult.Exact(PlateLoad(100.0, listOf(25.0, 10.0, 5.0))))

        rule.onNodeWithText(string(R.string.workout_plates)).performClick()

        rule.onNodeWithText("Bar: 20 kg").assertIsDisplayed()
        rule.onNodeWithText("Per side: 25 kg, 10 kg, 5 kg").assertIsDisplayed()
    }

    @Test
    fun aNearestWeightCanBeUsed() {
        val lower = PlateLoad(60.0, listOf(20.0))
        show(plates = PlateResult.Nearest(lower, PlateLoad(70.0, listOf(20.0, 5.0))))

        rule.onNodeWithText(string(R.string.workout_plates)).performClick()

        rule.onNodeWithText("62.5 kg cannot be loaded. Nearest:").assertIsDisplayed()
        rule.onNodeWithText("70 kg: per side 20 kg, 5 kg").assertIsDisplayed()
        rule.onNodeWithText("Use 60 kg").performClick()
        assertThat(called).containsExactly("use one 60.0")
    }

    @Test
    fun withoutPlatesNoCalculatorIsOffered() {
        show()

        rule.onNodeWithText(string(R.string.workout_plates)).assertDoesNotExist()
    }

    @Test
    fun theMissingEquipmentPillSuggestsTheFirstOptionTheGymHas() {
        show(
            missing =
                MissingEquipmentModel(
                    "Cable",
                    listOf(SwapOption("machine", "Machine"), SwapOption("band", "Band")),
                    canChange = true,
                ),
        )
        assertThat(called).isEmpty()

        rule.onNodeWithText("Cable not at Central").performClick()

        rule.onNodeWithText("Band").assertIsDisplayed()
        rule.onNodeWithText("Replace with another exercise").assertIsDisplayed()
        rule.onNodeWithText("Keep").assertIsDisplayed()
        rule.onNodeWithText("Machine (suggested)").performClick()
        assertThat(called).containsExactly("switch press machine")
    }

    @Test
    fun withoutAnAlternativeOnlyReplaceAndKeepAreOfferedAndKeepChangesNothing() {
        show(missing = MissingEquipmentModel("Cable", emptyList(), canChange = true))

        rule.onNodeWithText("Cable not at Central").performClick()

        rule.onNodeWithText("(suggested)", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Replace with another exercise").assertIsDisplayed()
        rule.onNodeWithText("Keep").performClick()
        assertThat(called).isEmpty()
        rule.onNodeWithText("Cable not at Central").assertIsDisplayed()
    }

    @Test
    fun replaceIsAskedForByTheExercise() {
        show(missing = MissingEquipmentModel("Cable", emptyList(), canChange = true))

        rule.onNodeWithText("Cable not at Central").performClick()
        rule.onNodeWithText("Replace with another exercise").performClick()

        assertThat(called).containsExactly("replace press")
    }

    @Test
    fun aPastWorkoutShowsTheNameItsGymHad() {
        rule.setContent {
            DenzTheme {
                LogDetailScreen(
                    LogDetailUiState(loaded = true, name = "Push", gymName = "Home"),
                    onNavigateUp = {},
                    exerciseTitle = {},
                )
            }
        }

        rule.onNodeWithText("Training at: Home").assertIsDisplayed()
    }
}
