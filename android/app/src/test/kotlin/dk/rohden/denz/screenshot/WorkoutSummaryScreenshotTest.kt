package dk.rohden.denz.screenshot

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.records.ui.ShownRecord
import dk.rohden.denz.summary.ui.SessionStats
import dk.rohden.denz.summary.ui.SummaryCallbacks
import dk.rohden.denz.summary.ui.SummaryRecord
import dk.rohden.denz.summary.ui.SummaryUiState
import dk.rohden.denz.summary.ui.SummaryVictory
import dk.rohden.denz.summary.ui.WorkoutSummaryScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class WorkoutSummaryScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    private val stats =
        SessionStats(
            durationMinutes = 65,
            exercisesDone = 5,
            statuses =
                List(4) { ExerciseStatus.COMPLETED } + ExerciseStatus.PARTIAL + ExerciseStatus.SKIPPED,
            setsDone = 18,
            sets = 20,
            anyCompleted = true,
        )

    private val plain = SummaryUiState(loaded = true, name = "Push", stats = stats, volume = Volume(8_450.0, 45))

    private val victories =
        plain.copy(
            skippedByAutoFinish = 2,
            victories =
                listOf(
                    SummaryVictory(
                        "press/barbell",
                        "Barbell Chest Press",
                        WeightConvention.Known.TOTAL_INCL_BAR,
                        listOf(
                            record(RecordType.HEAVIEST, RecordValue(85.0, 5), RecordValue(80.0, 5)),
                            record(
                                RecordType.E1RM,
                                RecordValue(85.0, 5, 99.2),
                                RecordValue(80.0, 5, 93.3),
                            ),
                        ),
                    ),
                    SummaryVictory(
                        "pull/machine",
                        "Assisted Machine Pull-Up",
                        WeightConvention.Known.ASSISTED,
                        listOf(
                            record(RecordType.LEAST_ASSISTANCE, RecordValue(20.0, 8), RecordValue(25.0, 8)),
                        ),
                    ),
                ),
        )

    private fun record(
        type: RecordType,
        value: RecordValue,
        previous: RecordValue,
    ) = SummaryRecord(ShownRecord(type, value, 0), previous)

    @Test
    fun theSummaryWithVictoriesMatchesItsGolden() = capture("WorkoutSummaryVictories", victories, "2 new PBs")

    @Test
    fun theSummaryWithoutVictoriesMatchesItsGolden() = capture("WorkoutSummaryPlain", plain, "Duration")

    @Test
    fun theVictoriesInGreyscaleMatchTheirGolden() =
        capture(
            "WorkoutSummaryGreyscale",
            victories,
            "2 new PBs",
            Modifier.graphicsLayer {
                colorFilter =
                    ColorFilter.colorMatrix(
                        ColorMatrix().apply { setToSaturation(0f) },
                    )
            },
        )

    private fun capture(
        subject: String,
        state: SummaryUiState,
        shown: String,
        modifier: Modifier = Modifier,
    ) {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    WorkoutSummaryScreen(state, SummaryCallbacks(), modifier)
                }
            }
        }

        rule.checkAccessibility(
            exemptingTheValueFieldsFromContrast(*durationCutByTheActionBar(case, state)),
        )
        rule.onNodeWithText("Done").assertIsDisplayed()
        rule.onNodeWithText(shown, useUnmergedTree = true).assertExists()
        rule.captureMatrixScreenshot(subject, case)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all + MatrixCase.of(Device.Landscape).filter { it.fontScale > 1f }
    }
}
