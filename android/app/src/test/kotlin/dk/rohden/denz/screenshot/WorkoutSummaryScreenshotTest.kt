package dk.rohden.denz.screenshot

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import dk.rohden.denz.data.summary.SessionAchievement
import dk.rohden.denz.data.summary.SessionGoalProgress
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

    private val hooked =
        plain.copy(
            bodyCardDue = true,
            achievements = listOf(SessionAchievement("a", "Barbell Chest Press 8RM ≥ 100 kg", "trophy")),
            goals =
                listOf(
                    SessionGoalProgress("weekly", "4 sessions/week", 0.5f, 0.75f, false, "2/4", "3/4"),
                    SessionGoalProgress("volume", "10 t/week", 0.6f, 1f, true),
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
    fun theSummaryWithGoalProgressAndNoPbsMatchesItsGolden() =
        capture("WorkoutSummaryHooks", hooked, "4 sessions/week 2/4 → 3/4")

    @Test
    fun theSummaryWithPbsAndHooksMatchesItsGolden() =
        capture(
            "WorkoutSummaryVictoriesAndHooks",
            hooked.copy(victories = victories.victories),
            "2 new PBs",
        )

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
                    WorkoutSummaryScreen(state, SummaryCallbacks(), modifier) { FakeBodyCard() }
                }
            }
        }

        rule.checkAccessibility(
            exemptingTheValueFieldsFromContrast(
                *durationCutByTheActionBar(case, state),
                *hooksCutByTheActionBar(subject, case),
            ),
        )
        rule.onNodeWithText("Done").assertIsDisplayed()
        rule.onNodeWithText(shown, useUnmergedTree = true).assertExists()
        rule.captureMatrixScreenshot(subject, case)
    }

    /** Stands in for the card that `body-metrics` brings. */
    @Composable
    private fun FakeBodyCard() {
        Card(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
            Text("Log this week's weight?", Modifier.padding(16.dp))
        }
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all + MatrixCase.of(Device.Landscape).filter { it.fontScale > 1f }
    }
}
