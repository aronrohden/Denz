package dk.rohden.denz.screenshot

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.domain.comparison.ComparisonChooser
import dk.rohden.denz.domain.comparison.ComparisonKind
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.summary.ui.SessionStats
import dk.rohden.denz.summary.ui.SummaryCallbacks
import dk.rohden.denz.summary.ui.SummaryUiState
import dk.rohden.denz.summary.ui.WorkoutSummaryScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.RuntimeEnvironment

/** The summary's totals and comparisons as they read in two regions and both weight units. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class SummaryComparisonScreenshotTest(
    private val region: String,
    private val weightUnit: WeightUnit,
) {
    private val case = MatrixCase(Device.Phone, dark = false, fontScale = 1f)

    init {
        case.applyToEnvironment()
        RuntimeEnvironment.setQualifiers(if (region == "da-DK") "+da-rDK" else "+en-rUS")
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theTotalsWithTheirComparisonsMatchTheirGolden() {
        val distanceUnit = if (weightUnit == WeightUnit.LB) DistanceUnit.MI else DistanceUnit.KM
        val state =
            SummaryUiState(
                loaded = true,
                name = "Push",
                stats =
                    SessionStats(
                        durationMinutes = 65,
                        exercisesDone = 2,
                        statuses = List(2) { ExerciseStatus.COMPLETED },
                        setsDone = 12,
                        sets = 12,
                        anyCompleted = true,
                    ),
                volume = Volume(8_450.0),
                volumeComparison = ComparisonChooser.choose(8_450.0, ComparisonKind.MASS, "workout"),
                distanceM = 6_000.0,
                distanceComparison = ComparisonChooser.choose(6_000.0, ComparisonKind.DISTANCE, "workout"),
                units = UnitDefaults(weightUnit, distanceUnit),
            )

        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    WorkoutSummaryScreen(state, SummaryCallbacks())
                }
            }
        }

        rule.checkAccessibility(exemptingTheValueFieldsFromContrast())
        rule.onNodeWithText(weightUnit.code, substring = true, useUnmergedTree = true).assertExists()
        rule.captureMatrixScreenshot("WorkoutSummaryComparison_${region}_${weightUnit.code}", case)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun cases(): List<Array<Any>> =
            listOf("da-DK", "en-US").flatMap { region ->
                WeightUnit.entries.map { arrayOf<Any>(region, it) }
            }
    }
}
