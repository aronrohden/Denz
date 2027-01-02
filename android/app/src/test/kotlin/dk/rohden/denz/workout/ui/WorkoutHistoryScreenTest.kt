package dk.rohden.denz.workout.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.isCloseTo
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.gym.PlateLoad
import dk.rohden.denz.domain.gym.PlateResult
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Steps
import dk.rohden.denz.domain.workout.WORKOUT_START
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.records.ui.ShownRecord
import dk.rohden.denz.records.ui.ShownRecords
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val TARGET = "Target 8 reps · 60 kg"
private const val LAST = "Last 8 reps · 60 kg"
private const val PB = "PB 70 kg × 5"

/** The comparison of each set and the pills of the history. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class WorkoutHistoryScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val applied = mutableListOf<String>()
    private var lineColor = Color.Unspecified

    private val references =
        SetReferences(
            target = SetValues(8, 60.0),
            last = SetValues(8, 60.0),
            pb = records(heaviest = RecordValue(weightKg = 70.0, reps = 5)),
        )

    private fun records(heaviest: RecordValue): ShownRecords {
        val record = ShownRecord(RecordType.HEAVIEST, heaviest, WORKOUT_START.toEpochMilli())
        return ShownRecords(WeightConvention.Known.TOTAL_INCL_BAR, record, listOf(record))
    }

    private fun set(
        number: Int,
        references: SetReferences?,
    ) = WorkoutSetModel(
        id = "set-$number",
        number = number,
        status = if (number == 1) SetProgress.CURRENT else SetProgress.PENDING,
        values = SetValues(8, 60.0),
        fields = listOf(SetField.REPS, SetField.WEIGHT),
        steps =
            mapOf(
                SetField.REPS to Steps(down = 7.0, up = 9.0),
                SetField.WEIGHT to Steps(down = 57.5, up = 62.5),
            ),
        references = references,
    )

    private fun show(
        references: SetReferences? = this.references,
        firstTime: Boolean = false,
        suggestion: SuggestionModel? = null,
        assisted: Boolean = false,
        weightUnit: WeightUnit = WeightUnit.KG,
        updatingRecords: Int? = null,
    ) {
        val exercise =
            WorkoutExerciseModel(
                id = "press",
                name = ExerciseName("Barbell", "Chest Press", "Barbell Chest Press"),
                sets = listOf(set(1, references), set(2, references)),
                assisted = assisted,
                plates = PlateModel("set-1", 60.0, 20.0, PlateResult.Exact(PlateLoad(60.0, listOf(20.0)))),
                firstTime = firstTime,
                suggestion = suggestion,
            )
        val state =
            WorkoutUiState(
                loaded = true,
                name = "Push",
                exercises = listOf(exercise),
                currentExerciseId = "press",
                primary = PrimaryAction.SetDone("set-1"),
                weightUnit = weightUnit,
                updatingRecords = updatingRecords,
                gym = WorkoutGymModel(name = "Home"),
            )
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    WorkoutScreen(
                        state,
                        WorkoutCallbacks(onApplySuggestion = { applied += it }, onSetDone = { applied += it }),
                        exerciseTitle = { ExerciseTitle(it) },
                    )
                }
            }
        }
    }

    private fun set1() =
        rule.onNode(hasText("Set 1") and hasContentDescription(string(R.string.workout_status_current)))

    private fun texts(node: SemanticsNodeInteraction) =
        node
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.Text)
            .orEmpty()
            .map { it.text }

    @Test
    fun aSetShowsItsTargetTheLastResultAndThePb() {
        show()

        assertThat(texts(set1())).containsExactly("Set 1", "8 reps · 60 kg", TARGET, LAST, PB)
    }

    @Test
    @Config(qualifiers = "da-rDK-w411dp-h891dp")
    fun thePbAndItsDetailsFollowTheRegionAndTheUnit() {
        show(weightUnit = WeightUnit.LB)

        rule.onAllNodesWithText("PB 154,3 lb × 5", useUnmergedTree = true)[0].performTouchInput { click() }

        rule.onNodeWithText("Heaviest 154,3 lb × 5", substring = true).assertIsDisplayed()
    }

    @Test
    fun missingValuesAreLeftOut() {
        show(references = SetReferences(target = SetValues(8, 60.0)), firstTime = true)

        assertThat(texts(set1())).containsExactly("Set 1", "8 reps · 60 kg", TARGET)
        rule.onNodeWithText(string(R.string.workout_first_time)).assertIsDisplayed()
        rule.onNode(hasText("Last ", substring = true)).assertDoesNotExist()
        rule.onNode(hasText("PB ", substring = true)).assertDoesNotExist()
    }

    @Test
    fun aScreenReaderReadsTheSetWithItsValuesAndWhatItIsComparedWithAsOne() {
        show()

        // Number, status, values, target, last result and PB in one node.
        assertThat(texts(set1())).containsExactly("Set 1", "8 reps · 60 kg", TARGET, LAST, PB)
        val actions = set1().fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertThat(actions.map { it.label }).containsExactly(string(R.string.workout_reference_details))

        rule.runOnIdle { actions.single().action() }

        rule.onNode(hasText("Heaviest 70 kg × 5", substring = true)).assertIsDisplayed()
    }

    @Test
    fun aTapOnTheComparisonOpensWhatItMeans() {
        show()

        rule.onAllNodesWithText(TARGET, useUnmergedTree = true)[0].performTouchInput { click() }

        rule
            .onNodeWithText("Target in the plan: 8 reps · 60 kg\nLast time: 8 reps · 60 kg")
            .assertIsDisplayed()
        rule.onNodeWithText("Heaviest 70 kg × 5", substring = true).assertIsDisplayed()
    }

    @Test
    fun theSuggestionPillNamesTheStepAndATapAppliesIt() {
        show(suggestion = SuggestionModel(weightKg = 62.5, changeKg = 2.5))

        rule.onNodeWithText("+2.5 kg  62.5 kg").performClick()

        assertThat(applied).containsExactly("press")
    }

    @Test
    fun anAssistedSuggestionReadsAsLessAssistance() {
        show(suggestion = SuggestionModel(weightKg = 25.0, changeKg = -5.0), assisted = true)

        rule.onNodeWithText("−5 kg  25 kg assistance").assertIsDisplayed()
    }

    @Test
    fun atLargeTextTheValuesAndStepsOfTheCurrentSetAndSetDoneShowWithoutScrolling() {
        RuntimeEnvironment.setFontScale(2f)
        show(suggestion = SuggestionModel(weightKg = 62.5, changeKg = 2.5))

        val viewport = rule.onNodeWithTag(WORKOUT_CONTENT_TAG).getBoundsInRoot()
        val fields = listOf("Reps", "Weight (kg)")
        val controls =
            fields.flatMap { label ->
                listOf(
                    rule.onAllNodesWithText(label, useUnmergedTree = true)[0],
                    rule.onAllNodesWithContentDescription(string(R.string.stepper_increase, label))[0],
                    rule.onAllNodesWithContentDescription(string(R.string.stepper_decrease, label))[0],
                )
            }
        controls.forEach {
            it.assertIsDisplayed()
            assertThat(it.getBoundsInRoot()).isEqualTo(it.getUnclippedBoundsInRoot())
            assertThat(it.getBoundsInRoot().bottom <= viewport.bottom).isEqualTo(true)
        }
        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsDisplayed()
    }

    private fun assertProgressOnce(
        sets: List<WorkoutSetModel>,
        primary: PrimaryAction,
    ) {
        val exercise =
            WorkoutExerciseModel(
                id = "press",
                name = ExerciseName("Barbell", "Chest Press", "Barbell Chest Press"),
                sets = sets,
            )
        val state =
            WorkoutUiState(
                loaded = true,
                name = "Push",
                exercises = listOf(exercise),
                currentExerciseId = "press".takeIf { primary is PrimaryAction.SetDone },
                primary = primary,
                updatingRecords = 40,
                gym = WorkoutGymModel(name = "Home"),
            )
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    WorkoutScreen(state, WorkoutCallbacks(), exerciseTitle = { ExerciseTitle(it) })
                }
            }
        }

        rule.onNodeWithText("Updating records 40%").assertIsDisplayed()
        rule.onAllNodesWithText("Updating records 40%", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun aRecalculationIsToldOnceWhileTheCurrentSetHasNoPb() =
        assertProgressOnce(listOf(set(1, null), set(2, null)), PrimaryAction.SetDone("set-1"))

    @Test
    fun aRecalculationIsToldOnceWhileTheCurrentSetIsAWarmUp() =
        assertProgressOnce(listOf(set(1, null).copy(number = null)), PrimaryAction.SetDone("set-1"))

    @Test
    fun aRecalculationIsToldOnceWhenEverySetIsDone() =
        assertProgressOnce(listOf(set(1, null).copy(status = SetProgress.COMPLETED)), PrimaryAction.Finish)

    /**
     * Starts a recalculation on the shown screen, which may not move the content below the gym, and returns the pixels
     * from before it.
     */
    private fun startRecalculation(gymName: String): PixelMap {
        var state by
            mutableStateOf(
                WorkoutUiState(
                    loaded = true,
                    name = "Push",
                    exercises =
                        listOf(
                            WorkoutExerciseModel(
                                id = "press",
                                name = ExerciseName("Barbell", "Chest Press", "Barbell Chest Press"),
                                sets = listOf(set(1, references)),
                            ),
                        ),
                    currentExerciseId = "press",
                    primary = PrimaryAction.SetDone("set-1"),
                    gym = WorkoutGymModel(name = gymName),
                ),
            )
        rule.setContent {
            DenzTheme {
                lineColor = MaterialTheme.colorScheme.primary
                ProvideRegionalSettings {
                    WorkoutScreen(state, WorkoutCallbacks(), exerciseTitle = { ExerciseTitle(it) })
                }
            }
        }
        val before = rule.onNodeWithTag(WORKOUT_CONTENT_TAG).getBoundsInRoot()
        val chip = gymChip(gymName).getUnclippedBoundsInRoot()
        val pixels = rule.onRoot().captureToImage().toPixelMap()

        state = state.copy(updatingRecords = 40)
        rule.waitForIdle()

        assertThat(rule.onNodeWithTag(WORKOUT_CONTENT_TAG).getBoundsInRoot()).isEqualTo(before)
        assertThat(gymChip(gymName).getUnclippedBoundsInRoot()).isEqualTo(chip)
        return pixels
    }

    /**
     * Bounds say nothing about what is painted over them, so the pixels do: the line is there in its colour, and the
     * chip's top edge and bottom corners look as they did without it.
     */
    private fun assertTheLineAndTheChipAreDrawn(
        gymName: String,
        without: PixelMap,
    ) {
        val drawn = rule.onRoot().captureToImage().toPixelMap()
        val chip = with(rule.density) { gymChip(gymName).getUnclippedBoundsInRoot().toRect() }
        val line =
            with(rule.density) {
                rule.onNodeWithContentDescription("Updating records 40%").getUnclippedBoundsInRoot().toRect()
            }
        assertThat(drawn[(line.left + line.width / 5).toInt(), line.center.y.toInt()]).isEqualTo(lineColor)
        val middle = chip.center.x.toInt()
        val left = chip.left.toInt()
        val right = chip.right.toInt() - 1
        val top = chip.top.toInt()
        val bottom = chip.bottom.toInt() - 1
        assertThat(without[middle, top]).isNotEqualTo(without[0, top])
        assertThat(drawn[middle, top]).isEqualTo(without[middle, top])
        // Beside the line, where the corners turn into the bottom edge.
        for (x in listOf(left + 2, right - 2)) {
            for (y in bottom - 4..bottom) assertThat(drawn[x, y]).isEqualTo(without[x, y])
        }
        assertThat((bottom - 4..bottom).any { without[left + 2, it] != without[0, it] }).isTrue()
    }

    private fun gymChip(gymName: String) = rule.onNodeWithText("Training at: $gymName")

    /** The line is spoken with its percentage, 40% filled, on the chip's bottom edge and below the gym's name. */
    private fun assertALineOnTheChip(gymName: String) {
        val without = startRecalculation(gymName)

        rule.onNodeWithText("Updating records 40%", useUnmergedTree = true).assertDoesNotExist()
        val line = rule.onNodeWithContentDescription("Updating records 40%")
        line.assertIsDisplayed()
        val bounds = line.getUnclippedBoundsInRoot()
        val chip = gymChip(gymName).getUnclippedBoundsInRoot()
        assertThat(bounds.bottom.value).isCloseTo(chip.bottom.value, 1f)
        assertThat(bounds.left >= chip.left && bounds.right <= chip.right && bounds.top >= chip.top).isTrue()
        val name =
            rule
                .onNode(hasText("Training at:", substring = true), useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
        assertThat(bounds.top >= name.bottom).isTrue()
        assertTheLineAndTheChipAreDrawn(gymName, without)
    }

    @Test
    fun thePillShowsBesideTheGymWhereItFitsAndMovesNothing() {
        startRecalculation(gymName = "Home")

        val pill = rule.onNodeWithText("Updating records 40%")
        pill.assertIsDisplayed()
        assertThat(pill.getUnclippedBoundsInRoot().left >= gymChip("Home").getUnclippedBoundsInRoot().right).isTrue()
        rule.onNodeWithContentDescription("Updating records 40%").assertDoesNotExist()
    }

    @Test
    fun atLargeTextWhereThePillDoesNotFitALineOnTheGymChipTellsTheProgress() {
        RuntimeEnvironment.setFontScale(2f)

        assertALineOnTheChip(gymName = "Home")
    }

    @Test
    fun besideALongGymNameALineOnTheGymChipTellsTheProgress() =
        assertALineOnTheChip(gymName = "Copenhagen Central Strength and Conditioning Club")

    @Test
    fun aRecalculationShowsItsProgressWithThePreviousRecordOfTheCurrentSet() {
        show(updatingRecords = 40)

        rule.onNodeWithText("Updating records 40%", useUnmergedTree = true).assertIsDisplayed()
        rule.onAllNodesWithText("Updating records 40%", useUnmergedTree = true).assertCountEquals(1)
        assertThat(texts(set1())).contains(PB)
        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsEnabled().performClick()
        assertThat(applied).containsExactly("set-1")
    }
}
