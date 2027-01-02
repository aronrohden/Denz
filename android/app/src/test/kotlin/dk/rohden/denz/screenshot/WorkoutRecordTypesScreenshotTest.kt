package dk.rohden.denz.screenshot

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsProperties.EditableText
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.records.ui.ShownRecord
import dk.rohden.denz.records.ui.ShownRecords
import dk.rohden.denz.workout.ui.PrimaryAction
import dk.rohden.denz.workout.ui.SetReferences
import dk.rohden.denz.workout.ui.WorkoutCallbacks
import dk.rohden.denz.workout.ui.WorkoutExerciseModel
import dk.rohden.denz.workout.ui.WorkoutScreen
import dk.rohden.denz.workout.ui.WorkoutSetModel
import dk.rohden.denz.workout.ui.WorkoutUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import java.time.Instant

/** The PB of a set and its records, for each tracking type besides reps and weight. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@OptIn(ExperimentalRoborazziApi::class)
class WorkoutRecordTypesScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theRepsRecordMatchesItsGolden() =
        assertRecords(
            "WorkoutRecordReps",
            SetValues(reps = 25),
            listOf(SetField.REPS),
            "PB 30 reps",
            RecordType.MOST_REPS to RecordValue(reps = 30),
        )

    @Test
    fun theDurationRecordMatchesItsGolden() =
        assertRecords(
            "WorkoutRecordDuration",
            SetValues(durationSeconds = 105.0),
            listOf(SetField.DURATION),
            "PB 1:02:10",
            RecordType.LONGEST_DURATION to RecordValue(durationSeconds = 3_730.0),
        )

    @Test
    fun theDistanceRecordMatchesItsGolden() =
        assertRecords(
            "WorkoutRecordDistance",
            SetValues(distanceM = 3_000.0),
            listOf(SetField.DISTANCE),
            "PB 850 m",
            RecordType.LONGEST_DISTANCE to RecordValue(distanceM = 850.0),
        )

    @Test
    fun theRunRecordsMatchTheirGolden() =
        assertRecords(
            "WorkoutRecordRun",
            SetValues(distanceM = 5_000.0, durationSeconds = 1_600.0),
            listOf(SetField.DISTANCE, SetField.DURATION),
            "PB 10 km",
            RecordType.LONGEST_DISTANCE to RecordValue(distanceM = 10_000.0),
            RecordType.FASTEST_PACE to RecordValue(durationSeconds = 1_500.0, distanceM = 5_000.0),
        )

    @Test
    fun theCarryRecordMatchesItsGolden() =
        assertRecords(
            "WorkoutRecordCarry",
            SetValues(weightKg = 32.0, distanceM = 30.0),
            listOf(SetField.WEIGHT, SetField.DISTANCE),
            "PB 32 kg per hand · 30 m",
            RecordType.HEAVIEST_AT_DISTANCE to RecordValue(weightKg = 32.0, distanceM = 30.0),
            convention = WeightConvention.Known.PER_HAND,
        )

    @Test
    fun aNewRecordInGreyscaleMatchesItsGolden() {
        val heaviest =
            ShownRecord(
                RecordType.HEAVIEST,
                RecordValue(weightKg = 82.5, reps = 5),
                Instant.parse("2027-01-05T09:00:00Z").toEpochMilli(),
            )
        val records = ShownRecords(WeightConvention.Known.TOTAL_INCL_BAR, heaviest, listOf(heaviest))

        fun set(
            number: Int,
            status: SetProgress,
            references: SetReferences,
        ) = WorkoutSetModel(
            id = "set-$number",
            number = number,
            status = status,
            values = SetValues(5, 82.5),
            fields = listOf(SetField.REPS, SetField.WEIGHT),
            references = references,
        )
        val state =
            WorkoutUiState(
                loaded = true,
                name = "Push",
                exercises =
                    listOf(
                        WorkoutExerciseModel(
                            id = "exercise",
                            name = ExerciseName("Barbell", "Bench press", "Barbell Bench press"),
                            sets =
                                listOf(
                                    set(
                                        1,
                                        SetProgress.COMPLETED,
                                        SetReferences(pb = records, beaten = listOf(heaviest)),
                                    ),
                                    set(2, SetProgress.CURRENT, SetReferences(pb = records)),
                                ),
                        ),
                    ),
                currentExerciseId = "exercise",
                primary = PrimaryAction.SetDone("set-2"),
            )
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    WorkoutScreen(
                        state,
                        WorkoutCallbacks(),
                        exerciseTitle = { ExerciseTitle(it) },
                        modifier =
                            Modifier.graphicsLayer {
                                colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
                            },
                    )
                }
            }
        }

        val fieldTexts = rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().flatMap { it.texts() }
        rule.checkAccessibility(exemptingTheValueFieldsFromContrast(*fieldTexts.toTypedArray()))
        rule.onNodeWithText("New PB · Heaviest", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        captureScreenRoboImage("src/test/screenshots/WorkoutNewRecordGreyscale_${case.name}.png")
    }

    private fun assertRecords(
        subject: String,
        values: SetValues,
        fields: List<SetField>,
        pb: String,
        vararg records: Pair<RecordType, RecordValue>,
        convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
    ) {
        val setAt = Instant.parse("2027-01-05T09:00:00Z").toEpochMilli()
        val all = records.map { (type, value) -> ShownRecord(type, value, setAt) }
        val set =
            WorkoutSetModel(
                id = "one",
                number = 1,
                status = SetProgress.CURRENT,
                values = values,
                fields = fields,
                references = SetReferences(pb = ShownRecords(convention, all.first(), all)),
            )
        val state =
            WorkoutUiState(
                loaded = true,
                name = "Push",
                exercises =
                    listOf(
                        WorkoutExerciseModel(
                            id = "exercise",
                            name = ExerciseName("Barbell", "Bench press", "Barbell Bench press"),
                            sets = listOf(set),
                        ),
                    ),
                currentExerciseId = "exercise",
                primary = PrimaryAction.SetDone("one"),
            )
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    WorkoutScreen(state, WorkoutCallbacks(), exerciseTitle = { ExerciseTitle(it) })
                }
            }
        }

        val fieldTexts = rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().flatMap { it.texts() }
        rule.checkAccessibility(exemptingTheValueFieldsFromContrast(*fieldTexts.toTypedArray()))
        rule.onNodeWithText(pb, useUnmergedTree = true).performScrollTo().performTouchInput { click() }

        rule.onAllNodesWithText("2027)", substring = true, useUnmergedTree = true).assertCountEquals(records.size)
        captureScreenRoboImage("src/test/screenshots/${subject}_${case.name}.png")
    }

    private fun SemanticsNode.texts() =
        (config.getOrNull(SemanticsProperties.Text).orEmpty() + listOfNotNull(config.getOrNull(EditableText)))
            .map { it.text }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.of(Device.Phone)
    }
}
