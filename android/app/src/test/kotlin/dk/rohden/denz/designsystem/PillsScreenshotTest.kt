package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import dk.rohden.denz.screenshot.MatrixCase
import dk.rohden.denz.screenshot.MatrixHost
import dk.rohden.denz.screenshot.captureMatrixScreenshot
import dk.rohden.denz.screenshot.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class PillsScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun pillsMatchTheirGoldenAndAreAccessible() {
        rule.setContent {
            MatrixHost {
                Surface {
                    Column(Modifier.padding(16.dp)) {
                        StatusPill(
                            meaning = FitnessMeaning.PersonalRecord,
                            icon = DenzIcons.StatusRecord,
                            name = "Personal record",
                            detail = PillDetail("Personal record", "A sample personal record"),
                            text = "Squat",
                        )
                        PillRow(
                            pills =
                                listOf(
                                    FitnessMeaning.ProgressOnTrack to DenzIcons.StatusProgress,
                                    FitnessMeaning.PersonalRecord to DenzIcons.StatusRecord,
                                    FitnessMeaning.GoalAchieved to DenzIcons.StatusGoalAchieved,
                                    FitnessMeaning.Missed to DenzIcons.StatusMissed,
                                ).mapIndexed { index, (meaning, icon) ->
                                    PillSpec(
                                        meaning,
                                        icon,
                                        "Indicator $index",
                                        PillDetail("Indicator $index", "Reason"),
                                    )
                                },
                            modifier = Modifier.width(NARROW_ROW_DP.dp),
                        )
                    }
                }
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Pills", case)
    }

    companion object {
        private const val NARROW_ROW_DP = 150

        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
